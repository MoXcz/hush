// SPDX-License-Identifier: GPL-3.0-or-later
package app.hush.android

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.lifecycleScope
import app.hush.sync.SyncController
import app.hush.sync.SyncTrigger
import app.hush.today.ReminderController
import app.hush.today.TodoStarter
import app.hush.ui.App
import app.hush.ui.navigation.OPEN_PANIC_EXTRA
import app.hush.ui.navigation.OPEN_TODO_EXTRA
import kotlinx.coroutines.launch
import org.koin.android.ext.android.get

class MainActivity : ComponentActivity() {
    // Set when the block screen asks for the panic flow; App acknowledges it once shown.
    private var openPanic by mutableStateOf(false)
    private var openTimer by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) {
            openPanic = intent.wantsPanic()
            startTodo(intent)
        }
        setContent {
            App(
                openPanic = openPanic,
                onPanicOpened = { openPanic = false },
                openTimer = openTimer,
                onTimerOpened = { openTimer = false },
            )
        }
    }

    override fun onStart() {
        super.onStart()
        // Throttled and a no-op while unpaired.
        get<SyncController>().launchSync(SyncTrigger.Open)
        lifecycleScope.launch { get<ReminderController>().check() }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.wantsPanic()) openPanic = true
        startTodo(intent)
    }

    // A reminder's Start: pick the to-do and start (refused quietly during a work phase), then show the timer.
    private fun startTodo(intent: Intent) {
        val uid = intent.getStringExtra(OPEN_TODO_EXTRA) ?: return
        intent.removeExtra(OPEN_TODO_EXTRA)
        lifecycleScope.launch {
            get<TodoStarter>().start(uid)
            openTimer = true
        }
    }

    private fun Intent.wantsPanic(): Boolean = getBooleanExtra(OPEN_PANIC_EXTRA, false)
}
