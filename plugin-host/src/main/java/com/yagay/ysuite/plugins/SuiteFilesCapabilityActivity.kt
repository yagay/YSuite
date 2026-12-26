package com.yagay.ysuite.plugins

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.provider.DocumentsContract as Docs
import android.provider.DocumentsContract.Document as Col
import android.text.InputFilter
import android.text.format.Formatter
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.ScrollView
import com.yagay.common.sdk.locale.YLocaleManager
import com.yagay.common.sdk.window.YWindowInsets
import com.yagay.xhongguo.ui.UiTheme
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/** No plugin component or URI broker. Every operation uses Suite's own user-selected tree grants. */
class SuiteFilesCapabilityActivity : Activity() {
    private data class Row(val tree: Uri, val document: Uri, val name: String,
        val directory: Boolean, val flags: Int = 0, val size: Long? = null,
        val mime: String? = null)

    private class Transfer(val source: Row) {
        val stop = AtomicBoolean()
    }

    private val executor = Executors.newSingleThreadExecutor()
    private val prefs get() = getSharedPreferences("suite_files_capability", MODE_PRIVATE)
    private lateinit var root: LinearLayout
    private lateinit var body: LinearLayout
    private lateinit var theme: UiTheme
    private var path = emptyList<Row>()
    private var generation = 0L
    private var epoch = -1L
    private var pending = false
    private var copySource: Row? = null
    private var transfer: Transfer? = null
    private var previewPending = false

    override fun attachBaseContext(base: Context) = super.attachBaseContext(YLocaleManager(base).wrap(base))

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val installed = SuiteCapabilityPacks.files(this) ?: run { finish(); return }
        epoch = installed.firstInstallTime
        if (prefs.getLong("epoch", -1L) != epoch) {
            // A fresh install must deliberately select its directories again. Do not
            // revoke a URI that another Suite capability could still be using.
            prefs.edit().clear().putLong("epoch", epoch).apply()
        }
        pending = state?.getBoolean("pending") == true
        theme = UiTheme(this, getSharedPreferences("plugin_host_ui", MODE_PRIVATE))
        root = theme.column().apply { setBackgroundColor(theme.page) }
        YWindowInsets.install(window, root)
        body = theme.column().apply {
            val pad = theme.dp(theme.pagePadding)
            setPaddingRelative(pad, theme.dp(12), pad, theme.dp(12))
        }
        root.addView(ScrollView(this).apply { isFillViewport = true; addView(body) },
            LinearLayout.LayoutParams(-1, -1))
        setContentView(root)
    }

    override fun onResume() {
        super.onResume()
        if (::body.isInitialized) load()
    }

    override fun onSaveInstanceState(state: Bundle) {
        state.putBoolean("pending", pending)
        super.onSaveInstanceState(state)
    }

    @Suppress("DEPRECATION")
    override fun onBackPressed() {
        val current = transfer
        if (current != null) current.stop.set(true)
        else if (path.isEmpty()) super.onBackPressed() else load(path.dropLast(1))
    }

    override fun onDestroy() {
        ++generation
        transfer?.stop?.set(true)
        executor.shutdownNow()
        if (::root.isInitialized) YWindowInsets.unbind(root)
        super.onDestroy()
    }

    private fun active() = SuiteCapabilityPacks.files(this)?.firstInstallTime == epoch && epoch > 0L

    private fun selected(): Set<String> = prefs.getStringSet("trees", emptySet()).orEmpty().toSet()
    private fun owned(): Set<String> = prefs.getStringSet("owned", emptySet()).orEmpty().toSet()

    @Suppress("DEPRECATION")
    private fun pick() {
        if (pending || !active()) return
        pending = true
        runCatching {
            startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT_TREE)
                .addFlags(ACCESS or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION or Intent.FLAG_GRANT_PREFIX_URI_PERMISSION), PICK)
        }.onFailure {
            pending = false
            load(message = R.string.suite_files_failed)
        }
    }

    @Deprecated("System document picker returns the user-approved grant")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != PICK || !pending) return
        pending = false
        if (resultCode != RESULT_OK) { load(); return }
        val ok = runCatching {
            check(active())
            val approval = requireNotNull(data)
            val uri = requireNotNull(approval.data)
            check(uri.scheme == "content" && Docs.isTreeUri(uri))
            val requested = approval.flags and ACCESS
            check(requested and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
            val existing = contentResolver.persistedUriPermissions.any { it.uri == uri }
            contentResolver.takePersistableUriPermission(uri, requested)
            val key = uri.toString()
            prefs.edit().putStringSet("trees", selected() + key)
                .putStringSet("owned", if (existing) owned() else owned() + key).apply()
        }.isSuccess
        load(message = if (ok) 0 else R.string.suite_files_failed)
    }

    private fun grant(tree: Uri) = contentResolver.persistedUriPermissions.firstOrNull {
        it.uri == tree && it.isReadPermission && tree.toString() in selected()
    }

    private fun load(destination: List<Row> = path, message: Int = 0, change: (() -> Unit)? = null) {
        if (!active()) { finish(); return }
        if (transfer != null) return
        val ticket = ++generation
        header(destination, message)
        note(R.string.suite_files_loading)
        executor.execute {
            val result = runCatching {
                check(active())
                change?.invoke()
                browse(destination.lastOrNull())
            }
            runOnUiThread {
                if (isFinishing || isDestroyed || ticket != generation) return@runOnUiThread
                if (!active()) { finish(); return@runOnUiThread }
                val rows = result.getOrNull()
                if (rows != null) path = destination
                header(if (rows == null) path else destination, message)
                if (rows == null) note(R.string.suite_files_failed) else render(rows.first, rows.second)
            }
        }
    }

    private fun browse(parent: Row?): Pair<List<Row>, Boolean> {
        if (parent == null) return selected().mapNotNull { saved ->
            runCatching {
                val tree = Uri.parse(saved)
                if (grant(tree) == null) null
                else readRoot(tree)
            }.getOrNull()
        }.sortedBy { it.name.lowercase() } to false
        check(grant(parent.tree) != null)
        val children = Docs.buildChildDocumentsUriUsingTree(parent.tree, Docs.getDocumentId(parent.document))
        val cursor = contentResolver.query(children, PROJECTION, null, null, null) ?: error("Unavailable directory")
        return cursor.use { c ->
            val rows = ArrayList<Row>()
            while (rows.size < MAX_ROWS && c.moveToNext()) {
                val mime = c.getString(2)
                rows += Row(parent.tree, Docs.buildDocumentUriUsingTree(parent.tree, c.getString(0)),
                    c.getString(1) ?: "—", mime == Col.MIME_TYPE_DIR, c.getInt(3),
                    if (c.isNull(4)) null else c.getLong(4).takeIf { it >= 0L }, mime)
            }
            rows.sortedWith(compareBy<Row> { !it.directory }.thenBy { it.name.lowercase() }) to
                (rows.size == MAX_ROWS && c.moveToNext())
        }
    }

    private fun readRoot(tree: Uri): Row {
        val document = Docs.buildDocumentUriUsingTree(tree, Docs.getTreeDocumentId(tree))
        val cursor = contentResolver.query(document, PROJECTION, null, null, null) ?: error("Unavailable tree")
        return cursor.use { c ->
            check(c.moveToFirst() && c.getString(2) == Col.MIME_TYPE_DIR)
            Row(tree, document, c.getString(1) ?: "—", true, c.getInt(3))
        }
    }

    private fun writable(node: Row, flag: Int): Boolean =
        node.flags and flag != 0 && grant(node.tree)?.isWritePermission == true

    private fun header(destination: List<Row>, message: Int) {
        body.removeAllViews()
        action(R.string.suite_files_back) { onBackPressed() }
        body.addView(theme.sectionTitle(destination.lastOrNull()?.name ?: getString(R.string.suite_files_title)))
        if (message != 0) note(message)
    }

    private fun render(rows: List<Row>, truncated: Boolean) {
        val parent = path.lastOrNull()
        if (parent == null) {
            note(R.string.suite_files_owner)
            if (!pending) action(R.string.suite_files_add, ::pick)
        } else if (writable(parent, Col.FLAG_DIR_SUPPORTS_CREATE)) {
            action(R.string.suite_files_create) { create(parent, Col.MIME_TYPE_DIR) }
            action(R.string.suite_files_new_text) { create(parent, "text/plain") }
        }
        copySource?.let { source ->
            body.addView(theme.pageSummary(getString(R.string.suite_files_copy_selected, source.name)))
            if (parent != null && writable(parent, Col.FLAG_DIR_SUPPORTS_CREATE)) {
                action(R.string.suite_files_copy_to_folder) {
                    askName(source.name, R.string.suite_files_copy_to_folder) { name ->
                        startCopy(source, parent, name)
                    }
                }
            }
            action(R.string.suite_files_copy_clear) { copySource = null; load() }
        }
        if (rows.isEmpty()) note(R.string.suite_files_empty)
        rows.forEach { row ->
            if (row.directory) action(row.name) { load(path + row) }
            else body.addView(theme.pageSummary(row.name + (row.size?.let {
                " · " + Formatter.formatShortFileSize(this, it)
            } ?: "")))
            if (parent == null) {
                action(getString(R.string.suite_files_remove, row.name)) {
                    AlertDialog.Builder(this).setMessage(getString(R.string.suite_files_remove_prompt, row.name))
                        .setNegativeButton(android.R.string.cancel, null)
                        .setPositiveButton(android.R.string.ok) { _, _ ->
                            load(change = {
                                val key = row.tree.toString()
                                if (key in owned()) grant(row.tree)?.let {
                                    val mode = Intent.FLAG_GRANT_READ_URI_PERMISSION or
                                        (if (it.isWritePermission) Intent.FLAG_GRANT_WRITE_URI_PERMISSION else 0)
                                    contentResolver.releasePersistableUriPermission(row.tree, mode)
                                }
                                prefs.edit().putStringSet("trees", selected() - key)
                                    .putStringSet("owned", owned() - key).apply()
                            })
                        }.show()
                }
            } else {
                if (writable(row, Col.FLAG_SUPPORTS_RENAME)) {
                    action(getString(R.string.suite_files_rename, row.name)) {
                        askName(row.name, R.string.suite_files_rename_title) { name ->
                            if (name != row.name) load(change = {
                                check(writable(row, Col.FLAG_SUPPORTS_RENAME))
                                check(Docs.renameDocument(contentResolver, row.document, name) != null)
                            })
                        }
                    }
                }
                if (canCopy(row)) {
                    if (row.mime?.startsWith("text/") == true) {
                        action(getString(R.string.suite_files_preview, row.name)) { preview(row) }
                    }
                    action(getString(R.string.suite_files_copy, row.name)) {
                        copySource = row
                        load()
                    }
                }
                if (writable(row, Col.FLAG_SUPPORTS_DELETE)) {
                    action(getString(R.string.suite_files_delete, row.name)) { confirmDelete(row) }
                }
            }
        }
        if (truncated) note(R.string.suite_files_truncated)
        action(R.string.refresh_list) { load() }
    }

    private fun create(parent: Row, mime: String) {
        askName("") { name ->
            load(change = {
                check(writable(parent, Col.FLAG_DIR_SUPPORTS_CREATE))
                check(Docs.createDocument(contentResolver, parent.document, mime, name) != null)
            })
        }
    }

    private fun preview(row: Row) {
        if (previewPending) return
        previewPending = true
        val ticket = generation
        executor.execute {
            val content = runCatching {
                check(active() && canCopy(row) && row.mime?.startsWith("text/") == true)
                val bytes = requireNotNull(contentResolver.openInputStream(row.document)).use {
                    val buffer = ByteArray(PREVIEW_BYTES + 1)
                    var used = 0
                    while (used < buffer.size) {
                        check(!Thread.currentThread().isInterrupted && active())
                        val count = it.read(buffer, used, buffer.size - used)
                        if (count < 0) break
                        if (count == 0) {
                            val byte = it.read()
                            if (byte < 0) break
                            buffer[used++] = byte.toByte()
                        } else used += count
                    }
                    buffer.copyOf(used)
                }
                String(bytes, 0, minOf(PREVIEW_BYTES, bytes.size), Charsets.UTF_8) to
                    (bytes.size > PREVIEW_BYTES)
            }.getOrNull()
            runOnUiThread {
                previewPending = false
                if (transfer != null || ticket != generation || isFinishing || isDestroyed || !active()) return@runOnUiThread
                if (content == null) { load(message = R.string.suite_files_failed); return@runOnUiThread }
                val text = TextView(this).apply {
                    val padding = theme.dp(16)
                    setPadding(padding, padding, padding, padding)
                    setTextIsSelectable(true)
                    this.text = content.first + if (content.second) ("\n\n" +
                        getString(R.string.suite_files_preview_truncated)) else ""
                }
                AlertDialog.Builder(this).setTitle(row.name).setView(ScrollView(this).apply {
                    addView(text)
                }).setPositiveButton(android.R.string.ok, null).show()
            }
        }
    }

    private fun confirmDelete(row: Row) {
        val message = if (row.directory) R.string.suite_files_delete_folder_prompt
            else R.string.suite_files_delete_file_prompt
        val dialog = AlertDialog.Builder(this).setMessage(getString(message, row.name))
            .setNegativeButton(android.R.string.cancel, null).setPositiveButton(R.string.suite_files_delete_confirm) { _, _ ->
                load(change = {
                    check(writable(row, Col.FLAG_SUPPORTS_DELETE))
                    check(Docs.deleteDocument(contentResolver, row.document))
                })
            }.show()
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).filterTouchesWhenObscured = true
    }

    private fun canCopy(row: Row): Boolean =
        !row.directory && row.flags and Col.FLAG_VIRTUAL_DOCUMENT == 0 && grant(row.tree) != null

    private fun sameDocument(first: Uri, second: Uri): Boolean =
        first.authority == second.authority && Docs.getDocumentId(first) == Docs.getDocumentId(second)

    private fun startCopy(source: Row, destination: Row, name: String) {
        if (transfer != null || !active() || !canCopy(source) ||
            !writable(destination, Col.FLAG_DIR_SUPPORTS_CREATE)) return
        if ((source.size ?: 0L) > SuiteFilesTransfer.MAX_BYTES) {
            load(message = R.string.suite_files_copy_too_large)
            return
        }
        val operation = Transfer(source)
        transfer = operation
        val ticket = ++generation
        header(path, 0)
        val progressText = theme.pageSummary(getString(R.string.suite_files_copy_working, source.name))
        body.addView(progressText)
        val progressBar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            isIndeterminate = source.size == null || source.size == 0L
        }
        body.addView(progressBar, LinearLayout.LayoutParams(-1, -2))
        action(android.R.string.cancel) {
            operation.stop.set(true)
            progressText.text = getString(R.string.suite_files_copy_stopping)
        }

        executor.execute {
            var lastUpdate = 0L
            val result = runCopy(operation, destination, name) { bytes ->
                val now = SystemClock.elapsedRealtime()
                if (now - lastUpdate >= 180L) {
                    lastUpdate = now
                    runOnUiThread {
                        if (transfer !== operation || ticket != generation || operation.stop.get()) return@runOnUiThread
                        copyProgress(source, bytes, progressBar, progressText)
                    }
                }
            }
            runOnUiThread {
                if (isFinishing || isDestroyed || ticket != generation || transfer !== operation) return@runOnUiThread
                transfer = null
                if (result == R.string.suite_files_copy_done) copySource = null
                load(message = result)
            }
        }
    }

    private fun copyProgress(source: Row, bytes: Long, progress: ProgressBar, label: TextView) {
        val total = source.size?.takeIf { it > 0L }
        val formatted = Formatter.formatShortFileSize(this, bytes)
        if (total == null || bytes > total) {
            progress.isIndeterminate = true
            label.text = getString(R.string.suite_files_copy_progress_unknown, formatted)
        } else {
            progress.isIndeterminate = false
            progress.progress = ((bytes * 100L) / total).toInt()
            label.text = getString(R.string.suite_files_copy_progress, formatted,
                Formatter.formatShortFileSize(this, total))
        }
    }

    private fun runCopy(operation: Transfer, destination: Row, name: String, progress: (Long) -> Unit): Int {
        var created: Uri? = null
        fun allowed() = !operation.stop.get() && !Thread.currentThread().isInterrupted &&
            active() && canCopy(operation.source) && writable(destination, Col.FLAG_DIR_SUPPORTS_CREATE)
        return try {
            if (!allowed()) throw SuiteFilesTransfer.Stopped()
            val source = operation.source
            val mime = source.mime?.takeIf { MIME_TYPE.matches(it) } ?: "application/octet-stream"
            val input = requireNotNull(contentResolver.openInputStream(source.document))
            input.use { from ->
                if (!allowed()) throw SuiteFilesTransfer.Stopped()
                val document = requireNotNull(Docs.createDocument(contentResolver, destination.document, mime, name))
                // A new-document response must never refer to the source or the destination folder.
                check(document.scheme == "content" && document.authority == destination.document.authority &&
                    !sameDocument(document, source.document) && !sameDocument(document, destination.document))
                created = document
                requireNotNull(contentResolver.openOutputStream(document, "w")).use { to ->
                    SuiteFilesTransfer.copy(from, to, shouldContinue = ::allowed, progress = progress)
                }
            }
            if (!allowed()) throw SuiteFilesTransfer.Stopped()
            R.string.suite_files_copy_done
        } catch (error: Exception) {
            val removed = created?.let { uri ->
                runCatching { Docs.deleteDocument(contentResolver, uri) }.getOrDefault(false)
            } ?: true
            when {
                !removed -> R.string.suite_files_copy_partial
                error is SuiteFilesTransfer.LimitExceeded -> R.string.suite_files_copy_too_large
                error is SuiteFilesTransfer.Stopped || operation.stop.get() -> R.string.suite_files_copy_cancelled
                else -> R.string.suite_files_failed
            }
        }
    }

    private fun askName(original: String, title: Int = R.string.suite_files_name, submit: (String) -> Unit) {
        val input = EditText(this).apply {
            setSingleLine(true)
            filters = arrayOf(InputFilter.LengthFilter(128))
            setText(original)
            selectAll()
        }
        val dialog = AlertDialog.Builder(this).setTitle(title).setView(input)
            .setNegativeButton(android.R.string.cancel, null).setPositiveButton(android.R.string.ok, null).show()
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).apply {
            filterTouchesWhenObscured = true
            setOnClickListener {
                val name = input.text.toString().trim()
                if (name.isBlank() || name == "." || name == ".." || name.any {
                        it == '/' || it == '\\' || it.isISOControl() || Character.getType(it) == Character.FORMAT.toInt()
                    }) input.error = getString(R.string.suite_files_bad_name)
                else { dialog.dismiss(); if (active()) submit(name) }
            }
        }
    }

    private fun note(res: Int) { body.addView(theme.pageSummary(getString(res))) }
    private fun action(res: Int, run: () -> Unit) = action(getString(res), run)
    private fun action(label: String, run: () -> Unit) {
        body.addView(Button(this).apply {
            text = label
            isAllCaps = false
            filterTouchesWhenObscured = true
            setOnClickListener { if (active()) run() else finish() }
        })
    }

    private companion object {
        const val PICK = 812
        const val MAX_ROWS = 200
        const val PREVIEW_BYTES = 128 * 1024
        val MIME_TYPE = Regex("[a-zA-Z0-9.+-]{1,64}/[a-zA-Z0-9.+_-]{1,128}")
        const val ACCESS = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        val PROJECTION = arrayOf(Col.COLUMN_DOCUMENT_ID, Col.COLUMN_DISPLAY_NAME, Col.COLUMN_MIME_TYPE,
            Col.COLUMN_FLAGS, Col.COLUMN_SIZE)
    }
}
