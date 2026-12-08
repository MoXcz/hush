// SPDX-License-Identifier: GPL-3.0-or-later
package app.hush.di

import app.hush.core.ApplicationScope
import app.hush.data.prefs.DataStoreReminderStore
import app.hush.journal.JournalController
import app.hush.today.AgendaRepository
import app.hush.today.DayRollover
import app.hush.today.ReminderController
import app.hush.today.ReminderStore
import app.hush.today.RoomAgendaRepository
import app.hush.today.RoomTemplateRepository
import app.hush.today.TemplateRepository
import app.hush.today.TodoStarter
import app.hush.today.ui.TemplatesViewModel
import app.hush.today.ui.TodayViewModel
import org.koin.core.module.dsl.singleOf
import org.koin.core.module.dsl.viewModelOf
import org.koin.dsl.bind
import org.koin.dsl.module

val todayModule =
    module {
        singleOf(::RoomAgendaRepository) bind AgendaRepository::class
        singleOf(::RoomTemplateRepository) bind TemplateRepository::class
        single { DayRollover(get(), get(), get(), get<ApplicationScope>()) }
        singleOf(::DataStoreReminderStore) bind ReminderStore::class
        singleOf(::ReminderController)
        singleOf(::TodoStarter)
        singleOf(::JournalController)
        viewModelOf(::TodayViewModel)
        viewModelOf(::TemplatesViewModel)
    }
