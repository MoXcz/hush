// SPDX-License-Identifier: GPL-3.0-or-later
package app.hush.data.prefs

import kotlinx.coroutines.test.runTest
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.time.Instant

class DataStoreReminderStoreTest {
    private val file = Files.createTempDirectory("reminders").resolve("settings.preferences_pb")
    private val store = DataStoreReminderStore(createSettingsDataStore { file.toString() })

    @Test
    fun `the last check is kept`() =
        runTest {
            assertNull(store.lastChecked())
            store.setLastChecked(Instant.parse("2026-12-07T19:00:00Z"))
            assertEquals(Instant.parse("2026-12-07T19:00:00Z"), store.lastChecked())
        }
}
