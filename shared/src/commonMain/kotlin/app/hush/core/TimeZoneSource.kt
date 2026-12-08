// SPDX-License-Identifier: GPL-3.0-or-later
package app.hush.core

import kotlinx.datetime.TimeZone

/** The device's time zone, read on every call, for long-lived classes that must follow a change. */
fun interface TimeZoneSource {
    fun current(): TimeZone
}
