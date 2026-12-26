package app.upforphotos.net

import android.annotation.SuppressLint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.security.KeyStore
import java.security.MessageDigest
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager

/** What a server presented, for the user to compare and confirm. */
data class ServerCertificate(
    /** Host and port; the confirmation counts only for them. */
    val address: String,
    val subject: String,
    val validUntilMillis: Long,
    /** SHA-256 in hex. */
    val fingerprint: String,
    /** The user confirmed a different certificate for this server before. */
    val replacesConfirmed: Boolean = false,
)

val HttpUrl.address get() = "$host:$port"

/**
 * Lets the user accept one certificate that Android does not trust, such as a self-signed one.
 * Only exactly this certificate is accepted, and only for its server. Everything else is verified as usual.
 */
object Certificates {
    private val systemTrust: X509TrustManager by lazy {
        TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
            .apply { init(null as KeyStore?) }
            .trustManagers.filterIsInstance<X509TrustManager>().first()
    }

    /** @param fingerprint the confirmed certificate of [server], or empty */
    fun client(server: HttpUrl, fingerprint: String, base: OkHttpClient = WebDavClient.defaultHttp): OkHttpClient {
        if (fingerprint.isEmpty() || !server.isHttps) return base
        val strictNames = base.hostnameVerifier
        return base.trusting(ConfirmedOrSystem(fingerprint)).hostnameVerifier { host, session ->
            val leaf = runCatching { session.peerCertificates.firstOrNull() as? X509Certificate }.getOrNull()
            // The user confirmed this certificate for this host, whatever name is in it.
            host == server.host && leaf?.sha256() == fingerprint || strictNames.verify(host, session)
        }.build()
    }

    /**
     * Reads the certificate that [server] presents, without sending it a request.
     * @param confirmed fingerprint that already counts for this server, or empty
     * @return null if there is none, or if it is already confirmed and the problem is something else
     */
    suspend fun inspect(server: HttpUrl, confirmed: String): ServerCertificate? {
        if (!server.isHttps) return null
        val recorder = RecordAndReject()
        val probe = WebDavClient.defaultHttp.trusting(recorder)
            .callTimeout(15, TimeUnit.SECONDS).build()
        withContext(Dispatchers.IO) {
            runCatching { probe.newCall(Request.Builder().url(server).head().build()).execute().close() }
        }
        val leaf = recorder.presented ?: return null
        val fingerprint = leaf.sha256()
        if (fingerprint == confirmed) return null
        return ServerCertificate(
            server.address, leaf.subjectX500Principal.name, leaf.notAfter.time, fingerprint, confirmed.isNotEmpty(),
        )
    }

    private fun OkHttpClient.trusting(trust: X509TrustManager): OkHttpClient.Builder {
        val context = SSLContext.getInstance("TLS").apply { init(null, arrayOf(trust), null) }
        return newBuilder().sslSocketFactory(context.socketFactory, trust)
    }

    private fun X509Certificate.sha256() = MessageDigest.getInstance("SHA-256").digest(encoded).hex()

    @SuppressLint("CustomX509TrustManager")
    private class ConfirmedOrSystem(private val fingerprint: String) : X509TrustManager {
        override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) {
            if (chain.firstOrNull()?.sha256() != fingerprint) systemTrust.checkServerTrusted(chain, authType)
        }

        override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) =
            systemTrust.checkClientTrusted(chain, authType)

        override fun getAcceptedIssuers(): Array<X509Certificate> = systemTrust.acceptedIssuers
    }

    /** Notes the certificate and then breaks off the connection. */
    @SuppressLint("CustomX509TrustManager")
    private class RecordAndReject : X509TrustManager {
        @Volatile var presented: X509Certificate? = null

        override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) {
            presented = chain.firstOrNull()
            throw CertificateException("Only reading the certificate")
        }

        override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) =
            throw CertificateException("Not supported")

        override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
    }
}
