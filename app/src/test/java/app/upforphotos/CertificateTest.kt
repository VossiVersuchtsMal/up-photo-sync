package app.upforphotos

import androidx.test.core.app.ApplicationProvider
import androidx.work.testing.WorkManagerTestInitHelper
import app.upforphotos.data.SecretStore
import app.upforphotos.data.Settings
import app.upforphotos.net.Certificates
import app.upforphotos.net.ErrorKind
import app.upforphotos.net.RemoteException
import app.upforphotos.net.RemotePaths
import app.upforphotos.net.ServerState
import app.upforphotos.net.WebDavClient
import app.upforphotos.net.checkServer
import app.upforphotos.ui.TestState
import app.upforphotos.ui.UpViewModel
import kotlinx.coroutines.runBlocking
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okhttp3.tls.HandshakeCertificates
import okhttp3.tls.HeldCertificate
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

class TestApp : App() {
    override val secrets: SecretStore get() = Reversed
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = TestApp::class)
class CertificateTest {
    private val servers = mutableListOf<MockWebServer>()

    @After fun close() = servers.forEach { it.shutdown() }

    /** A server whose self-signed certificate does not even contain its address. */
    private fun start(name: String, port: Int = 0) = MockWebServer().apply {
        val own = HeldCertificate.Builder().commonName(name).addSubjectAlternativeName("$name.test").build()
        useHttps(HandshakeCertificates.Builder().heldCertificate(own).build().sslSocketFactory(), false)
        dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest) =
                if (request.path!!.startsWith("/originals")) MockResponse().setResponseCode(207).setBody("<d:response/>")
                else MockResponse().setResponseCode(404)
        }
        start(port)
        servers += this
    }

    private val MockWebServer.address: HttpUrl get() = RemotePaths.parseServer("https://127.0.0.1:$port")!!

    private fun problem(server: HttpUrl, fingerprint: String): ErrorKind? = runBlocking {
        try {
            WebDavClient(server, "anna", "geheim", Certificates.client(server, fingerprint)).check()
            null
        } catch (e: RemoteException) { e.kind }
    }

    @Test fun `only the confirmed certificate is accepted`() = runBlocking {
        val home = start("home")
        val other = start("other")
        assertEquals(ErrorKind.CERTIFICATE, problem(home.address, ""))
        val shown = Certificates.inspect(home.address, "")!!
        assertEquals("127.0.0.1:${home.port}", shown.address)
        assertTrue(shown.subject, "home" in shown.subject)
        assertEquals(64, shown.fingerprint.length)
        assertFalse(shown.replacesConfirmed)
        assertEquals("nothing may be sent before the confirmation", 0, home.requestCount)

        assertEquals(null, problem(home.address, shown.fingerprint))
        assertEquals("already confirmed", null, Certificates.inspect(home.address, shown.fingerprint))
        assertEquals(ErrorKind.CERTIFICATE, problem(other.address, shown.fingerprint))
        assertTrue(Certificates.inspect(other.address, shown.fingerprint)!!.replacesConfirmed)
        assertEquals(0, other.requestCount)
    }

    @Test fun `the confirmation does not count for another host name`() = runBlocking {
        val home = start("home")
        val fingerprint = Certificates.inspect(home.address, "")!!.fingerprint
        val http = Certificates.client(home.address, fingerprint)
        val elsewhere = home.address.newBuilder().host("localhost").build()
        assertEquals(fingerprint, Certificates.inspect(elsewhere, "")!!.fingerprint)
        val kind = try {
            WebDavClient(elsewhere, "anna", "geheim", http).check()
            null
        } catch (e: RemoteException) { e.kind }
        assertEquals(ErrorKind.CERTIFICATE, kind)
        assertEquals(0, home.requestCount)
    }

    @Test fun `sees whether the server answers without sending the sign-in`() = runBlocking {
        val plain = OkHttpClient()
        val home = start("home")
        assertEquals(ServerState.CERTIFICATE, checkServer(home.address, plain))
        val fingerprint = Certificates.inspect(home.address, "")!!.fingerprint
        // The page itself may be missing; any answer shows that the server is there.
        assertEquals(ServerState.REACHABLE, checkServer(home.address, Certificates.client(home.address, fingerprint)))
        assertEquals(null, home.takeRequest().getHeader("Authorization"))
        MockWebServer().use { proxy ->
            proxy.enqueue(MockResponse().setResponseCode(502))
            assertEquals(ServerState.UNREACHABLE, checkServer(proxy.url("/"), plain))
        }
        val free = java.net.ServerSocket(0).use { it.localPort }
        assertEquals(ServerState.UNREACHABLE, checkServer(RemotePaths.parseServer("http://127.0.0.1:$free")!!, plain))
    }

    @Test fun `asks, remembers the answer and asks again after a change`() {
        val app = ApplicationProvider.getApplicationContext<TestApp>()
        WorkManagerTestInitHelper.initializeTestWorkManager(app)
        val model = UpViewModel(app)
        fun result(action: () -> Unit): TestState {
            action()
            val end = System.currentTimeMillis() + 20_000
            while (System.currentTimeMillis() < end) {
                shadowOf(app.mainLooper).idle()
                val test = model.state.value.test
                if (test != TestState.Running && test != TestState.Idle) return test
                Thread.sleep(20)
            }
            throw AssertionError("no answer")
        }
        // With a fixed port from the start, Linux allows the renewed server to take it over at once.
        val home = start("home", java.net.ServerSocket(0).use { it.localPort })
        val address = home.address.toString()

        val first = result { model.testConnection(address, "anna", "geheim") } as TestState.Asking
        assertEquals(TestState.Failed(ErrorKind.CERTIFICATE, ""), result { model.answerCertificate(false) })
        assertFalse(app.settings.current.connected)
        assertEquals("", app.settings.current.certificate)
        assertEquals(0, home.requestCount)

        result { model.testConnection(address, "anna", "geheim") }
        assertEquals(TestState.Ok, result { model.answerCertificate(true) })
        assertEquals(first.certificate.fingerprint, app.settings.current.certificate)
        // The background upload reads the stored settings.
        runBlocking { Settings(app, Reversed).client()!!.check() }

        val port = home.port
        home.shutdown()
        val renewed = start("renewed", port)
        val background = runBlocking {
            try {
                Settings(app, Reversed).client()!!.check()
                null
            } catch (e: RemoteException) { e.kind }
        }
        assertEquals(ErrorKind.CERTIFICATE, background)
        assertTrue("stops until the user confirms", ErrorKind.CERTIFICATE.needsUser)
        app.settings.update { it.copy(lastError = background) }
        assertTrue(app.settings.current.paused)

        val second = result { model.testConnection(address, "anna", "") } as TestState.Asking
        assertTrue(second.certificate.replacesConfirmed)
        assertEquals(0, renewed.requestCount)
        assertEquals(TestState.Ok, result { model.answerCertificate(true) })
        assertEquals(second.certificate.fingerprint, app.settings.current.certificate)
        assertFalse(app.settings.current.paused)
    }
}
