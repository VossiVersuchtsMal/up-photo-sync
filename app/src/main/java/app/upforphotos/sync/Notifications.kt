package app.upforphotos.sync

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import app.upforphotos.AppActivity
import app.upforphotos.R
import app.upforphotos.app
import app.upforphotos.net.ErrorKind
import app.upforphotos.ui.message

object Notifications {
    const val PROGRESS_ID = 1
    private const val PROBLEM_ID = 2
    private const val PROGRESS = "progress"
    private const val PROBLEM = "problem"

    private fun manager(context: Context) = context.getSystemService(NotificationManager::class.java)

    fun createChannels(context: Context) {
        manager(context).createNotificationChannels(
            listOf(
                NotificationChannel(PROGRESS, context.getString(R.string.channel_progress), NotificationManager.IMPORTANCE_LOW),
                NotificationChannel(PROBLEM, context.getString(R.string.channel_problem), NotificationManager.IMPORTANCE_DEFAULT),
            ),
        )
    }

    private fun builder(context: Context, channel: String) = NotificationCompat.Builder(context, channel)
        .setSmallIcon(R.drawable.ic_cloud_up)
        .setContentIntent(
            PendingIntent.getActivity(context, 0, Intent(context, AppActivity::class.java), PendingIntent.FLAG_IMMUTABLE),
        )

    fun progress(context: Context, progress: Progress?): Notification {
        val stop = PendingIntent.getBroadcast(
            context, 0, Intent(context, StopReceiver::class.java), PendingIntent.FLAG_IMMUTABLE,
        )
        return builder(context, PROGRESS)
            .setOngoing(true)
            .setContentTitle(
                if (progress == null) context.getString(R.string.uploading)
                else context.getString(R.string.uploading_count, progress.position, progress.total),
            )
            .setContentText(progress?.name)
            .setProgress(progress?.total ?: 0, progress?.position ?: 0, progress == null)
            .addAction(0, context.getString(R.string.stop), stop)
            .build()
    }

    // Without the permission Android drops the notification; the upload is not affected.
    @SuppressLint("MissingPermission")
    fun updateProgress(context: Context, progress: Progress) =
        manager(context).notify(PROGRESS_ID, progress(context, progress))

    fun clearProgress(context: Context) = manager(context).cancel(PROGRESS_ID)

    fun showProblem(context: Context, error: ErrorKind) {
        val text = context.getString(error.message)
        manager(context).notify(
            PROBLEM_ID,
            builder(context, PROBLEM).setAutoCancel(true)
                .setContentTitle(context.getString(R.string.paused_title))
                .setContentText(text).setStyle(NotificationCompat.BigTextStyle().bigText(text)).build(),
        )
    }

    fun clearProblem(context: Context) = manager(context).cancel(PROBLEM_ID)
}

class StopReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        context.app.settings.update { it.copy(due = false) }
        Scheduler.stop(context, context.app.settings.current)
    }
}
