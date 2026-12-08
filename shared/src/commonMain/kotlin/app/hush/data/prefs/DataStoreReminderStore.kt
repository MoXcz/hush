// SPDX-License-Identifier: GPL-3.0-or-later
package app.hush.data.prefs

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import app.hush.today.ReminderStore
import kotlinx.coroutines.flow.first
import kotlin.time.Instant

/** Keeps the last reminder check in the settings DataStore file. */
class DataStoreReminderStore(
    private val dataStore: DataStore<Preferences>,
) : ReminderStore {
    override suspend fun lastChecked(): Instant? = dataStore.data.first()[key]?.let(Instant::fromEpochMilliseconds)

    override suspend fun setLastChecked(at: Instant) {
        dataStore.edit { it[key] = at.toEpochMilliseconds() }
    }

    private companion object {
        val key = longPreferencesKey("reminders_checked_at_ms")
    }
}
