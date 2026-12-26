package com.yagay.ysuite.plugins

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.DocumentsContract as Docs
import android.provider.DocumentsContract.Document as Col
import android.text.InputFilter
import android.text.format.Formatter
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import com.yagay.common.sdk.locale.YLocaleManager
import com.yagay.common.sdk.window.YWindowInsets
import com.yagay.xhongguo.ui.UiTheme
import java.util.concurrent.Executors

/** No plugin component or URI broker. Every operation uses Suite's own user-selected tree grants. */
class SuiteFilesCapabilityActivity : Activity() {
    private data class Row(val tree: Uri, val document: Uri, val name: String,
        val directory: Boolean, val flags: Int = 0, val size: Long? = null)

    private val executor = Executors.newSingleThreadExecutor()
    private val prefs get() = getSharedPreferences("suite_files_capability", MODE_PRIVATE)
    private lateinit var root: LinearLayout
    private lateinit var body: LinearLayout
    private lateinit var theme: UiTheme
    private var path = emptyList<Row>()
    private var generation = 0L
    private var epoch = -1L
    private var pending = false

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
        if (path.isEmpty()) super.onBackPressed() else load(path.dropLast(1))
    }

    override fun onDestroy() {
        ++generation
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
                rows += Row(parent.tree, Docs.buildDocumentUriUsingTree(parent.tree, c.getString(0)),
                    c.getString(1) ?: "—", c.getString(2) == Col.MIME_TYPE_DIR, c.getInt(3),
                    if (c.isNull(4)) null else c.getLong(4).takeIf { it >= 0L })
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
            action(R.string.suite_files_create) {
                askName("") { name ->
                    load(change = {
                        check(writable(parent, Col.FLAG_DIR_SUPPORTS_CREATE))
                        check(Docs.createDocument(contentResolver, parent.document, Col.MIME_TYPE_DIR, name) != null)
                    })
                }
            }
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
            } else if (writable(row, Col.FLAG_SUPPORTS_RENAME)) {
                action(getString(R.string.suite_files_rename, row.name)) {
                    askName(row.name) { name ->
                        if (name != row.name) load(change = {
                            check(writable(row, Col.FLAG_SUPPORTS_RENAME))
                            check(Docs.renameDocument(contentResolver, row.document, name) != null)
                        })
                    }
                }
            }
        }
        if (truncated) note(R.string.suite_files_truncated)
        action(R.string.refresh_list) { load() }
    }

    private fun askName(original: String, submit: (String) -> Unit) {
        val input = EditText(this).apply {
            setSingleLine(true)
            filters = arrayOf(InputFilter.LengthFilter(128))
            setText(original)
            selectAll()
        }
        val dialog = AlertDialog.Builder(this).setTitle(R.string.suite_files_name).setView(input)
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
        const val ACCESS = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        val PROJECTION = arrayOf(Col.COLUMN_DOCUMENT_ID, Col.COLUMN_DISPLAY_NAME, Col.COLUMN_MIME_TYPE,
            Col.COLUMN_FLAGS, Col.COLUMN_SIZE)
    }
}
