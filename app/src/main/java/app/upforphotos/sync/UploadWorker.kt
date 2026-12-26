package app.upforphotos.sync

import android.content.Context
import android.content.pm.ServiceInfo
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import app.upforphotos.app
import app.upforphotos.media.MediaAccess
import app.upforphotos.media.PhoneMedia
import app.upforphotos.net.ErrorKind
import app.upforphotos.net.RemoteException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withTimeoutOrNull

/** Current upload for the screen; null = idle. */
val uploadProgress = MutableStateFlow<Progress?>(null)
private val running = Mutex()

class UploadWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun getForegroundInfo() = foreground(null)

    override suspend fun doWork(): Result {
        val app = applicationContext.app
        val manual = inputData.getBoolean(MANUAL, false)
        if (!app.settings.current.ready || app.settings.current.paused && !manual) return Result.success()
        // Never upload with missing rights: Android would hide photos or strip their GPS position.
        if (PhoneMedia.access(app) != MediaAccess.FULL) return Result.success()
        // The run in progress also picks up new photos, so a second one is not needed.
        // One that was just cancelled, for example by a new selection, ends within moments.
        if (withTimeoutOrNull(10_000) { running.lock() } == null) return Result.success()
        try {
            val settings = app.settings.current
            // Android refuses this when started from the background; the upload then runs in shorter steps.
            runCatching { setForeground(foreground(null)) }
            val client = app.settings.client() ?: return finish(RemoteException(ErrorKind.AUTH), manual)
            var lastUpdate = 0L
            val engine = SyncEngine(app.media, app.db, client, settings.options()) { progress ->
                val now = System.currentTimeMillis()
                if (now - lastUpdate > 500 || progress.sentBytes == 0L || progress.sentBytes == progress.sizeBytes) {
                    lastUpdate = now
                    uploadProgress.value = progress
                    Notifications.updateProgress(app, progress)
                }
            }
            return try {
                finish(engine.run().stoppedBy, manual)
            } catch (e: CancellationException) {
                app.settings.update { it.copy(lastRunMillis = System.currentTimeMillis(), lastStopped = true) }
                throw e
            }
        } finally {
            uploadProgress.value = null
            Notifications.clearProgress(app)
            running.unlock()
        }
    }

    private fun finish(error: RemoteException?, manual: Boolean): Result {
        val app = applicationContext.app
        val wasPaused = app.settings.current.paused
        app.settings.update {
            val now = System.currentTimeMillis()
            it.copy(
                lastRunMillis = now,
                lastStopped = false,
                lastSyncMillis = if (error == null) now else it.lastSyncMillis,
                due = it.due && error != null,
                lastError = error?.kind,
                lastErrorDetail = error?.detail.orEmpty(),
            )
        }
        // A manual run solved the problem: automatic uploads may start again.
        if (wasPaused && !app.settings.current.paused) Scheduler.apply(app, app.settings.current)
        return when {
            error == null -> Result.success()
            error.kind.needsUser -> {
                Notifications.showProblem(app, error.kind)
                Result.success()
            }
            // Temporary: automatic runs try again with growing pauses, the hourly run is the fallback.
            manual || runAttemptCount >= 6 -> Result.success()
            else -> Result.retry()
        }
    }

    private fun foreground(progress: Progress?) = ForegroundInfo(
        Notifications.PROGRESS_ID,
        Notifications.progress(applicationContext, progress),
        ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
    )

    companion object {
        const val MANUAL = "manual"
    }
}
