package app.upforphotos

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import app.upforphotos.data.AppSettings
import app.upforphotos.data.SecretStore
import app.upforphotos.data.Settings
import app.upforphotos.data.UploadDb
import app.upforphotos.media.MediaAccess
import app.upforphotos.net.ErrorKind
import app.upforphotos.net.ServerCertificate
import app.upforphotos.net.ServerState
import app.upforphotos.sync.FolderSync
import app.upforphotos.sync.MediaItem
import app.upforphotos.sync.Progress
import app.upforphotos.sync.Schedule
import app.upforphotos.sync.givenUp
import app.upforphotos.ui.Browser
import app.upforphotos.ui.FolderInfo
import app.upforphotos.ui.Overview
import app.upforphotos.ui.Selection
import app.upforphotos.ui.TestState
import app.upforphotos.ui.UiState
import app.upforphotos.ui.UpActions
import app.upforphotos.ui.UpScreen
import app.upforphotos.ui.Brightness
import app.upforphotos.ui.ColorProfile
import app.upforphotos.ui.UpTheme
import app.upforphotos.ui.Waiting
import app.upforphotos.update.UpdateState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog
import java.io.File

internal object Reversed : SecretStore {
    override fun encrypt(plain: String) = plain.reversed()
    override fun decrypt(stored: String) = stored.reversed()
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class StorageTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val item = MediaItem(1, "DCIM/", "a.jpg", 10, 20, 30, false)

    @Test fun `ledger survives a restart`() {
        UploadDb(context).use { it.done(item, "abc", "x/a.jpg") }
        UploadDb(context).use {
            assertTrue(it.hasContent("abc"))
            assertTrue(it.all().getValue("DCIM/a.jpg").done)
        }
    }

    @Test fun `failures count up, stop, and can be reset`() = UploadDb(context).use { db ->
        repeat(5) { db.failed(item, ErrorKind.FILE_UNREADABLE) }
        assertTrue(db.all().getValue(item.path).givenUp)
        db.failed(item.copy(size = 11), ErrorKind.FILE_UNREADABLE)
        assertEquals("a changed file starts again", 1, db.all().getValue(item.path).attempts)
        db.forgetFailures()
        assertTrue(db.all().isEmpty())
    }

    @Test fun `settings survive a restart and hide the password`() {
        val first = Settings(context, Reversed)
        first.update { it.copy(server = "https://a.test/", passwordStored = first.encrypt("geheim"), folders = setOf("A/"), lastError = ErrorKind.AUTH) }
        val second = Settings(context, Reversed)
        assertEquals(first.current, second.current)
        assertEquals("geheim", second.password())
        assertTrue(second.current.paused)
        assertFalse(second.current.toString().contains("geheim"))
    }
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = android.app.Application::class, qualifiers = "de-w400dp-h860dp-xhdpi")
class ScreenTest {
    @get:Rule val compose = createComposeRule()

    private val settings = AppSettings(
        server = "https://fotos.example.com/", username = "anna", passwordStored = "x", target = "Handy/Pixel 8",
        connected = true, targetChosen = true, foldersChosen = true, folders = setOf("DCIM/Camera/", "Pictures/Screenshots/"),
        lastSyncMillis = System.currentTimeMillis(), autoUpload = true, sinceSec = 1_760_000_000, lastRunMillis = 1_766_000_000_000,
    )
    private val overview = Overview(
        pending = 128, synced = listOf(
            FolderSync("DCIM/Camera/", done = 3852, open = 128, lastMillis = 1_766_000_000_000),
            FolderSync("Pictures/Screenshots/", done = 410, failed = 2, older = 7, lastMillis = 1_765_900_000_000, error = ErrorKind.TOO_LARGE),
        ),
        folders = listOf(
            FolderInfo("DCIM/Camera/", 3980), FolderInfo("Pictures/Screenshots/", 412),
            FolderInfo("Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Images/", 208), FolderInfo("Download/", 12),
        ),
    )

    private fun shot(name: String, state: UiState, tab: Int = 0, actions: UpActions = object : UpActions {}) {
        compose.setContent { UpTheme(state.settings.brightness, state.settings.profile) { UpScreen(state, actions, tab) } }
        compose.waitForIdle()
        val file = File("build/screens/$name.png").apply { parentFile!!.mkdirs() }
        val view = (compose.onRoot().fetchSemanticsNode().root as ViewRootForTest).view
        val image = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        compose.runOnIdle { view.draw(Canvas(image)) }
        file.outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun dialogShot(name: String) {
        compose.waitForIdle()
        val view = ShadowDialog.getLatestDialog().window!!.decorView
        val image = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        compose.runOnIdle { view.draw(Canvas(image)) }
        File("build/screens/$name.png").outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun start() = shot("1_start", UiState(AppSettings(), MediaAccess.NONE, Overview()))

    @Test @Config(qualifiers = "+h1300dp")
    fun uploading() = shot("2_uploading", UiState(settings, overview = overview, progress = Progress("PXL_20261224_183012.jpg", 17, 128, 3_100_000, 5_000_000, "DCIM/Camera/")))

    @Test fun idle() {
        var started = false
        shot("3_idle", UiState(settings, overview = overview), actions = object : UpActions {
            override fun uploadNow() { started = true }
        })
        compose.onNodeWithText("Jetzt hochladen").performClick()
        assertTrue(started)
    }

    @Test @Config(qualifiers = "+night")
    fun paused() = shot("4_paused_night", UiState(settings.copy(lastError = ErrorKind.AUTH), overview = overview.copy(failed = 2, failedWith = ErrorKind.TOO_LARGE)))

    @Test fun folders() {
        var changed = settings
        var started = false
        shot("5_folders", UiState(settings, overview = overview), 1, object : UpActions {
            override fun saveSelection(selection: Selection, start: Boolean) { changed = selection.applyTo(changed); started = start }
        })
        compose.onNodeWithText("Auswahl ist gespeichert").assertIsNotEnabled()
        compose.onNodeWithText("Download").performClick()
        assertEquals("nothing changes before it is confirmed", settings, changed)
        compose.onNodeWithText("Auswahl übernehmen").performClick()
        compose.onNodeWithText("In deiner Auswahl liegen 4404 Dateien", substring = true).assertExists()
        assertEquals(settings, changed)
        compose.onNodeWithText("Abbrechen").performClick()
        assertEquals(settings, changed)
        compose.onNodeWithText("Auswahl übernehmen").performClick()
        compose.onNodeWithText("Alle hochladen").performClick()
        assertEquals(settings.folders + "Download/", changed.folders)
        assertTrue(changed.includeExisting)
        assertTrue("the confirmation starts the upload", started)
        compose.onNodeWithText("Ordner im Sync").assertExists()
    }

    /** Everything on the server: one line per folder, details on demand. */
    @Test fun done() {
        var started = false
        val path = "Pictures/Ausflug 2026/"
        val folders = listOf(FolderSync(path, done = 62, lastMillis = 1_766_000_000_000), FolderSync("DCIM/Camera/", done = 3980, lastMillis = 1_766_000_000_000))
        shot("k_done", UiState(settings, overview = Overview(synced = folders), waiting = Waiting.AUTOMATIC), 0, object : UpActions {
            override fun uploadNow() { started = true }
        })
        compose.onNodeWithText("Fertig").assertExists()
        compose.onNodeWithText("4042 von 4042 Dateien auf dem Server").assertExists()
        compose.onNodeWithText("Wann?").assertDoesNotExist()
        compose.onNodeWithText("62 von 62 Dateien auf dem Server").assertDoesNotExist()
        compose.onNodeWithText("Ausflug 2026").performClick()
        compose.onNodeWithText("62 von 62 Dateien auf dem Server").assertExists()
        compose.onNodeWithText("Jetzt synchronisieren").performClick()
        assertTrue(started)
    }

    @Test fun overdue() {
        val old = settings.copy(lastSyncMillis = System.currentTimeMillis() - 9 * 86_400_000L, autoUpload = false, remind = true)
        assertFalse(old.copy(remind = false).syncOverdue)
        assertFalse(old.copy(remindDays = 14).syncOverdue)
        assertFalse(old.copy(lastSyncMillis = 0).syncOverdue)
        shot("l_overdue", UiState(old, overview = Overview(synced = listOf(FolderSync("DCIM/Camera/", done = 62)))))
        compose.onNodeWithText("Seit 9 Tagen nicht synchronisiert").assertExists()
        compose.onNodeWithText("Einrichten").performClick()
        compose.onNodeWithText("An Synchronisierung erinnern").assertExists()
    }

    @Test @Config(qualifiers = "+h1700dp")
    fun settingsPage() {
        var changed = settings
        shot("m_settings", UiState(settings.copy(remind = true), overview = overview), 2, object : UpActions {
            override fun change(update: (AppSettings) -> AppSettings) { changed = update(changed) }
        })
        compose.onNodeWithText("Angemeldet als anna").assertExists()
        compose.onNodeWithText("Passwort oder App-Passwort").assertDoesNotExist()
        compose.onNodeWithText("14 Tage").performScrollTo().performClick()
        assertEquals(14, changed.remindDays)
    }

    @Test fun server() {
        var sent = ""
        shot("6_server", UiState(settings.copy(server = "http://192.168.1.20:2342/", canAskIndex = true, connected = false)), 2, object : UpActions {
            override fun testConnection(server: String, username: String, password: String) {
                sent = "$server|$username|$password"
            }
        })
        compose.onNodeWithText("Passwort oder App-Passwort").performTextInput("neu")
        compose.onNodeWithText("Zeigen").performClick()
        compose.onNodeWithText("neu").assertExists()
        compose.onNodeWithText("Anmelden").performClick()
        assertEquals("http://192.168.1.20:2342/|anna|neu", sent)
    }

    @Test fun onlyOlderFiles() {
        var changed = settings
        shot("9_older", UiState(settings.copy(schedule = Schedule.DAILY), overview = Overview(older = 412)), 0, object : UpActions {
            override fun change(update: (AppSettings) -> AppSettings) { changed = update(changed) }
        })
        compose.onNodeWithText("Keine neuen Fotos").assertExists()
        compose.onNodeWithText("Ältere auch hochladen (412)").performClick()
        assertTrue(changed.includeExisting)
    }

    @Test fun daily() {
        var changed = settings
        shot("n_daily", UiState(settings.copy(schedule = Schedule.DAILY), overview = overview), 2, object : UpActions {
            override fun change(update: (AppSettings) -> AppSettings) { changed = update(changed) }
        })
        compose.onNodeWithText("Ändern").performScrollTo().performClick()
        compose.onNodeWithText("OK").performClick()
        assertEquals(120, changed.dailyMinute)
    }

    /** A folder that was only ticked in an earlier version must be confirmed first. */
    @Test fun firstSelection() {
        var started = false
        var changed = settings.copy(foldersChosen = false, folders = setOf("DCIM/Camera/"))
        assertFalse(changed.ready)
        shot("b_first_selection", UiState(changed, overview = overview), 0, object : UpActions {
            override fun saveSelection(selection: Selection, start: Boolean) { changed = selection.applyTo(changed); started = start }
        })
        compose.onNodeWithText("Auswahl übernehmen").performClick()
        compose.onNodeWithText("Diese Ordner synchronisieren?").assertExists()
        dialogShot("e_confirm")
        assertFalse(changed.ready)
        compose.onNodeWithText("Nur neue").performClick()
        assertTrue(changed.ready)
        assertFalse(changed.includeExisting)
        assertTrue("the confirmation starts the upload", started)
    }

    @Test fun lookDark() {
        var chosen: Pair<Brightness, ColorProfile>? = null
        shot("g_look_violet", UiState(settings.copy(brightness = Brightness.DARK, profile = ColorProfile.VIOLET), overview = overview), 2, object : UpActions {
            override fun setLook(brightness: Brightness, profile: ColorProfile) { chosen = brightness to profile }
        })
        compose.onNodeWithText("Glut").performScrollTo().performClick()
        assertEquals(Brightness.DARK to ColorProfile.EMBER, chosen)
        compose.onNodeWithText("Hell").performScrollTo().performClick()
        assertEquals(Brightness.LIGHT to ColorProfile.VIOLET, chosen)
    }

    @Test fun lookLagoon() = shot("h_lagoon", UiState(settings.copy(brightness = Brightness.LIGHT, profile = ColorProfile.LAGOON), overview = overview))
    @Test fun lookEmber() = shot("i_ember", UiState(settings.copy(brightness = Brightness.LIGHT, profile = ColorProfile.EMBER), overview = overview))
    @Test fun lookEmberDark() = shot("j_ember_dark", UiState(settings.copy(brightness = Brightness.DARK, profile = ColorProfile.EMBER), overview = overview))

    @Test @Config(qualifiers = "+h1300dp")
    fun info() {
        var checks = 0
        shot("c_info", UiState(settings, overview = overview, update = UpdateState(installed = "1.0.0")), 3, object : UpActions {
            override fun checkForUpdate() { checks++ }
        })
        compose.onNodeWithText("deinen eigenen PhotoPrism-Server", substring = true).assertExists()
        compose.onNodeWithText("Inoffizielle App", substring = true).assertExists()
        compose.onNodeWithText("eingetragene Marke", substring = true).assertExists()
        compose.onNodeWithText("Version 1.0.0").performScrollTo().performClick()
        assertEquals(1, checks)
        compose.onNodeWithText("Was ist neu").performScrollTo().performClick()
        compose.onNodeWithText("Erste öffentliche Version", substring = true).assertExists()
        dialogShot("f_whats_new")
    }

    @Test fun newVersion() {
        var hidden = ""
        shot("d_update", UiState(settings, overview = overview, update = UpdateState(installed = "1.0.0", latest = "1.1.0")), 0, object : UpActions {
            override fun dismissUpdate(version: String) { hidden = version }
        })
        compose.onNodeWithText("Version 1.1.0 ist verfügbar").assertExists()
        compose.onNodeWithText("Ausblenden").performClick()
        assertEquals("1.1.0", hidden)
    }

    @Test fun interval() {
        var changed = settings
        shot("a_interval", UiState(settings.copy(schedule = Schedule.INTERVAL, chargingOnly = true), overview = overview), 2, object : UpActions {
            override fun change(update: (AppSettings) -> AppSettings) { changed = update(changed) }
        })
        compose.onNodeWithText("12 Std.").performScrollTo().performClick()
        assertEquals(12, changed.intervalHours)
    }

    private val certificate = ServerCertificate("nas.example.com:2342", "CN=nas.example.com", 1_830_000_000_000, "3fa94c0d".repeat(8))

    @Test fun certificate() {
        val answers = mutableListOf<Boolean>()
        val actions = object : UpActions {
            override fun answerCertificate(trust: Boolean) { answers += trust }
        }
        compose.setContent { UpTheme { UpScreen(UiState(settings.copy(connected = false), test = TestState.Asking(certificate)), actions, 2) } }
        compose.onNodeWithText("Diesem Zertifikat vertrauen?").assertExists()
        dialogShot("m_certificate")
        compose.onNodeWithText("Vertrauen").performClick()
        compose.onNodeWithText("Abbrechen").performClick()
        assertEquals(listOf(true, false), answers)
    }

    @Test fun certificateChanged() {
        compose.setContent { UpTheme { UpScreen(UiState(settings, test = TestState.Asking(certificate.copy(replacesConfirmed = true))), object : UpActions {}, 2) } }
        compose.onNodeWithText("Das Zertifikat hat sich geändert").assertExists()
        dialogShot("o_certificate_changed")
    }

    @Test fun certificateCheck() {
        var tested = ""
        shot("p_certificate_problem", UiState(settings.copy(lastError = ErrorKind.CERTIFICATE), overview = overview), 0, object : UpActions {
            override fun testConnection(server: String, username: String, password: String) { tested = "$server|$username|$password" }
        })
        compose.onNodeWithText("Zertifikat prüfen").performClick()
        assertEquals("https://fotos.example.com/|anna|", tested)
    }

    @Test fun serverReachable() {
        shot("q_server_ok", UiState(settings, overview = overview.copy(pending = 0), server = ServerState.REACHABLE))
        compose.onNodeWithText("Server erreichbar").assertExists()
        compose.onNodeWithText("Neu prüfen").assertDoesNotExist()
    }

    @Test fun serverWithoutWifi() {
        var checks = 0
        val state = UiState(settings, overview = overview.copy(networkOk = false), waiting = Waiting.ASKED, server = ServerState.UNREACHABLE, onWifi = false)
        shot("r_no_wifi", state, 0, object : UpActions { override fun checkServer() { checks++ } })
        compose.onNodeWithText("Wartet auf WLAN").assertExists()
        compose.onNodeWithText("Der Upload startet von selbst", substring = true).assertExists()
        compose.onNodeWithText("Einen Server im Heimnetz", substring = true).assertExists()
        compose.onNodeWithText("Neu prüfen").performClick()
        assertEquals(1, checks)
    }

    @Test @Config(qualifiers = "+night")
    fun serverSwitchedOff() {
        shot("s_server_off", UiState(settings, overview = overview, server = ServerState.UNREACHABLE))
        compose.onNodeWithText("Gastnetz", substring = true).assertExists()
    }

    @Test fun pickerWithoutWifi() {
        shot("t_picker_no_wifi", UiState(settings, browser = Browser(emptyList(), emptyList(), ErrorKind.TIMEOUT), onWifi = false), 2)
        compose.onNodeWithText("Einen Server im Heimnetz", substring = true).assertExists()
    }

    /** Pictures for the README. */
    private fun readme(suffix: String, page: Int) {
        val camera = FolderSync("DCIM/Camera/", done = 3980, lastMillis = 1_766_000_000_000)
        val trip = FolderSync(if (suffix.isEmpty()) "Pictures/Trip 2026/" else "Pictures/Ausflug 2026/", done = 62)
        when (page) {
            0 -> shot("readme_upload$suffix", UiState(settings, overview = Overview(synced = listOf(camera, trip)), server = ServerState.REACHABLE))
            1 -> shot("readme_problem-dark$suffix", UiState(settings.copy(brightness = Brightness.DARK), overview = overview, server = ServerState.REACHABLE))
            else -> shot("readme_settings$suffix", UiState(settings, overview = overview), 2)
        }
    }

    @Test @Config(qualifiers = "en-w400dp-h860dp-xhdpi") fun readmeUpload() = readme("", 0)
    @Test @Config(qualifiers = "en-w400dp-h860dp-xhdpi") fun readmeProblem() = readme("", 1)
    @Test @Config(qualifiers = "en-w400dp-h860dp-xhdpi") fun readmeSettings() = readme("", 2)
    @Test fun readmeUploadGerman() = readme("-de", 0)
    @Test fun readmeProblemGerman() = readme("-de", 1)
    @Test fun readmeSettingsGerman() = readme("-de", 2)

    @Test fun picker() {
        val calls = mutableListOf<String>()
        val state = UiState(settings.copy(targetChosen = false), browser = Browser(listOf("Familie"), listOf("2023", "2024", "Handy")))
        shot("8_picker", state, 2, object : UpActions {
            override fun browse(path: List<String>) { calls += "open " + path.joinToString("/") }
            override fun useFolder(path: List<String>, newFolder: String) { calls += "use " + (path + newFolder).joinToString("/") }
        })
        compose.onNodeWithText("Handy").performClick()
        compose.onNodeWithText("Zurück").performClick()
        compose.onNodeWithText("Neuer Unterordner (optional)").performTextInput("Pixel")
        compose.onNodeWithText("Ordner anlegen und verwenden").performClick()
        assertEquals(listOf("open Familie/Handy", "open ", "use Familie/Pixel"), calls)
    }

    @Test @Config(qualifiers = "en-w400dp-h860dp-xhdpi")
    fun serverError() = shot("7_server_error_en", UiState(settings, test = TestState.Failed(ErrorKind.CERTIFICATE, "Trust anchor for certification path not found.")), 2)
}
