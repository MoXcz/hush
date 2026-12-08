// SPDX-License-Identifier: GPL-3.0-or-later
package app.hush.today

import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import kotlinx.datetime.isoDayNumber
import kotlin.time.Instant

const val AGENDA_TEXT_MAX_LENGTH = 200
const val TEMPLATE_NAME_MAX_LENGTH = 40

/** Daily targets go up to 8 hours, in minutes. */
val TARGET_MINUTES_RANGE = 1..480

enum class AgendaKind { Todo, Note }

/** A to-do or a note on one day of the Today list. */
data class AgendaItem(
    val uid: String,
    val day: LocalDate,
    val kind: AgendaKind,
    val text: String,
    val createdAt: Instant,
    val targetMinutes: Int? = null,
    /** A suggested time, never a deadline. */
    val remindAt: LocalTime? = null,
    val activityUid: String? = null,
    /** Set on a copy of a day template's item. */
    val templateItemUid: String? = null,
    /** The day a one-off to-do was added; it differs from [day] once carried over. */
    val createdDay: LocalDate = day,
    val doneAt: Instant? = null,
    val position: Int = 0,
) {
    val done: Boolean get() = doneAt != null
    val fromTemplate: Boolean get() = templateItemUid != null
}

/** To-dos copied into each matching day. */
data class DayTemplate(
    val uid: String,
    val name: String,
    val weekdays: Set<DayOfWeek>,
    val position: Int = 0,
    val items: List<TemplateItem> = emptyList(),
)

data class TemplateItem(
    val uid: String,
    val templateUid: String,
    val text: String,
    val targetMinutes: Int? = null,
    val remindAt: LocalTime? = null,
    val activityUid: String? = null,
    val position: Int = 0,
)

/** Monday is bit 0, Sunday bit 6. */
fun Set<DayOfWeek>.toMask(): Int = fold(0) { mask, day -> mask or (1 shl (day.isoDayNumber - 1)) }

fun weekdaysOf(mask: Int): Set<DayOfWeek> = DayOfWeek.entries.filter { mask and (1 shl (it.isoDayNumber - 1)) != 0 }.toSet()

internal fun LocalTime.toMinuteOfDay(): Int = hour * 60 + minute

internal fun localTimeOf(minuteOfDay: Int): LocalTime = LocalTime(minuteOfDay / 60, minuteOfDay % 60)
