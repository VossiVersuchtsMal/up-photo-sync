package app.upforphotos

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import androidx.test.core.app.ApplicationProvider
import app.upforphotos.data.UploadDb
import app.upforphotos.net.RemotePaths
import app.upforphotos.net.WebDavClient
import app.upforphotos.net.sha1
import app.upforphotos.sync.MediaItem
import app.upforphotos.sync.MediaSource
import app.upforphotos.sync.SyncEngine
import app.upforphotos.sync.SyncOptions
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.random.Random

/**
 * Runs the real upload code against a real server. Started by tools/test-server.ps1, skipped otherwise.
 * Only writes generated pictures into its own folder and deletes nothing.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = android.app.Application::class)
class LiveServerTest {
    private val report = StringBuilder()
    private fun note(text: String) { report.appendLine(text); println(text) }

    @Test fun `upload to the real server`() {
        val address = System.getenv("UP_TEST_SERVER").orEmpty()
        assumeTrue(address.isNotEmpty())
        try {
            runBlocking { test(address, System.getenv("UP_TEST_USER").orEmpty(), System.getenv("UP_TEST_PASSWORD").orEmpty()) }
            note("ERGEBNIS: alles in Ordnung")
        } catch (e: Throwable) {
            note("ERGEBNIS: Fehler: $e")
            throw e
        } finally {
            File("build/live-test.txt").apply { parentFile!!.mkdirs() }.writeText(report.toString())
        }
    }

    @Test fun `the same steps work with the fake server`() = runBlocking {
        val fake = FakePhotoPrism()
        try { test(fake.address, fake.user, fake.password) } finally { fake.web.shutdown() }
    }

    private suspend fun test(address: String, user: String, password: String) {
        val client = WebDavClient(RemotePaths.parseServer(address)!!, user, password)
        client.check()
        note("Anmeldung: in Ordnung")
        note("Ordner auf oberster Ebene gefunden: ${client.listFolders(emptyList()).size}")
        val mayAsk = client.isIndexed("0".repeat(40)) != null
        note("Abfrage, ob ein Foto schon in PhotoPrism ist: ${if (mayAsk) "erlaubt" else "mit diesem Passwort nicht erlaubt"}")

        val target = listOf("Up-Test", "Lauf-${System.currentTimeMillis() / 1000}")
        val time = 1_735_000_000L
        val pictures = listOf("IMG_1.jpg", "PXL_2~3.jpg", "Grün & Blau #1.jpg").mapIndexed { index, name ->
            val bytes = picture()
            MediaItem(index + 1L, "DCIM/Camera/", name, bytes.size.toLong(), time + index, time, false) to bytes
        }.toMap().toMutableMap()
        val phone = object : MediaSource {
            override fun scan() = pictures.keys.toList()
            override fun open(item: MediaItem) = pictures.getValue(item).inputStream()
        }
        val options = SyncOptions(true, emptySet(), true, 0, target, mayAsk)
        UploadDb(ApplicationProvider.getApplicationContext<Context>()).use { db ->
            val first = SyncEngine(phone, db, client, options).run()
            assertNull(first.stoppedBy)
            assertEquals(3, first.uploaded)
            for ((item, bytes) in pictures) {
                val path = target + listOf("DCIM", "Camera", RemotePaths.segment(item.name))
                assertEquals(bytes.inputStream().sha1().first, client.remoteSha1(path))
                assertEquals("Datum von ${item.name}", item.modifiedSec, client.stat(path)?.modifiedSec)
            }
            note("3 Testbilder hochgeladen; Inhalt und Datum stimmen auf dem Server")

            assertEquals(0, SyncEngine(phone, db, client, options).run().uploaded)
            db.clear()
            val again = SyncEngine(phone, db, client, options).run()
            assertEquals(0, again.uploaded)
            assertEquals(3, again.alreadyThere)
            note("Zweiter Durchlauf, auch mit leerer Upload-Liste: nichts doppelt")

            val other = picture()
            pictures[MediaItem(9, "DCIM/Camera/", "IMG_1.jpg", other.size.toLong(), time + 9, time, false)] = other
            pictures.keys.removeAll { it.id == 1L }
            assertEquals(1, SyncEngine(phone, db, client, options).run().uploaded)
            val renamed = RemotePaths.withSuffix("IMG_1.jpg", other.inputStream().sha1().first.take(8))
            assertTrue(client.stat(target + listOf("DCIM", "Camera", renamed)) != null)
            note("Gleicher Name mit anderem Inhalt: beide Bilder sind vorhanden")
        }
        note("Testbilder liegen in originals/${target.joinToString("/")}")
    }

    /** A colourful picture that differs in every run. */
    private fun picture(): ByteArray {
        val bitmap = Bitmap.createBitmap(640, 480, Bitmap.Config.ARGB_8888)
        val seed = Random.nextInt()
        for (y in 0 until 480) for (x in 0 until 640) {
            bitmap.setPixel(x, y, Color.rgb((x + seed) and 255, (y * 2 + (seed shr 8)) and 255, (x + y + (seed shr 16)) and 255))
        }
        return ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.JPEG, 90, it) }.toByteArray()
    }
}
