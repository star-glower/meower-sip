package io.github.starglower.meowersip.phone

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.Person
import io.github.starglower.meowersip.R
import io.github.starglower.meowersip.core.CallPurpose
import io.github.starglower.meowersip.core.CallRecord
import io.github.starglower.meowersip.ui.MainActivity

object Notifications {
    const val STATUS = 1
    const val CALL = 2
    private const val MISSED = 3

    private const val STATUS_CHANNEL = "status"
    private const val INCOMING_CHANNEL = "incoming"
    private const val ONGOING_CHANNEL = "ongoing"

    fun createChannels(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannels(
            listOf(
                NotificationChannel(STATUS_CHANNEL, context.getString(R.string.channel_status), NotificationManager.IMPORTANCE_MIN)
                    .apply { setShowBadge(false) },
                // Silent, because the app rings itself: a notification sound plays only once.
                NotificationChannel(INCOMING_CHANNEL, context.getString(R.string.channel_incoming), NotificationManager.IMPORTANCE_HIGH)
                    .apply {
                        setSound(null, null)
                        enableVibration(false)
                        lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                    },
                NotificationChannel(ONGOING_CHANNEL, context.getString(R.string.channel_ongoing), NotificationManager.IMPORTANCE_LOW),
            ),
        )
    }

    fun status(context: Context, status: Status, extension: String): Notification {
        val text = when (status) {
            Status.Ready -> context.getString(R.string.status_ready, extension)
            Status.Connecting -> context.getString(R.string.status_connecting)
            Status.Off -> context.getString(R.string.status_off)
            is Status.Failed -> context.getString(R.string.status_failed)
        }
        return NotificationCompat.Builder(context, STATUS_CHANNEL)
            .setSmallIcon(R.drawable.ic_paw)
            .setContentTitle(text)
            .setContentIntent(open(context))
            .setOngoing(true)
            .setSilent(true)
            .setShowWhen(false)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_DEFERRED)
            .build()
    }

    /** "isVisible": the app is on screen and shows the call itself, so nothing should pop up over it. */
    fun call(context: Context, call: ActiveCall, isVisible: Boolean): Notification {
        val caller = Person.Builder().setName(call.title).setImportant(true).build()
        val isIncoming = call.phase == ActiveCall.Phase.Incoming
        val decline = PendingIntent.getBroadcast(
            context, 1, Intent(context, CallActionReceiver::class.java).setAction(CallActionReceiver.END), FLAGS,
        )
        val channel = if (isIncoming && !isVisible) INCOMING_CHANNEL else ONGOING_CHANNEL
        return NotificationCompat.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_paw)
            .setContentIntent(open(context))
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setOngoing(true)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setStyle(
                if (isIncoming) NotificationCompat.CallStyle.forIncomingCall(caller, decline, open(context, MainActivity.ANSWER))
                else NotificationCompat.CallStyle.forOngoingCall(caller, decline),
            )
            .apply {
                if (isIncoming) {
                    setContentText(
                        context.getString(
                            when (call.purpose) {
                                CallPurpose.ORDINARY -> R.string.call_incoming
                                CallPurpose.SCREENING -> R.string.screen_incoming
                                CallPurpose.LIVE_VOICEMAIL -> R.string.live_incoming
                            },
                        ),
                    )
                    setFullScreenIntent(open(context), !isVisible)
                }
                val since = call.connectedSince
                if (since != null) setWhen(since).setUsesChronometer(true).setShowWhen(true) else setShowWhen(false)
            }
            .build()
    }

    @SuppressLint("MissingPermission")
    fun showMissed(context: Context, call: ActiveCall) {
        if (call.direction != CallRecord.Direction.INCOMING || !NotificationManagerCompat.from(context).areNotificationsEnabled()) return
        val notification = NotificationCompat.Builder(context, ONGOING_CHANNEL)
            .setSmallIcon(R.drawable.ic_paw)
            .setContentTitle(call.title)
            .setContentText(context.getString(R.string.calls_missed))
            .setCategory(NotificationCompat.CATEGORY_MISSED_CALL)
            .setContentIntent(open(context))
            .setAutoCancel(true)
            .build()
        NotificationManagerCompat.from(context).notify(MISSED, notification)
    }

    fun clearMissed(context: Context) = NotificationManagerCompat.from(context).cancel(MISSED)

    private fun open(context: Context, action: String = Intent.ACTION_MAIN): PendingIntent = PendingIntent.getActivity(
        context, 0,
        Intent(context, MainActivity::class.java).setAction(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), FLAGS,
    )

    private const val FLAGS = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
}
