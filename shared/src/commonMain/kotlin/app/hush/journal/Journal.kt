// SPDX-License-Identifier: GPL-3.0-or-later
package app.hush.journal

import app.hush.core.TimeZoneSource
import app.hush.history.Session
import app.hush.history.SessionRepository
import app.hush.tags.TagRepository
import app.hush.today.AgendaItem
import app.hush.today.AgendaRepository
import app.hush.today.DayRollover
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.minus
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Duration.Companion.seconds

/** Where the day files go. */
sealed interface JournalFolder {
    /** No folder picked yet. */
    data object NotSet : JournalFolder

    /** [id] tells two picks apart, so a newly picked folder always counts as a change. */
    data class Ready(
        val name: String,
        val id: String = name,
    ) : JournalFolder

    /** The folder was deleted or its access revoked: the user has to pick it again. */
    data object Lost : JournalFolder
}

/** The day files' folder on this device (the phone's folder picker). Never reads a file back. */
interface JournalStorage {
    val folder: StateFlow<JournalFolder>

    /** Opens the system's folder picker; the pick is kept across restarts. */
    fun pickFolder()

    /** Creates or replaces `<folder>/<day>.md`. False when it couldn't. */
    suspend fun write(
        day: LocalDate,
        markdown: String,
    ): Boolean
}

/** No day files (desktop: the phone is the only writer). */
class NoJournal : JournalStorage {
    override val folder: StateFlow<JournalFolder> = MutableStateFlow(JournalFolder.NotSet)

    override fun pickFolder() = Unit

    override suspend fun write(
        day: LocalDate,
        markdown: String,
    ): Boolean = false
}

/**
 * Keeps today's and yesterday's files in step with the data, a few seconds after a change (a work
 * phase that started before midnight belongs to yesterday). A day's file still lists the one-off
 * to-dos that moved on from it, as they were: open. A day that becomes empty keeps its last file:
 * Hush never deletes from the vault (a reset or reinstall would otherwise remove real notes).
 */
@OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
class JournalController(
    private val agenda: AgendaRepository,
    private val sessions: SessionRepository,
    private val tags: TagRepository,
    private val days: DayRollover,
    private val storage: JournalStorage,
    private val zones: TimeZoneSource,
    private val scope: CoroutineScope,
) {
    private val mutex = Mutex()

    fun start(): Job =
        scope.launch {
            // Per folder, so a newly picked folder gets the files even if nothing changed.
            storage.folder
                .flatMapLatest { folder ->
                    if (folder !is JournalFolder.Ready) return@flatMapLatest flowOf()
                    days.day
                        .flatMapLatest { today -> contents(listOf(today.minus(1, DateTimeUnit.DAY), today)) }
                        .debounce(DEBOUNCE)
                        .distinctUntilChanged()
                }.collect { files -> files.forEach { (day, markdown) -> if (markdown != null) writeQuietly(day, markdown) } }
        }

    // Yesterday, then today.
    private fun contents(days: List<LocalDate>): Flow<List<Pair<LocalDate, String?>>> =
        combine(sessions.history, tags.allTags, items(days[0]), items(days[1])) { history, _, first, second ->
            listOf(days[0] to render(days[0], first, history), days[1] to render(days[1], second, history))
        }

    private fun items(day: LocalDate): Flow<List<AgendaItem>> =
        combine(agenda.day(day), agenda.carriedPast(day)) { own, carried ->
            own + carried.map { it.copy(day = day, doneAt = null) }
        }

    private suspend fun render(
        day: LocalDate,
        items: List<AgendaItem>,
        history: List<Session>,
    ): String? {
        val zone = zones.current()
        val texts =
            history
                .filter { it.startedAt.toLocalDateTime(zone).date == day }
                .mapNotNull { it.agendaItemUid }
                .distinct()
                .mapNotNull { uid -> (items.firstOrNull { it.uid == uid } ?: agenda.item(uid))?.let { uid to it.text } }
                .toMap()
        val tagNames = tags.allTags.first().associate { it.id.value to it.name }
        return DayFile.render(DayContent(day, items, history, texts, tagNames, zone))
    }

    // A failed write leaves the folder state to say why; the next change writes again.
    private suspend fun writeQuietly(
        day: LocalDate,
        markdown: String,
    ) {
        if (storage.folder.value !is JournalFolder.Ready) return
        mutex.withLock {
            try {
                storage.write(day, markdown)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
            }
        }
    }

    private companion object {
        val DEBOUNCE = 3.seconds
    }
}
