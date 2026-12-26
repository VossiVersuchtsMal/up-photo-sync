package app.upforphotos

import okhttp3.Credentials
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okhttp3.mockwebserver.SocketPolicy
import java.net.URLDecoder
import java.text.SimpleDateFormat
import java.util.Collections
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/** Behaves like PhotoPrism's WebDAV endpoint in the points that matter to the app (see internal/server/webdav.go). */
class FakePhotoPrism(val user: String = "tester", val password: String = "abcDE1-abcDE2-abcDE3-abcDE4") : Dispatcher() {
    class Stored(val bytes: ByteArray, val modified: Long)

    val files = Collections.synchronizedMap(sortedMapOf<String, Stored>())
    val folders = Collections.synchronizedSet(sortedSetOf(""))
    val log = Collections.synchronizedList(mutableListOf<String>())
    val indexed = mutableSetOf<String>()

    /** false = the app password is limited to WebDAV */
    var apiAllowed = false
    /** Return a response to replace the normal behaviour. */
    var intercept: (RecordedRequest) -> MockResponse? = { null }

    val web = MockWebServer().apply { dispatcher = this@FakePhotoPrism }
    val address get() = web.url("/").toString()
    val writes get() = log.filter { it.startsWith("PUT") }

    override fun dispatch(request: RecordedRequest): MockResponse {
        val path = request.requestUrl!!.pathSegments.joinToString("/").trimEnd('/')
        log += "${request.method} $path"
        intercept(request)?.let { return it }
        if (path.startsWith("api/v1/files/")) {
            if (!apiAllowed || request.getHeader("Authorization") != "Bearer $password") return code(401)
            val hash = path.substringAfterLast('/')
            return if (hash in indexed) code(200).setBody("""{"UID":"f1","Hash":"$hash","Missing":false}""") else code(404)
        }
        if (path != "originals" && !path.startsWith("originals/")) return code(404)
        if (request.getHeader("Authorization") != Credentials.basic(user, password, Charsets.UTF_8)) {
            return code(401).setHeader("WWW-Authenticate", "Basic realm=\"WebDAV Authorization Required\"")
        }
        val name = path.removePrefix("originals").trimStart('/')
        val parent = name.substringBeforeLast('/', "")
        return when (request.method) {
            "PROPFIND" -> when {
                name in folders && request.getHeader("Depth") == "1" -> code(207).setBody(listing(name))
                name in folders -> code(207).setBody("<D:multistatus xmlns:D=\"DAV:\"><D:resourcetype><D:collection/></D:resourcetype></D:multistatus>")
                else -> files[name]?.let { code(207).setBody(properties(it)) } ?: code(404)
            }
            "MKCOL" -> when {
                name in folders || name in files -> code(405)
                parent !in folders -> code(409)
                else -> code(201).also { folders += name }
            }
            "PUT" -> if (parent !in folders) code(404) else {
                files[name] = Stored(request.body.readByteArray(), request.getHeader("X-OC-MTime")!!.toLong())
                code(201)
            }
            "MOVE" -> {
                val target = URLDecoder.decode(request.getHeader("Destination")!!.replace("+", "%2B"), "UTF-8")
                    .removePrefix("/originals/")
                when {
                    name !in files -> code(404)
                    target in files && request.getHeader("Overwrite") == "F" -> code(412)
                    else -> code(201).also { files[target] = files.remove(name)!! }
                }
            }
            "GET" -> files[name]?.let { code(200).setBody(okio.Buffer().write(it.bytes)) } ?: code(404)
            else -> code(405)
        }
    }

    private fun listing(name: String): String {
        fun href(path: String) = web.url("/originals").newBuilder().addPathSegments(path).build().encodedPath.replace("&", "&amp;")
        val inside = { it: String -> it.isNotEmpty() && it != name && it.substringBeforeLast('/', "") == name }
        return "<?xml version=\"1.0\"?><D:multistatus xmlns:D=\"DAV:\">" +
            (folders.filter(inside) + name).joinToString("") {
                "<D:response><D:href>${href(it)}/</D:href><D:propstat><D:prop><D:resourcetype><D:collection xmlns:D=\"DAV:\"/></D:resourcetype></D:prop></D:propstat></D:response>"
            } + files.keys.filter(inside).joinToString("") {
                "<D:response><D:href>${href(it)}</D:href><D:propstat><D:prop><D:resourcetype></D:resourcetype></D:prop></D:propstat></D:response>"
            } + "</D:multistatus>"
    }

    private fun properties(file: Stored): String {
        val date = SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss 'GMT'", Locale.US).apply { timeZone = TimeZone.getTimeZone("GMT") }
        return "<D:multistatus xmlns:D=\"DAV:\"><D:response><D:propstat><D:prop><D:resourcetype></D:resourcetype>" +
            "<D:getcontentlength>${file.bytes.size}</D:getcontentlength>" +
            "<D:getlastmodified>${date.format(Date(file.modified * 1000))}</D:getlastmodified>" +
            "</D:prop></D:propstat></D:response></D:multistatus>"
    }

    companion object {
        fun code(code: Int): MockResponse = MockResponse().setResponseCode(code)
        fun cut(): MockResponse = MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AFTER_REQUEST)
    }
}
