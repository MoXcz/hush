// SPDX-License-Identifier: GPL-3.0-or-later
package app.hush.today

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import kotlin.time.Clock
import kotlin.time.Instant

object FixedClock : Clock {
    override fun now(): Instant = Instant.parse("2026-11-05T09:00:00Z")
}

/** In memory; deleted items are kept as tombstones, like the Room one. */
class FakeAgendaRepository(
    private val clock: Clock = FixedClock,
    private val templates: FakeTemplateRepository = FakeTemplateRepository(),
) : AgendaRepository {
    val items = MutableStateFlow<List<AgendaItem>>(emptyList())
    val deleted = MutableStateFlow<Set<String>>(emptySet())
    val copiedDays = mutableSetOf<LocalDate>()
    val rollovers = mutableListOf<LocalDate>()
    private var nextUid = 1

    override fun day(day: LocalDate): Flow<List<AgendaItem>> =
        combine(items, deleted) { all, gone ->
            all.filter { it.day == day && it.uid !in gone }.sortedWith(compareBy({ it.position }, { it.createdAt }))
        }

    override fun carriedPast(day: LocalDate): Flow<List<AgendaItem>> =
        combine(items, deleted) { all, gone ->
            all.filter { it.uid !in gone && it.kind == AgendaKind.Todo && !it.fromTemplate && it.createdDay <= day && it.day > day }
        }

    override suspend fun item(uid: String): AgendaItem? = items.value.firstOrNull { it.uid == uid && it.uid !in deleted.value }

    override suspend fun add(
        day: LocalDate,
        draft: AgendaDraft,
    ): String {
        val uid = "item-${nextUid++}"
        val position = items.value.filter { it.day == day }.maxOfOrNull { it.position + 1 } ?: 0
        items.update { it + AgendaItem(uid, day, draft.kind, "", clock.now(), position = position).applying(draft) }
        return uid
    }

    override suspend fun edit(
        uid: String,
        draft: AgendaDraft,
    ) = change(uid) { it.applying(draft) }

    override suspend fun setDone(
        uid: String,
        done: Boolean,
    ) = change(uid) { if (it.kind == AgendaKind.Todo) it.copy(doneAt = if (done) clock.now() else null) else it }

    override suspend fun delete(uid: String) = deleted.update { it + uid }

    override suspend fun restore(uid: String) = deleted.update { it - uid }

    override suspend fun rollover(today: LocalDate): RolloverPlan {
        rollovers += today
        val known = items.value.map { it.uid }.toSet()
        val plan =
            Rollover.plan(
                today = today,
                alreadyCopied = today in copiedDays,
                templates = templates.templates.value,
                openBefore = items.value.filter { it.uid !in deleted.value },
                nextPosition = items.value.filter { it.day == today }.maxOfOrNull { it.position + 1 } ?: 0,
                now = clock.now(),
            )
        val moved = plan.moved.associateBy { it.uid }
        items.update { all -> all.map { moved[it.uid] ?: it } + plan.copies.filter { it.uid !in known } }
        if (plan.markCopied) copiedDays += today
        return plan
    }

    private fun change(
        uid: String,
        block: (AgendaItem) -> AgendaItem,
    ) = items.update { all -> all.map { if (it.uid == uid && it.uid !in deleted.value) block(it) else it } }
}

class FakeTemplateRepository(
    initial: List<DayTemplate> = emptyList(),
) : TemplateRepository {
    override val templates = MutableStateFlow(initial)
    private var nextUid = 1

    override suspend fun addTemplate(
        name: String,
        weekdays: Set<DayOfWeek>,
    ): String {
        val uid = "template-${nextUid++}"
        templates.update { it + DayTemplate(uid, name.trim(), weekdays, it.size) }
        return uid
    }

    override suspend fun updateTemplate(
        uid: String,
        name: String,
        weekdays: Set<DayOfWeek>,
    ) = templates.update { all -> all.map { if (it.uid == uid) it.copy(name = name.trim(), weekdays = weekdays) else it } }

    override suspend fun deleteTemplate(uid: String) = templates.update { all -> all.filter { it.uid != uid } }

    override suspend fun moveTemplate(
        uid: String,
        up: Boolean,
    ) = templates.update { all ->
        (all.moved(all.indexOfFirst { it.uid == uid }, up) ?: all).mapIndexed { i, t -> t.copy(position = i) }
    }

    override suspend fun addItem(
        templateUid: String,
        draft: TemplateItemDraft,
    ): String {
        val uid = "template-item-${nextUid++}"
        editItems(templateUid) { it + TemplateItem(uid, templateUid, "", position = it.size).applying(draft) }
        return uid
    }

    override suspend fun updateItem(
        uid: String,
        draft: TemplateItemDraft,
    ) = templates.update { all -> all.map { t -> t.copy(items = t.items.map { if (it.uid == uid) it.applying(draft) else it }) } }

    override suspend fun deleteItem(uid: String) =
        templates.update { all -> all.map { t -> t.copy(items = t.items.filter { it.uid != uid }) } }

    override suspend fun moveItem(
        uid: String,
        up: Boolean,
    ) = templates.update { all ->
        all.map { t ->
            val index = t.items.indexOfFirst { it.uid == uid }
            if (index < 0) t else t.copy(items = (t.items.moved(index, up) ?: t.items).mapIndexed { i, it -> it.copy(position = i) })
        }
    }

    private fun editItems(
        templateUid: String,
        block: (List<TemplateItem>) -> List<TemplateItem>,
    ) = templates.update { all -> all.map { if (it.uid == templateUid) it.copy(items = block(it.items)) else it } }
}
