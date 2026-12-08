// SPDX-License-Identifier: GPL-3.0-or-later
package app.hush.android.journal

import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.webkit.MimeTypeMap
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import app.hush.android.setup.ForegroundActivity
import app.hush.core.AppDispatchers
import app.hush.core.ApplicationScope
import app.hush.journal.DayFile
import app.hush.journal.JournalFolder
import app.hush.journal.JournalStorage
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.datetime.LocalDate
import java.io.FileNotFoundException
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger

/**
 * Day files in a folder picked with the Storage Access Framework (`OpenDocumentTree`), kept with a
 * persisted grant. Lists the folder only to find a file by name; never reads a file's contents.
 */
class SafJournalStorage(
    private val context: Context,
    private val dataStore: DataStore<Preferences>,
    private val foreground: ForegroundActivity,
    private val dispatchers: AppDispatchers,
    private val scope: ApplicationScope,
) : JournalStorage {
    private val resolver: ContentResolver = context.contentResolver
    private val mutableFolder = MutableStateFlow<JournalFolder>(JournalFolder.NotSet)
    private val keys = AtomicInteger()

    override val folder: StateFlow<JournalFolder> = mutableFolder.asStateFlow()

    init {
        scope.launch { mutableFolder.value = check(stored()) }
    }

    /** Main thread only. */
    override fun pickFolder() {
        val registry = foreground.activityResultRegistry ?: return
        var launcher: ActivityResultLauncher<Uri?>? = null
        launcher =
            registry.register("journal-folder-${keys.incrementAndGet()}", ActivityResultContracts.OpenDocumentTree()) { uri ->
                launcher?.unregister()
                if (uri != null) scope.launch { keep(uri) }
            }
        launcher.launch(null)
    }

    override suspend fun write(
        day: LocalDate,
        markdown: String,
    ): Boolean =
        withContext(dispatchers.io) {
            val tree = stored() ?: return@withContext false
            try {
                val directory = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
                val name = DayFile.fileName(day)
                val file = find(tree, name) ?: DocumentsContract.createDocument(resolver, directory, mimeType(), name)
                val out = file?.let { resolver.openOutputStream(it, "wt") } ?: return@withContext false
                out.use { it.write(markdown.toByteArray(Charsets.UTF_8)) }
                true
            } catch (e: SecurityException) {
                lost(tree)
            } catch (e: FileNotFoundException) {
                lost(tree)
            } catch (e: IllegalArgumentException) {
                lost(tree)
            } catch (e: IOException) {
                false
            }
        }

    private suspend fun keep(uri: Uri) {
        val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        val old = stored()
        val taken =
            withContext(dispatchers.io) {
                try {
                    resolver.takePersistableUriPermission(uri, flags)
                    true
                } catch (_: SecurityException) {
                    false
                }
            }
        // A folder that can't be kept leaves the old one as it was.
        if (!taken) return
        dataStore.edit { it[uriKey] = uri.toString() }
        if (old != null && old != uri) {
            withContext(dispatchers.io) {
                try {
                    resolver.releasePersistableUriPermission(old, flags)
                } catch (_: SecurityException) {
                }
            }
        }
        mutableFolder.value = check(uri)
    }

    private suspend fun stored(): Uri? = dataStore.data.first()[uriKey]?.let(Uri::parse)

    // A write to a folder replaced meanwhile says nothing about the new one.
    private suspend fun lost(tree: Uri): Boolean {
        if (stored() == tree) mutableFolder.value = JournalFolder.Lost
        return false
    }

    // Ready only while the grant is still held and the folder still answers.
    private suspend fun check(tree: Uri?): JournalFolder =
        withContext(dispatchers.io) {
            if (tree == null) return@withContext JournalFolder.NotSet
            val granted = resolver.persistedUriPermissions.any { it.uri == tree && it.isWritePermission }
            val name = if (granted) nameOf(tree) else null
            if (name != null) JournalFolder.Ready(name, tree.toString()) else JournalFolder.Lost
        }

    // Providers throw many kinds of runtime exceptions for a gone folder; any of them means no name.
    @Suppress("TooGenericExceptionCaught")
    private fun nameOf(tree: Uri): String? =
        try {
            val document = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
            resolver.query(document, arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null)?.use {
                if (it.moveToFirst()) it.getString(0) else null
            }
        } catch (_: RuntimeException) {
            null
        }

    private fun find(
        tree: Uri,
        name: String,
    ): Uri? {
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        val columns = arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME)
        // No cursor is a failed listing, not a missing file: creating would make a duplicate.
        val cursor = resolver.query(children, columns, null, null, null) ?: throw IOException("folder not listed")
        cursor.use {
            while (it.moveToNext()) {
                if (it.getString(1) == name) return DocumentsContract.buildDocumentUriUsingTree(tree, it.getString(0))
            }
        }
        return null
    }

    // A provider that doesn't know .md would add its own extension to the name ("2026-12-07.md.bin").
    private fun mimeType(): String = MimeTypeMap.getSingleton().getMimeTypeFromExtension("md") ?: "application/octet-stream"

    private companion object {
        val uriKey = stringPreferencesKey("journal_folder_uri")
    }
}
