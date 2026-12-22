package app.strictlock

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import app.strictlock.core.EndReason
import app.strictlock.core.LockView

object LockNotification {
    const val CHANNEL_RUNNING = "running"
    private const val CHANNEL_ENDED = "ended"
    const val ID_RUNNING = 1
    private const val ID_ENDED = 2

    fun createChannels(context: Context) {
        context.getSystemService(NotificationManager::class.java).createNotificationChannels(
            listOf(
                NotificationChannel(CHANNEL_RUNNING, "Lock running", NotificationManager.IMPORTANCE_LOW),
                NotificationChannel(CHANNEL_ENDED, "Lock finished", NotificationManager.IMPORTANCE_DEFAULT),
            ),
        )
    }

    /** The countdown in the notification is drawn by Android and moves every second. */
    fun running(context: Context, view: LockView?): Notification {
        val builder = Notification.Builder(context, CHANNEL_RUNNING)
            .setSmallIcon(R.drawable.ic_lock)
            .setContentTitle("StrictLock is on")
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(Notification.CATEGORY_SERVICE)
            .setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
            .setContentIntent(open(context, FocusActivity::class.java))
        if (view != null) {
            builder.setContentText("${Texts.until(context, view.endWallMs)}, ${Texts.minutes(view.remainingMs + 59_999)} left")
                .setShowWhen(true)
                .setWhen(System.currentTimeMillis() + view.remainingMs)
                .setUsesChronometer(true)
                .setChronometerCountDown(true)
        }
        return builder.build()
    }

    fun showRunning(context: Context, view: LockView) {
        context.getSystemService(NotificationManager::class.java).notify(ID_RUNNING, running(context, view))
    }

    fun showEnded(context: Context, reason: EndReason) {
        val notification = Notification.Builder(context, CHANNEL_ENDED)
            .setSmallIcon(R.drawable.ic_lock)
            .setContentTitle("Lock finished")
            .setContentText(Texts.ended(reason))
            .setAutoCancel(true)
            .setContentIntent(open(context, MainActivity::class.java))
            .build()
        context.getSystemService(NotificationManager::class.java).notify(ID_ENDED, notification)
    }

    private fun open(context: Context, target: Class<*>): PendingIntent = PendingIntent.getActivity(
        context,
        0,
        Intent(context, target).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        PendingIntent.FLAG_IMMUTABLE,
    )
}
