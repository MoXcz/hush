// SPDX-License-Identifier: GPL-3.0-or-later
package app.hush.sync

import kotlinx.serialization.Serializable

/**
 * Current payload version. A newer one is refused ([DecodeResult.TooNew]), never half-read. 2 adds
 * the Today list; a version 1 payload is still read (its missing lists are empty).
 */
const val SYNC_PAYLOAD_VERSION = 2

/** This version ignores the old tag `rules`. */
@Serializable
data class SyncPayload(
    val v: Int = SYNC_PAYLOAD_VERSION,
    val device: String,
    val tags: List<TagRecord>,
    val sessions: List<SessionRecord>,
    val activities: List<ActivityRecord> = emptyList(),
    val apps: List<SessionAppRecord> = emptyList(),
    val activityRules: List<ActivityRuleRecord> = emptyList(),
    val agendaItems: List<AgendaItemRecord> = emptyList(),
    val templates: List<TemplateRecord> = emptyList(),
    val templateItems: List<TemplateItemRecord> = emptyList(),
    /** Days already filled from the templates (ISO dates); a union. */
    val copiedDays: List<String> = emptyList(),
)

/** A tag as it travels: identified by [uid], last edit stamped with [updatedAt] (epoch ms) and [updatedBy]. */
@Serializable
data class TagRecord(
    val uid: String,
    val name: String,
    val color: String,
    val work: Int,
    val shortBreak: Int,
    val longBreak: Int,
    val longBreakAfter: Int,
    val deleted: Boolean,
    val updatedAt: Long,
    val updatedBy: String,
)

/** A finished session as it travels. Instants are epoch ms; [tag] is the tag's uid, not a local id. */
@Serializable
data class SessionRecord(
    val uid: String,
    val type: String,
    val profile: String?,
    val plannedMinutes: Int,
    val startedAt: Long,
    // Nullable so a record without an end is dropped alone instead of failing the whole payload.
    val endedAt: Long? = null,
    val outcome: String,
    val tag: String? = null,
    /** The activity's uid, not a local id. */
    val activity: String? = null,
    /** Time a work phase actually ran, in ms; absent from older peers, which count the planned length. */
    val focusedMillis: Long? = null,
    /** The to-do's uid. */
    val agendaItem: String? = null,
)

/** An activity as it travels; merged like a tag (last writer wins, deletes are tombstones). */
@Serializable
data class ActivityRecord(
    val uid: String,
    val name: String,
    val deleted: Boolean,
    val updatedAt: Long,
    val updatedBy: String,
)

/** An app's foreground time during the work phase [session] (its uid), in milliseconds. */
@Serializable
data class SessionAppRecord(
    val session: String,
    val packageName: String,
    val label: String,
    val millis: Long,
)

/** A rule as it travels: the app stored under [app] sorted into the activity with uid [activity]; merged like an activity. */
@Serializable
data class ActivityRuleRecord(
    val app: String,
    val label: String,
    val activity: String,
    val deleted: Boolean,
    val updatedAt: Long,
    val updatedBy: String,
)

/**
 * A to-do or note as it travels; merged like a tag. Days are ISO dates, [remindAt] minutes since
 * midnight, instants epoch ms, [activity] and [templateItem] uids.
 */
@Serializable
data class AgendaItemRecord(
    val uid: String,
    val day: String,
    val kind: String,
    val text: String,
    val targetMinutes: Int? = null,
    val remindAt: Int? = null,
    val activity: String? = null,
    val templateItem: String? = null,
    val createdDay: String,
    val createdAt: Long,
    val doneAt: Long? = null,
    val position: Int,
    val deleted: Boolean,
    val updatedAt: Long,
    val updatedBy: String,
)

/** A day template; [weekdays] is a bitmask, Monday = bit 0. Merged like a tag. */
@Serializable
data class TemplateRecord(
    val uid: String,
    val name: String,
    val weekdays: Int,
    val position: Int,
    val deleted: Boolean,
    val updatedAt: Long,
    val updatedBy: String,
)

/** An item of the template with uid [template]. Merged like a tag. */
@Serializable
data class TemplateItemRecord(
    val uid: String,
    val template: String,
    val text: String,
    val targetMinutes: Int? = null,
    val remindAt: Int? = null,
    val activity: String? = null,
    val position: Int,
    val deleted: Boolean,
    val updatedAt: Long,
    val updatedBy: String,
)
