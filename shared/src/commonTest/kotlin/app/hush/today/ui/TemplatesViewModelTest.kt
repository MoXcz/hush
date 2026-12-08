// SPDX-License-Identifier: GPL-3.0-or-later
package app.hush.today.ui

import app.hush.activities.FakeActivityRepository
import app.hush.today.FakeTemplateRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalTime
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class TemplatesViewModelTest {
    private val templates = FakeTemplateRepository()

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun TestScope.viewModel(): TemplatesViewModel =
        TemplatesViewModel(templates, FakeActivityRepository()).also { vm ->
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.uiState.collect {} }
        }

    private fun TestScope.act(
        vm: TemplatesViewModel,
        action: TemplatesAction,
    ) {
        vm.onAction(action)
        runCurrent()
    }

    @Test
    fun `adds a template with a name and weekdays, then renames it`() =
        runTest {
            val vm = viewModel()
            act(vm, TemplatesAction.AddTemplate)
            val editor = assertNotNull(vm.uiState.value.templateEditor)
            assertFalse(editor.canSave)
            act(vm, TemplatesAction.TemplateChanged(editor.copy(name = "Weekend", weekdays = setOf(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY))))
            act(vm, TemplatesAction.SaveTemplate)
            val template =
                vm.uiState.value.templates
                    .single()
            assertEquals("Weekend", template.name)
            assertEquals(setOf(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY), template.weekdays)

            act(vm, TemplatesAction.EditTemplate(template.uid))
            act(vm, TemplatesAction.TemplateChanged(assertNotNull(vm.uiState.value.templateEditor).copy(name = "Fin de semana")))
            act(vm, TemplatesAction.SaveTemplate)
            assertEquals(
                "Fin de semana",
                vm.uiState.value.templates
                    .single()
                    .name,
            )
        }

    @Test
    fun `adds, edits, reorders and deletes items`() =
        runTest {
            val uid = templates.addTemplate("Weekdays", setOf(DayOfWeek.MONDAY))
            val vm = viewModel()
            for (text in listOf("Aprender Alemán", "Boot.dev")) {
                act(vm, TemplatesAction.AddItem(uid))
                act(vm, TemplatesAction.ItemChanged(assertNotNull(vm.uiState.value.itemEditor).copy(text = text, targetMinutes = 30)))
                act(vm, TemplatesAction.SaveItem)
            }
            val items =
                vm.uiState.value.templates
                    .single()
                    .items
            assertEquals(listOf("Aprender Alemán", "Boot.dev"), items.map { it.text })

            act(vm, TemplatesAction.EditItem(items[1].uid))
            act(vm, TemplatesAction.ItemChanged(assertNotNull(vm.uiState.value.itemEditor).copy(remindAt = LocalTime(19, 0))))
            act(vm, TemplatesAction.MoveItem(up = true))
            act(vm, TemplatesAction.SaveItem)
            val moved =
                vm.uiState.value.templates
                    .single()
                    .items
            assertEquals(listOf("Boot.dev", "Aprender Alemán"), moved.map { it.text })
            assertEquals(LocalTime(19, 0), moved[0].remindAt)

            act(vm, TemplatesAction.EditItem(moved[1].uid))
            act(vm, TemplatesAction.DeleteItem)
            assertEquals(
                listOf("Boot.dev"),
                vm.uiState.value.templates
                    .single()
                    .items
                    .map { it.text },
            )
            assertNull(vm.uiState.value.itemEditor)
        }

    @Test
    fun `reorders and deletes templates`() =
        runTest {
            templates.addTemplate("Weekdays", setOf(DayOfWeek.MONDAY))
            val weekend = templates.addTemplate("Weekend", setOf(DayOfWeek.SUNDAY))
            val vm = viewModel()
            act(vm, TemplatesAction.EditTemplate(weekend))
            act(vm, TemplatesAction.MoveTemplate(up = true))
            assertEquals(
                listOf("Weekend", "Weekdays"),
                vm.uiState.value.templates
                    .map { it.name },
            )
            act(vm, TemplatesAction.DeleteTemplate)
            assertEquals(
                listOf("Weekdays"),
                vm.uiState.value.templates
                    .map { it.name },
            )
            assertTrue(vm.uiState.value.templateEditor == null)
        }
}
