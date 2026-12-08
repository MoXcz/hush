// SPDX-License-Identifier: GPL-3.0-or-later
package app.hush.today.ui

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.hush.activities.Activity
import app.hush.activities.ActivityRepository
import app.hush.today.AGENDA_TEXT_MAX_LENGTH
import app.hush.today.DayTemplate
import app.hush.today.TEMPLATE_NAME_MAX_LENGTH
import app.hush.today.TemplateItemDraft
import app.hush.today.TemplateRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalTime

/** A template's name and weekdays being edited. [uid] is null for a new one. */
@Immutable
data class TemplateEditor(
    val uid: String? = null,
    val name: String = "",
    val weekdays: Set<DayOfWeek> = DayOfWeek.entries.toSet(),
) {
    val canSave: Boolean get() = name.isNotBlank()
}

/** A template item being edited. [uid] is null for a new one. */
@Immutable
data class TemplateItemEditor(
    val templateUid: String,
    val uid: String? = null,
    val text: String = "",
    val targetMinutes: Int? = null,
    val remindAt: LocalTime? = null,
    val activityUid: String? = null,
) {
    val canSave: Boolean get() = text.isNotBlank()

    fun draft(): TemplateItemDraft = TemplateItemDraft(text, targetMinutes, remindAt, activityUid)
}

@Immutable
data class TemplatesUiState(
    val templates: List<DayTemplate> = emptyList(),
    val activities: List<Activity> = emptyList(),
    val templateEditor: TemplateEditor? = null,
    val itemEditor: TemplateItemEditor? = null,
)

sealed interface TemplatesAction {
    data object AddTemplate : TemplatesAction

    data class EditTemplate(
        val uid: String,
    ) : TemplatesAction

    data class TemplateChanged(
        val editor: TemplateEditor,
    ) : TemplatesAction

    data object SaveTemplate : TemplatesAction

    data object DeleteTemplate : TemplatesAction

    /** Moves the template being edited, at once (not on Save). */
    data class MoveTemplate(
        val up: Boolean,
    ) : TemplatesAction

    data class AddItem(
        val templateUid: String,
    ) : TemplatesAction

    data class EditItem(
        val uid: String,
    ) : TemplatesAction

    data class ItemChanged(
        val editor: TemplateItemEditor,
    ) : TemplatesAction

    data object SaveItem : TemplatesAction

    data object DeleteItem : TemplatesAction

    /** Moves the item being edited, at once (not on Save). */
    data class MoveItem(
        val up: Boolean,
    ) : TemplatesAction

    data object CloseEditor : TemplatesAction
}

class TemplatesViewModel(
    private val templates: TemplateRepository,
    activities: ActivityRepository,
) : ViewModel() {
    private val templateEditor = MutableStateFlow<TemplateEditor?>(null)
    private val itemEditor = MutableStateFlow<TemplateItemEditor?>(null)

    val uiState: StateFlow<TemplatesUiState> =
        combine(templates.templates, activities.activities, templateEditor, itemEditor, ::TemplatesUiState)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), TemplatesUiState())

    fun onAction(action: TemplatesAction) {
        when (action) {
            TemplatesAction.AddTemplate -> {
                templateEditor.value = TemplateEditor()
            }

            is TemplatesAction.EditTemplate -> {
                val template = uiState.value.templates.firstOrNull { it.uid == action.uid } ?: return
                templateEditor.value = TemplateEditor(template.uid, template.name, template.weekdays)
            }

            is TemplatesAction.TemplateChanged -> {
                templateEditor.value = action.editor.copy(name = action.editor.name.take(TEMPLATE_NAME_MAX_LENGTH))
            }

            TemplatesAction.SaveTemplate -> {
                val draft = templateEditor.value?.takeIf { it.canSave } ?: return
                templateEditor.value = null
                viewModelScope.launch {
                    if (draft.uid == null) {
                        templates.addTemplate(draft.name, draft.weekdays)
                    } else {
                        templates.updateTemplate(draft.uid, draft.name, draft.weekdays)
                    }
                }
            }

            TemplatesAction.DeleteTemplate -> {
                val uid = templateEditor.value?.uid ?: return
                templateEditor.value = null
                viewModelScope.launch { templates.deleteTemplate(uid) }
            }

            is TemplatesAction.MoveTemplate -> {
                val uid = templateEditor.value?.uid ?: return
                viewModelScope.launch { templates.moveTemplate(uid, action.up) }
            }

            is TemplatesAction.AddItem -> {
                itemEditor.value = TemplateItemEditor(action.templateUid)
            }

            is TemplatesAction.EditItem -> {
                val item =
                    uiState.value.templates
                        .flatMap { it.items }
                        .firstOrNull { it.uid == action.uid } ?: return
                itemEditor.value =
                    TemplateItemEditor(item.templateUid, item.uid, item.text, item.targetMinutes, item.remindAt, item.activityUid)
            }

            is TemplatesAction.ItemChanged -> {
                itemEditor.value = action.editor.copy(text = action.editor.text.take(AGENDA_TEXT_MAX_LENGTH))
            }

            TemplatesAction.SaveItem -> {
                val draft = itemEditor.value?.takeIf { it.canSave } ?: return
                itemEditor.value = null
                viewModelScope.launch {
                    if (draft.uid == null) {
                        templates.addItem(draft.templateUid, draft.draft())
                    } else {
                        templates.updateItem(draft.uid, draft.draft())
                    }
                }
            }

            TemplatesAction.DeleteItem -> {
                val uid = itemEditor.value?.uid ?: return
                itemEditor.value = null
                viewModelScope.launch { templates.deleteItem(uid) }
            }

            is TemplatesAction.MoveItem -> {
                val uid = itemEditor.value?.uid ?: return
                viewModelScope.launch { templates.moveItem(uid, action.up) }
            }

            TemplatesAction.CloseEditor -> {
                templateEditor.update { null }
                itemEditor.update { null }
            }
        }
    }
}
