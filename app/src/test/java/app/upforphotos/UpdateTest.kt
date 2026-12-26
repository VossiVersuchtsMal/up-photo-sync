package app.upforphotos

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.upforphotos.update.RELEASES
import app.upforphotos.update.UpdateChecker
import app.upforphotos.update.WhatsNew
import app.upforphotos.update.isNewer
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class UpdateTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val web = MockWebServer()
    private val day = 24 * 60 * 60 * 1000L
    private fun checker() = UpdateChecker(context, OkHttpClient(), web.url("/latest").toString(), "0.1.1")
    private fun answer(code: Int, body: String = "") = web.enqueue(MockResponse().setResponseCode(code).setBody(body))

    @After fun stop() = web.shutdown()

    @Test fun `compares versions by number`() {
        assertTrue(isNewer("0.1.10", "0.1.9")); assertTrue(isNewer("v1.0", "0.9.9")); assertTrue(isNewer("0.2", "0.1.1"))
        assertFalse(isNewer("0.1.1", "0.1.1")); assertFalse(isNewer("0.1", "0.1.0")); assertFalse(isNewer("beta", "0.1.1"))
    }

    @Test fun `asks once a day and can hide a version`() = runBlocking {
        answer(200, """{"tag_name":"v0.2.0"}"""); answer(200, """{"tag_name":"v0.3.0"}""")
        val checker = checker()
        checker.checkIfDue(day * 10)
        checker.checkIfDue(day * 10 + 1000)
        assertEquals(1, web.requestCount)
        assertEquals("0.2.0", checker.state.value.announced)
        checker.dismiss("0.2.0")
        val restarted = checker()
        assertNull(restarted.state.value.announced)
        assertEquals("still shown next to the version", "0.2.0", restarted.state.value.available)
        restarted.checkIfDue(day * 11)
        assertEquals("0.3.0", restarted.state.value.announced)
        assertNull(web.takeRequest().getHeader("Authorization"))
    }

    @Test fun `switched off, failed and unpublished`() = runBlocking {
        val checker = checker()
        checker.setEnabled(false)
        checker.checkIfDue(day * 10)
        assertEquals(0, web.requestCount)
        checker.setEnabled(true)
        answer(403)
        checker.checkIfDue(day * 10)
        assertTrue(checker.state.value.failed)
        assertEquals("a failed check is repeated", 0, checker.state.value.checkedMillis)
        answer(404)
        checker.checkNow(day * 10)
        assertFalse(checker.state.value.failed)
        assertNull(checker.state.value.available)
    }

    @Test fun `news appear once after an update and not after installation`() {
        assertEquals(BuildConfig.VERSION_NAME, RELEASES.first().version)
        assertFalse(WhatsNew(context, "0.1.1").isDue())
        val updated = WhatsNew(context, "0.2.0")
        assertTrue(updated.isDue())
        updated.markSeen()
        assertFalse(WhatsNew(context, "0.2.0").isDue())
    }
}
