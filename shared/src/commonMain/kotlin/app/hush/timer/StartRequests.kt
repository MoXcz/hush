// SPDX-License-Identifier: GPL-3.0-or-later
package app.hush.timer

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.getAndUpdate

/** A Start asked for outside the timer screen (Today's ▶, a reminder), run by the timer screen so its notices show there. */
class StartRequests {
    private val mutablePending = MutableStateFlow(false)

    val pending: StateFlow<Boolean> = mutablePending.asStateFlow()

    fun request() {
        mutablePending.value = true
    }

    /** True once per request. */
    fun take(): Boolean = mutablePending.getAndUpdate { false }
}
