package app.upforphotos.sync

import android.content.Context
import android.provider.MediaStore
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import app.upforphotos.app
import app.upforphotos.data.AppSettings
import java.time.Duration
import java.time.ZonedDateTime
import java.util.concurrent.TimeUnit

object Scheduler {
    const val AUTO = "upload-auto"
    const val MANUAL = "upload-now"
    const val PERIODIC = "upload-periodic"
    const val WATCH = "watch-media"
    const val TIMER = "upload-timer"

    /** Brings the background work in line with the settings. */
    fun apply(context: Context, settings: AppSettings) {
        val work = WorkManager.getInstance(context)
        if (!settings.autoActive) {
            listOf(AUTO, PERIODIC, WATCH, TIMER).forEach(work::cancelUniqueWork)
        } else if (settings.schedule == Schedule.ON_NEW_MEDIA) {
            work.cancelUniqueWork(TIMER)
            hourly(context, settings, ExistingPeriodicWorkPolicy.UPDATE)
            watch(context, ExistingWorkPolicy.REPLACE)
            uploadSoon(context, settings, ExistingWorkPolicy.REPLACE)
        } else {
            listOf(PERIODIC, WATCH).forEach(work::cancelUniqueWork)
            // A planned upload that still waits gets the new conditions; otherwise only the clock starts one.
            if (settings.due) uploadSoon(context, settings, ExistingWorkPolicy.REPLACE) else work.cancelUniqueWork(AUTO)
            timer(context, settings, ExistingWorkPolicy.REPLACE)
        }
    }

    /** Repairs missing background work when the app is opened, without disturbing what is running. */
    fun ensure(context: Context, settings: AppSettings) {
        if (!settings.autoActive) return
        if (settings.schedule == Schedule.ON_NEW_MEDIA) {
            watch(context, ExistingWorkPolicy.KEEP)
            uploadSoon(context, settings)
        } else {
            timer(context, settings, ExistingWorkPolicy.KEEP)
            if (settings.due) uploadSoon(context, settings)
        }
    }

    /** Waits for the next planned time. The upload itself is separate, so it can wait for Wi-Fi or the charger. */
    fun timer(context: Context, settings: AppSettings, policy: ExistingWorkPolicy) {
        val now = ZonedDateTime.now()
        val start = settings.nextStart(now) ?: return
        val request = OneTimeWorkRequestBuilder<TimerWorker>()
            .setInitialDelay(Duration.between(now, start).toMillis(), TimeUnit.MILLISECONDS).build()
        WorkManager.getInstance(context).enqueueUniqueWork(TIMER, policy, request)
    }

    fun uploadSoon(context: Context, settings: AppSettings, policy: ExistingWorkPolicy = ExistingWorkPolicy.KEEP) {
        val request = OneTimeWorkRequestBuilder<UploadWorker>()
            .setConstraints(constraints(settings))
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 1, TimeUnit.MINUTES).build()
        WorkManager.getInstance(context).enqueueUniqueWork(AUTO, policy, request)
    }

    /** Started by the user: does not wait for the charger, but still respects "Wi-Fi only". */
    fun uploadNow(context: Context, settings: AppSettings, policy: ExistingWorkPolicy = ExistingWorkPolicy.KEEP) {
        val request = OneTimeWorkRequestBuilder<UploadWorker>()
            .setInputData(workDataOf(UploadWorker.MANUAL to true))
            .setConstraints(constraints(settings.copy(chargingOnly = false))).build()
        WorkManager.getInstance(context).enqueueUniqueWork(MANUAL, policy, request)
    }

    /** Safety net in case Android misses a change. */
    private fun hourly(context: Context, settings: AppSettings, policy: ExistingPeriodicWorkPolicy) {
        val request = PeriodicWorkRequestBuilder<UploadWorker>(1, TimeUnit.HOURS)
            .setConstraints(constraints(settings)).setInitialDelay(1, TimeUnit.HOURS).build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(PERIODIC, policy, request)
    }

    /** Ends the current upload. Automatic uploads continue with the next new photo or the next hourly run. */
    fun stop(context: Context, settings: AppSettings) {
        val work = WorkManager.getInstance(context)
        work.cancelUniqueWork(MANUAL)
        work.cancelUniqueWork(AUTO)
        if (settings.autoActive && settings.schedule == Schedule.ON_NEW_MEDIA) {
            hourly(context, settings, ExistingPeriodicWorkPolicy.CANCEL_AND_REENQUEUE)
        }
    }

    /** Android starts [MediaWatchWorker] shortly after photos or videos were added. */
    fun watch(context: Context, policy: ExistingWorkPolicy) {
        val constraints = Constraints.Builder()
            .addContentUriTrigger(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, true)
            .addContentUriTrigger(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, true)
            .setTriggerContentUpdateDelay(10, TimeUnit.SECONDS)
            .setTriggerContentMaxDelay(2, TimeUnit.MINUTES)
            .build()
        val request = OneTimeWorkRequestBuilder<MediaWatchWorker>().setConstraints(constraints).build()
        WorkManager.getInstance(context).enqueueUniqueWork(WATCH, policy, request)
    }

    private fun constraints(settings: AppSettings) = Constraints.Builder()
        .setRequiredNetworkType(if (settings.wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED)
        .setRequiresCharging(settings.chargingOnly)
        .build()
}

class TimerWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val store = applicationContext.app.settings
        if (!store.current.autoActive || store.current.schedule == Schedule.ON_NEW_MEDIA) return Result.success()
        store.update { it.copy(due = true, lastStartMillis = System.currentTimeMillis()) }
        Scheduler.uploadSoon(applicationContext, store.current)
        Scheduler.timer(applicationContext, store.current, ExistingWorkPolicy.APPEND_OR_REPLACE)
        return Result.success()
    }
}

class MediaWatchWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val settings = applicationContext.app.settings.current
        if (!settings.autoActive || settings.schedule != Schedule.ON_NEW_MEDIA) return Result.success()
        // A trigger fires once, so queue the next one first; it starts to watch when this one ends.
        Scheduler.watch(applicationContext, ExistingWorkPolicy.APPEND_OR_REPLACE)
        Scheduler.uploadSoon(applicationContext, settings)
        return Result.success()
    }
}
