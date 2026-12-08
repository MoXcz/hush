// SPDX-License-Identifier: GPL-3.0-or-later
package app.hush.android.alarm

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import app.hush.core.ApplicationScope
import app.hush.today.ReminderController
import kotlinx.coroutines.launch
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject

/** A reminder or day-start wakeup. The decision is always ReminderController.check(). */
open class ReminderReceiver :
    BroadcastReceiver(),
    KoinComponent {
    private val controller: ReminderController by inject()
    private val scope: ApplicationScope by inject()

    override fun onReceive(
        context: Context,
        intent: Intent,
    ) {
        val pending = goAsync()
        scope.launch {
            try {
                controller.check()
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        const val ACTION_REMINDER = "app.hush.action.REMINDER"
        const val ACTION_DAY_START = "app.hush.action.DAY_START"
    }
}

/** Disabled in the manifest; AlarmReminderAlarms enables it only while reminders are on. */
class ReminderBootReceiver : ReminderReceiver() {
    override fun onReceive(
        context: Context,
        intent: Intent,
    ) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return
        super.onReceive(context, intent)
    }
}
