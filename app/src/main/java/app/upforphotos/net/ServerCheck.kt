package app.upforphotos.net

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.TimeUnit

enum class ServerState { CHECKING, REACHABLE, UNREACHABLE, CERTIFICATE }

/** Finds out whether the server answers at all. Sends neither user name nor password. */
suspend fun checkServer(server: HttpUrl, http: OkHttpClient): ServerState = withContext(Dispatchers.IO) {
    val client = http.newBuilder().followRedirects(false).followSslRedirects(false).callTimeout(6, TimeUnit.SECONDS).build()
    val request = Request.Builder().url(server.newBuilder().addPathSegments("api/v1/status").build()).build()
    try {
        // Behind a reverse proxy these codes mean that PhotoPrism itself does not run.
        client.newCall(request).execute().use { if (it.code in 502..504) ServerState.UNREACHABLE else ServerState.REACHABLE }
    } catch (e: IOException) {
        if (WebDavClient.translate(e).kind == ErrorKind.CERTIFICATE) ServerState.CERTIFICATE else ServerState.UNREACHABLE
    }
}
