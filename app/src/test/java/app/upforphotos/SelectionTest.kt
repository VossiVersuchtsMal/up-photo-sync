package app.upforphotos

import androidx.test.core.app.ApplicationProvider
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.testing.WorkManagerTestInitHelper
import app.upforphotos.sync.Schedule
import app.upforphotos.sync.Scheduler
import app.upforphotos.ui.Selection
import app.upforphotos.ui.UpViewModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Confirming folders starts the upload, whatever the automatic upload is set to. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = TestApp::class)
class SelectionTest {
    private val app = ApplicationProvider.getApplicationContext<TestApp>()
    private val camera = Selection(all = false, folders = setOf("DCIM/Camera/"), videos = true, existing = true)

    @Before fun setUp() {
        WorkManagerTestInitHelper.initializeTestWorkManager(app)
        app.settings.update {
            it.copy(server = "http://nas:2342/", username = "anna", passwordStored = "x", connected = true, targetChosen = true)
        }
    }

    private fun waiting() = WorkManager.getInstance(app).getWorkInfosForUniqueWork(Scheduler.MANUAL).get()
        .count { it.state == WorkInfo.State.ENQUEUED }

    @Test fun `starts without automatic upload, as after a new installation`() {
        assertEquals(false, app.settings.current.autoUpload)
        UpViewModel(app).saveSelection(camera, start = true)
        assertTrue(app.settings.current.ready)
        assertEquals(1, waiting())
    }

    @Test fun `starts at once although the next planned upload is later`() {
        app.settings.update { it.copy(autoUpload = true, schedule = Schedule.DAILY) }
        UpViewModel(app).saveSelection(camera, start = true)
        assertEquals(1, waiting())
    }

    @Test fun `removing a folder starts nothing`() {
        UpViewModel(app).saveSelection(camera.copy(folders = emptySet()), start = false)
        assertEquals(0, waiting())
    }
}
