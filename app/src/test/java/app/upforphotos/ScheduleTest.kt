package app.upforphotos

import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.NetworkType
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.testing.SynchronousExecutor
import androidx.work.testing.WorkManagerTestInitHelper
import app.upforphotos.data.AppSettings
import app.upforphotos.net.ErrorKind
import app.upforphotos.sync.Schedule
import app.upforphotos.sync.Scheduler
import app.upforphotos.sync.nextStart
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.ZonedDateTime

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ScheduleTest {
    private val app = ApplicationProvider.getApplicationContext<App>()
    private val work get() = WorkManager.getInstance(app)
    private val on = AppSettings(connected = true, targetChosen = true, foldersChosen = true, autoUpload = true)

    @Before fun setUp() = WorkManagerTestInitHelper.initializeTestWorkManager(
        app, Configuration.Builder().setExecutor(SynchronousExecutor()).build(),
    )

    private fun waiting(name: String) =
        work.getWorkInfosForUniqueWork(name).get().filter { it.state == WorkInfo.State.ENQUEUED }
    private fun active() = listOf(Scheduler.AUTO, Scheduler.PERIODIC, Scheduler.WATCH, Scheduler.TIMER)
        .filter { waiting(it).isNotEmpty() }.toSet()

    private fun use(settings: AppSettings) {
        app.settings.update { settings }
        Scheduler.apply(app, settings)
    }

    @Test fun `next start is planned correctly`() {
        fun at(text: String) = ZonedDateTime.parse(text + "[Europe/Berlin]")
        val now = at("2026-12-26T10:15:00+01:00")
        fun daily(minute: Int, now: ZonedDateTime) = nextStart(Schedule.DAILY, 6, minute, null, now)
        assertEquals(at("2026-12-26T22:30:00+01:00"), daily(22 * 60 + 30, now))
        assertEquals(at("2026-12-27T02:00:00+01:00"), daily(120, now))
        assertEquals("exactly on time means tomorrow", at("2026-12-27T10:15:00+01:00"), daily(615, now))
        // Clocks go forward at 02:00 on this night.
        assertEquals(at("2027-03-28T04:00:00+02:00"), daily(240, at("2027-03-27T12:00:00+01:00")))
        assertEquals(now, nextStart(Schedule.INTERVAL, 6, 0, null, now))
        assertEquals(now, nextStart(Schedule.INTERVAL, 6, 0, now.minusHours(9), now))
        assertEquals(now.plusHours(4), nextStart(Schedule.INTERVAL, 6, 0, now.minusHours(2), now))
        assertEquals(null, nextStart(Schedule.ON_NEW_MEDIA, 6, 0, null, now))
    }

    @Test fun `each schedule starts only its own work`() {
        use(on)
        assertEquals(setOf(Scheduler.AUTO, Scheduler.PERIODIC, Scheduler.WATCH), active())
        use(on.copy(schedule = Schedule.DAILY))
        assertEquals(setOf(Scheduler.TIMER), active())
        use(on.copy(autoUpload = false, schedule = Schedule.DAILY))
        assertEquals(emptySet<String>(), active())
        use(on.copy(foldersChosen = false))
        assertEquals("nothing runs before the folders are confirmed", emptySet<String>(), active())
        use(on.copy(lastError = ErrorKind.AUTH))
        assertEquals(emptySet<String>(), active())
    }

    @Test fun `when the time comes the upload waits for wifi and the next time is planned`() {
        use(on.copy(schedule = Schedule.DAILY))
        val timer = waiting(Scheduler.TIMER).single()
        WorkManagerTestInitHelper.getTestDriver(app)!!.setInitialDelayMet(timer.id)
        repeat(50) { if (!app.settings.current.due || waiting(Scheduler.TIMER).none { it.id != timer.id }) Thread.sleep(50) }
        assertTrue(app.settings.current.due)
        assertEquals(NetworkType.UNMETERED, waiting(Scheduler.AUTO).single().constraints.requiredNetworkType)
        assertTrue(waiting(Scheduler.TIMER).single().id != timer.id)

        // Changing a condition keeps the waiting upload and gives it the new condition.
        use(app.settings.current.copy(wifiOnly = false, chargingOnly = true))
        val upload = waiting(Scheduler.AUTO).single()
        assertEquals(NetworkType.CONNECTED, upload.constraints.requiredNetworkType)
        assertTrue(upload.constraints.requiresCharging())
    }

    @Test fun `stop keeps the schedule`() {
        use(on.copy(schedule = Schedule.INTERVAL, due = true, lastStartMillis = System.currentTimeMillis()))
        assertTrue(waiting(Scheduler.AUTO).isNotEmpty())
        Scheduler.stop(app, app.settings.current)
        assertFalse(waiting(Scheduler.AUTO).isNotEmpty())
        assertTrue(waiting(Scheduler.TIMER).isNotEmpty())
    }
}
