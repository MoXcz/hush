// SPDX-License-Identifier: GPL-3.0-or-later
package app.hush.today

import kotlinx.datetime.LocalDate
import kotlin.time.Instant

/** What a rollover writes: new template copies, one-off to-dos moved to today, and whether today is now filled. */
data class RolloverPlan(
    val copies: List<AgendaItem>,
    val moved: List<AgendaItem>,
    val markCopied: Boolean,
) {
    val isEmpty: Boolean get() = copies.isEmpty() && moved.isEmpty() && !markCopied
}

/**
 * The start of a day, pure. Templates matching [today]'s weekday are copied once (a day already
 * filled is never touched again, so a deleted copy stays deleted and template edits don't reach it).
 * Unfinished one-off to-dos from earlier days move to today; unfinished template copies stay on
 * their day. Running it twice changes nothing.
 */
object Rollover {
    fun plan(
        today: LocalDate,
        alreadyCopied: Boolean,
        templates: List<DayTemplate>,
        openBefore: List<AgendaItem>,
        nextPosition: Int,
        now: Instant,
    ): RolloverPlan {
        val copies =
            if (alreadyCopied) {
                emptyList()
            } else {
                templates
                    .filter { today.dayOfWeek in it.weekdays }
                    .sortedBy { it.position }
                    .flatMap { template -> template.items.sortedBy { it.position } }
                    .mapIndexed { index, item -> item.copyFor(today, now, nextPosition + index) }
            }
        val moved =
            openBefore
                .filter { it.kind == AgendaKind.Todo && !it.done && !it.fromTemplate && it.day < today }
                .sortedWith(compareBy({ it.day }, { it.position }))
                .mapIndexed { index, item -> item.copy(day = today, position = nextPosition + copies.size + index) }
        return RolloverPlan(copies, moved, markCopied = !alreadyCopied)
    }

    /**
     * A copy's uid comes from the template item and the day, so the phone and the desktop make the
     * same row and a sync merges them instead of listing the to-do twice.
     */
    fun copyUid(
        templateItemUid: String,
        day: LocalDate,
    ): String = "$templateItemUid@$day"

    private fun TemplateItem.copyFor(
        day: LocalDate,
        now: Instant,
        position: Int,
    ) = AgendaItem(
        uid = copyUid(uid, day),
        day = day,
        kind = AgendaKind.Todo,
        text = text,
        createdAt = now,
        targetMinutes = targetMinutes,
        remindAt = remindAt,
        activityUid = activityUid,
        templateItemUid = uid,
        position = position,
    )
}
