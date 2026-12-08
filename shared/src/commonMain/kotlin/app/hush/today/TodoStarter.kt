// SPDX-License-Identifier: GPL-3.0-or-later
package app.hush.today

import app.hush.timer.StartRequests
import app.hush.timer.TimerController

/** Starts the timer on a to-do from outside the timer screen (Today's ▶, a reminder's Start). */
class TodoStarter(
    private val controller: TimerController,
    private val starts: StartRequests,
) {
    /** Picks [uid] and asks the timer screen to start. False (nothing changes) during a work phase or for a stale to-do. */
    suspend fun start(uid: String): Boolean {
        if (!controller.selectAgendaItem(uid)) return false
        starts.request()
        return true
    }
}
