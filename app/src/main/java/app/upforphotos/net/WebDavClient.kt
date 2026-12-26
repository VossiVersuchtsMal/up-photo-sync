package app.upforphotos.net

import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Credentials
import okhttp3.HttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okio.BufferedSink
import java.io.IOException
import java.io.InputStream
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.security.MessageDigest
import java.security.cert.CertificateException
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

data class RemoteFile(val size: Long, val modifiedSec: Long)

/** Talks to the WebDAV folder "originals" of a PhotoPrism server. Never deletes or overwrites a finished file. */
class WebDavClient(
    private val server: HttpUrl,
    username: String,
    private val password: String,
    http: OkHttpClient = defaultHttp,
) {
    // Redirects are reported instead of followed, so credentials never travel to another address.
    private val http = http.newBuilder().followRedirects(false).followSslRedirects(false).build()
    private val auth = Credentials.basic(username, password, Charsets.UTF_8)
    private val knownFolders = HashSet<List<String>>()

    private fun url(path: List<String>, folder: Boolean = false): HttpUrl =
        server.newBuilder().addPathSegment("originals").apply {
            path.forEach { addPathSegment(it) }
            if (folder) addPathSegment("")
        }.build()

    /** Checks address and sign-in. */
    suspend fun check() {
        stat(emptyList(), folder = true) ?: throw RemoteException(ErrorKind.NOT_FOUND)
    }

    /** Names of the folders directly below [path], without those that PhotoPrism hides. */
    suspend fun listFolders(path: List<String>): List<String> {
        val request = request(url(path, folder = true)).header("Depth", "1")
            .method("PROPFIND", ByteArray(0).toRequestBody()).build()
        val xml = execute(request) { response ->
            if (response.code != 207) throw failure(response)
            response.body.string()
        }
        val base = url(path).pathSegments
        return responses.findAll(xml).map { it.value }.filter { collection.containsMatchIn(it) }
            .mapNotNull { href.find(it)?.groupValues?.get(1)?.trim()?.replace("&amp;", "&") }
            .mapNotNull { server.resolve(it)?.pathSegments?.filter(String::isNotEmpty) }
            .filter { it.size > base.size }.map { it.last() }
            .filterNot { it.startsWith(".") || it.startsWith("@") }
            .sortedWith(String.CASE_INSENSITIVE_ORDER).toList()
    }

    suspend fun stat(path: List<String>, folder: Boolean = false): RemoteFile? {
        val request = request(url(path, folder)).header("Depth", "0")
            .method("PROPFIND", ByteArray(0).toRequestBody()).build()
        return execute(request) { response ->
            when (response.code) {
                404 -> null
                207 -> parse(response.body.string())
                // A web page instead of WebDAV: right host, wrong path or WebDAV switched off.
                200, 405 -> throw RemoteException(ErrorKind.NOT_FOUND, "HTTP ${response.code}")
                else -> throw failure(response)
            }
        }
    }

    suspend fun ensureFolder(path: List<String>) {
        for (depth in 1..path.size) {
            val part = path.subList(0, depth).toList()
            if (part in knownFolders) continue
            if (stat(part, folder = true) == null) {
                execute(request(url(part, folder = true)).method("MKCOL", null).build()) { response ->
                    if (!response.isSuccessful) throw failure(response)
                }
            }
            knownFolders += part
        }
    }

    /** Uploads to a hidden name first; [finish] then gives the complete file its real name. */
    suspend fun upload(
        folder: List<String>,
        tempName: String,
        size: Long,
        modifiedSec: Long,
        expectedSha1: String,
        open: () -> InputStream,
        onProgress: (Long) -> Unit,
    ) {
        val body = object : RequestBody() {
            override fun contentType() = "application/octet-stream".toMediaType()
            override fun contentLength() = size
            override fun isOneShot() = true
            override fun writeTo(sink: BufferedSink) {
                val digest = MessageDigest.getInstance("SHA-1")
                val buffer = ByteArray(64 * 1024)
                var sent = 0L
                local { open() }.use { input ->
                    while (true) {
                        val count = local { input.read(buffer) }
                        if (count < 0) break
                        sent += count
                        if (sent > size) throw RemoteException(ErrorKind.FILE_CHANGED)
                        digest.update(buffer, 0, count)
                        sink.write(buffer, 0, count)
                        onProgress(sent)
                    }
                }
                if (sent != size || digest.digest().hex() != expectedSha1) throw RemoteException(ErrorKind.FILE_CHANGED)
            }
        }
        val request = request(url(folder + tempName)).put(body).header("X-OC-MTime", modifiedSec.toString())
        // Lets the server refuse a large file before it is sent.
        if (size > EXPECT_CONTINUE_BYTES) request.header("Expect", "100-continue")
        execute(request.build()) { response ->
            when {
                response.isSuccessful -> Unit
                response.code == 404 || response.code == 409 -> {
                    knownFolders.clear() // the folder was removed meanwhile
                    throw RemoteException(ErrorKind.OTHER, "HTTP ${response.code}")
                }
                else -> throw failure(response)
            }
        }
        val stored = stat(folder + tempName)
        if (stored?.size != size) throw RemoteException(ErrorKind.OTHER, "size ${stored?.size} != $size")
    }

    /** @return false if the name is already taken; the existing file is left untouched. */
    suspend fun finish(folder: List<String>, tempName: String, name: String): Boolean {
        val request = request(url(folder + tempName)).method("MOVE", null)
            // Path only: also works behind a reverse proxy that changes the host name.
            .header("Destination", url(folder + name).encodedPath)
            .header("Overwrite", "F")
        return execute(request.build()) { response ->
            when {
                response.isSuccessful -> true
                response.code == 412 -> false
                else -> throw failure(response)
            }
        }
    }

    /** SHA-1 of a stored file, or null if it may not be downloaded. */
    suspend fun remoteSha1(path: List<String>): String? =
        execute(request(url(path)).get().build()) { response ->
            if (response.code != 200) null else response.body.byteStream().use { it.sha1().first }
        }

    /**
     * Asks the PhotoPrism index for a file with this content, wherever it is stored.
     * @return null if the password does not allow this question (for example a WebDAV-only app password)
     */
    suspend fun isIndexed(sha1: String): Boolean? {
        // The account password is no access token; the server would count it as a failed sign-in.
        if (!appPassword.matches(password)) return null
        val url = server.newBuilder().addPathSegments("api/v1/files/$sha1").build()
        val request = Request.Builder().url(url).header("Accept", "application/json")
            .header("Authorization", "Bearer $password").build()
        return execute(request) { response ->
            when (response.code) {
                200 -> response.body.string().let {
                    it.contains(sha1, ignoreCase = true) && !missing.containsMatchIn(it)
                }
                404 -> false
                else -> null
            }
        }
    }

    private fun request(url: HttpUrl) = Request.Builder().url(url).header("Authorization", auth)

    private fun failure(response: Response): RemoteException {
        val kind = when (response.code) {
            in 300..399 -> ErrorKind.REDIRECT
            401 -> ErrorKind.AUTH
            403 -> ErrorKind.FORBIDDEN
            404 -> ErrorKind.NOT_FOUND
            405 -> ErrorKind.READ_ONLY
            413 -> ErrorKind.TOO_LARGE
            507 -> ErrorKind.NO_SPACE
            429, 500, 502, 503, 504 -> ErrorKind.BUSY
            else -> ErrorKind.OTHER
        }
        val target = if (kind == ErrorKind.REDIRECT) response.header("Location") else null
        return RemoteException(kind, target ?: "HTTP ${response.code}")
    }

    private suspend fun <T> execute(request: Request, block: (Response) -> T): T =
        suspendCancellableCoroutine { continuation ->
            val call = http.newCall(request)
            continuation.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (continuation.isActive) continuation.resumeWithException(translate(e))
                }

                override fun onResponse(call: Call, response: Response) {
                    val result = runCatching { response.use(block) }
                    if (!continuation.isActive) return
                    result.fold({ continuation.resume(it) }) {
                        continuation.resumeWithException(if (it is IOException) translate(it) else it)
                    }
                }
            })
        }

    private fun parse(xml: String): RemoteFile {
        fun value(tag: String) =
            Regex("<(?:[\\w-]+:)?$tag[^>]*>([^<]*)<", RegexOption.IGNORE_CASE).find(xml)?.groupValues?.get(1)?.trim()
        val date = SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss zzz", Locale.US).apply { timeZone = TimeZone.getTimeZone("GMT") }
        val modified = value("getlastmodified")?.let { runCatching { date.parse(it)!!.time / 1000 }.getOrNull() }
        return RemoteFile(value("getcontentlength")?.toLongOrNull() ?: -1, modified ?: -1)
    }

    companion object {
        private const val EXPECT_CONTINUE_BYTES = 10L * 1024 * 1024
        private val responses = Regex("<(?:[\\w-]+:)?response\\b.*?</(?:[\\w-]+:)?response>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
        private val collection = Regex("<(?:[\\w-]+:)?collection\\b", RegexOption.IGNORE_CASE)
        private val href = Regex("<(?:[\\w-]+:)?href[^>]*>([^<]*)<", RegexOption.IGNORE_CASE)
        /** Format of generated app passwords, for example OXiV72-wTtiL9-d04jO7-X7XP4p. */
        val appPassword = Regex("[A-Za-z0-9]{6}(-[A-Za-z0-9]{6}){3}")
        private val missing = Regex("\"Missing\"\\s*:\\s*true")

        val defaultHttp: OkHttpClient by lazy {
            OkHttpClient.Builder()
                .connectTimeout(15, TimeUnit.SECONDS)
                .readTimeout(90, TimeUnit.SECONDS)
                .writeTimeout(90, TimeUnit.SECONDS)
                .build()
        }

        fun translate(e: IOException): RemoteException {
            val chain = generateSequence<Throwable>(e) { it.cause }.take(8).toList()
            chain.filterIsInstance<RemoteException>().firstOrNull()?.let { return it }
            val kind = when {
                // With several addresses (IPv4 and IPv6), the first may be unreachable and hide the problem of the second.
                e is SSLException || chain.any { it is CertificateException } || e.suppressed.any { it is SSLException } ->
                    ErrorKind.CERTIFICATE
                e is UnknownHostException -> ErrorKind.HOST_UNKNOWN
                e is SocketTimeoutException -> ErrorKind.TIMEOUT
                else -> ErrorKind.UNREACHABLE
            }
            return RemoteException(kind, e.message.orEmpty(), e)
        }
    }
}

/** Marks errors of the phone's own file, so they are not mistaken for network errors. */
inline fun <T> local(block: () -> T): T = try {
    block()
} catch (e: IOException) {
    throw e as? RemoteException ?: RemoteException(ErrorKind.FILE_UNREADABLE, e.message.orEmpty(), e)
} catch (e: SecurityException) {
    throw RemoteException(ErrorKind.FILE_UNREADABLE, e.message.orEmpty(), e)
} catch (e: UnsupportedOperationException) {
    throw RemoteException(ErrorKind.FILE_UNREADABLE, e.message.orEmpty(), e)
}

fun ByteArray.hex(): String = joinToString("") { "%02x".format(it) }

/** @return SHA-1 and number of bytes */
fun InputStream.sha1(onChunk: () -> Unit = {}): Pair<String, Long> {
    val digest = MessageDigest.getInstance("SHA-1")
    val buffer = ByteArray(64 * 1024)
    var total = 0L
    while (true) {
        val count = read(buffer)
        if (count < 0) return digest.digest().hex() to total
        digest.update(buffer, 0, count)
        total += count
        onChunk()
    }
}
