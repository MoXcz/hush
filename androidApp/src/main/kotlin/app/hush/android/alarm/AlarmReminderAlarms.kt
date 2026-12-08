// SPDX-License-Identifier: GPL-3.0-or-later
package app.hush.android.alarm

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.content.getSystemService
import app.hush.today.ReminderAlarms
import kotlin.time.Instant

/** Inexact alarms (the time is a suggestion), one PendingIntent each, so scheduling again replaces. */
class AlarmReminderAlarms(
    private val context: Context,
) : ReminderAlarms {
    private val alarms = context.getSystemService<AlarmManager>()

    override fun scheduleNext(at: Instant?) = set(at, REMINDER_REQUEST, ReminderReceiver.ACTION_REMINDER)

    override fun scheduleDayStart(at: Instant?) {
        set(at, DAY_START_REQUEST, ReminderReceiver.ACTION_DAY_START)
        setBootReceiverEnabled(at != null)
    }

    private fun set(
        at: Instant?,
        request: Int,
        action: String,
    ) {
        val intent =
            PendingIntent.getBroadcast(
                context,
                request,
                Intent(context, ReminderReceiver::class.java).setAction(action),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        if (at == null) {
            alarms?.cancel(intent)
        } else {
            alarms?.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at.toEpochMilliseconds(), intent)
        }
    }

    // Enabled only while reminders are on, so a reboot puts the day start back.
    private fun setBootReceiverEnabled(enabled: Boolean) {
        context.packageManager.setComponentEnabledSetting(
            ComponentName(context, ReminderBootReceiver::class.java),
            if (enabled) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
            PackageManager.DONT_KILL_APP,
        )
    }

    private companion object {
        const val REMINDER_REQUEST = 3
        const val DAY_START_REQUEST = 4
    }
}
