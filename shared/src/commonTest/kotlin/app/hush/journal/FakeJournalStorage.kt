// SPDX-License-Identifier: GPL-3.0-or-later
package app.hush.journal

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.datetime.LocalDate

class FakeJournalStorage(
    initial: JournalFolder = JournalFolder.Ready("Journal"),
) : JournalStorage {
    override val folder = MutableStateFlow(initial)
    val files = mutableMapOf<LocalDate, String>()
    val writes = mutableListOf<LocalDate>()
    var picks = 0

    override fun pickFolder() {
        picks++
    }

    override suspend fun write(
        day: LocalDate,
        markdown: String,
    ): Boolean {
        if (folder.value !is JournalFolder.Ready) return false
        writes += day
        files[day] = markdown
        return true
    }
}
