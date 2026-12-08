// SPDX-License-Identifier: GPL-3.0-or-later
package app.hush.android.notification

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import app.hush.android.MainActivity
import app.hush.android.R
import app.hush.today.AgendaItem
import app.hush.today.ReminderNotifier
import app.hush.ui.navigation.OPEN_TODO_EXTRA

/** One quiet notification per to-do at its suggested time, with a Start action. Never repeats. */
class NotificationReminderNotifier(
    private val context: Context,
) : ReminderNotifier {
    override fun show(
        item: AgendaItem,
        minutesToday: Int,
    ) {
        val target = item.targetMinutes
        val text =
            if (target != null) {
                context.getString(R.string.reminder_text_target, minutesToday, target)
            } else {
                context.getString(R.string.reminder_text)
            }
        val notification =
            NotificationCompat
                .Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(item.text)
                .setContentText(text)
                .setContentIntent(open(item.uid, start = false))
                .addAction(0, context.getString(R.string.reminder_start), open(item.uid, start = true))
                .setAutoCancel(true)
                .setCategory(NotificationCompat.CATEGORY_REMINDER)
                .build()
        TimerNotifications.notify(context, TAG, item.uid.hashCode(), notification)
    }

    override fun cancel(uid: String) {
        NotificationManagerCompat.from(context).cancel(TAG, uid.hashCode())
    }

    // Each to-do gets its own request code, so Start always opens the right one.
    private fun open(
        uid: String,
        start: Boolean,
    ): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
        if (start) intent.putExtra(OPEN_TODO_EXTRA, uid)
        return PendingIntent.getActivity(
            context,
            if (start) uid.hashCode() else 0,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    companion object {
        const val CHANNEL = "reminders"
        private const val TAG = "reminder"

        fun channel(context: Context): NotificationChannelCompat =
            NotificationChannelCompat
                .Builder(CHANNEL, NotificationManagerCompat.IMPORTANCE_DEFAULT)
                .setName(context.getString(R.string.channel_reminders))
                .setDescription(context.getString(R.string.channel_reminders_description))
                .build()
    }
}
