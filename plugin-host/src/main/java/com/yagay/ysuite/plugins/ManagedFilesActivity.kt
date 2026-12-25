package com.yagay.ysuite.plugins

import android.app.Activity
import android.app.AlertDialog
import android.content.ComponentName
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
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

/** YFiles product actions remain on this YSuite screen; document access lives in YFiles. */
class ManagedFilesActivity : Activity() {
    private data class Node(val handle: String, val name: String, val directory: Boolean, val size: Long?)
    private data class Listing(val nodes: List<Node>, val truncated: Boolean)
    private val worker = Executors.newSingleThreadExecutor()
    private var generation = 0L
    private var pending: Int = 0
    private var folders: List<Node> = emptyList()
    private lateinit var body: LinearLayout
    private lateinit var root: LinearLayout
    private lateinit var theme: UiTheme
    private val zh get() = resources.configuration.locales[0].language == "zh"
    private fun t(cn: String, en: String) = if (zh) cn else en

    override fun attachBaseContext(base: Context) = super.attachBaseContext(YLocaleManager(base).wrap(base))

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        if (!available(this)) { finish(); return }
        pending = state?.getInt("pending") ?: 0
        theme = UiTheme(this, getSharedPreferences("plugin_host_ui", MODE_PRIVATE))
        root = theme.column().apply { setBackgroundColor(theme.page) }
        YWindowInsets.install(window, root)
        body = theme.column().apply {
            val p = theme.dp(theme.pagePadding)
            setPaddingRelative(p, theme.dp(10), p, theme.dp(12))
        }
        root.addView(ScrollView(this).apply { isFillViewport = true; addView(body) },
            LinearLayout.LayoutParams(-1, -1))
        setContentView(root)
        load()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putInt("pending", pending)
        super.onSaveInstanceState(outState)
    }

    override fun onDestroy() {
        ++generation
        worker.shutdownNow()
        if (::root.isInitialized) YWindowInsets.unbind(root)
        super.onDestroy()
    }

    @Deprecated("Receives platform Activity result and explicit URI permission")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != pending || requestCode !in setOf(GRANT, PICK)) return
        pending = 0
        val accepted = requestCode != GRANT || resultCode != RESULT_OK || accept(data)
        val message = when {
            !accepted -> t("未能保存文件夹管理授权。", "Could not retain the folder-management grant.")
            requestCode == PICK && resultCode != RESULT_OK -> t("未添加文件夹。", "No folder was added.")
            else -> null
        }
        load(notice = message)
    }

    private fun hasGrant() = available(this) && contentResolver.persistedUriPermissions.any {
        it.uri == URI && it.isReadPermission && it.isWritePermission
    }

    private fun accept(data: Intent?): Boolean = runCatching {
        if (data == null || data.data != URI || data.flags and ACCESS != ACCESS || !available(this)) return false
        contentResolver.takePersistableUriPermission(URI, ACCESS)
        hasGrant()
    }.getOrDefault(false)

    @Suppress("DEPRECATION")
    private fun startApproval(request: Int) {
        if (pending != 0 || !available(this) || (request == PICK && !hasGrant())) return
        pending = request
        runCatching {
            startActivityForResult(Intent(if (request == GRANT) GRANT_ACTION else PICK_ACTION)
                .setComponent(ComponentName(PACKAGE, APPROVAL)), request)
        }.onFailure {
            pending = 0
            load(notice = t("无法打开授权界面。", "Could not open the permission prompt."))
        }
    }

    private fun renderBase(notice: String?) {
        body.removeAllViews()
        button(t("返回 YSuite", "Back to YSuite")) { finish() }
        summary(folders.lastOrNull()?.name ?: t("YFiles · 本地文件夹", "YFiles · Local folders"))
        if (notice != null) summary(notice)
    }

    private fun load(destination: List<Node> = folders, notice: String? = null,
                     operation: (() -> Unit)? = null) {
        val ticket = ++generation
        renderBase(notice)
        if (!hasGrant()) {
            summary(t("先允许 YSuite 管理你明确选中的文件夹。", "Allow YSuite to manage only folders you explicitly select."))
            if (pending == 0) button(t("授权管理所选文件夹", "Allow selected-folder management")) { startApproval(GRANT) }
            return
        }
        summary(t("正在加载…", "Loading…"))
        worker.execute {
            val changed = runCatching { operation?.invoke() }
            val listing = runCatching { read(destination.lastOrNull()?.handle) }.getOrNull()
            runOnUiThread {
                if (ticket != generation || isDestroyed || isFinishing) return@runOnUiThread
                if (!hasGrant()) { load(emptyList()); return@runOnUiThread }
                if (listing != null) folders = destination
                renderBase(notice)
                if (changed.isFailure) summary(t("文件操作失败，可能没有写入权限。", "File operation failed; write access may be unavailable."))
                if (listing == null) {
                    summary(t("无法读取当前目录。", "Could not read the current folder."))
                    button(t("返回文件夹列表", "Return to folder list")) { load(emptyList()) }
                } else render(listing)
            }
        }
    }

    private fun render(listing: Listing) {
        val path = folders
        val parent = path.lastOrNull()?.handle
        if (parent == null) {
            button(t("文件夹权限统计", "Folder access statistics")) {
                startActivity(ManagedPluginPageActivity.open(this, PACKAGE))
            }
            if (pending == 0) button(t("添加文件夹", "Add folder")) { startApproval(PICK) }
            button(t("撤销文件夹管理授权", "Revoke folder-management access")) {
                AlertDialog.Builder(this)
                    .setMessage(t("撤销 YSuite 的文件夹管理权限？不会移除 YFiles 原有的目录授权。", "Revoke YSuite access without removing folders from YFiles?"))
                    .setNegativeButton(android.R.string.cancel, null)
                    .setPositiveButton(android.R.string.ok) { _, _ ->
                        runCatching { contentResolver.releasePersistableUriPermission(URI, ACCESS) }
                        load(emptyList())
                    }.show()
            }
        } else {
            button(t("返回上一级", "Parent folder")) { load(path.dropLast(1)) }
            button(t("新建文件夹", "New folder")) { askName("") { n -> load(path) { edit("create_directory", parent, n) } } }
            button(t("新建文件", "New file")) { askName("") { n -> load(path) { edit("create_file", parent, n) } } }
        }
        if (listing.nodes.isEmpty()) summary(t("没有条目", "No entries"))
        listing.nodes.forEach { node ->
            if (node.directory) button(node.name) { load(path + node) }
            else summary(node.name + (node.size?.let { " · " + Formatter.formatShortFileSize(this, it) } ?: ""))
            if (parent != null) button(t("重命名：", "Rename: ") + node.name) {
                askName(node.name) { name ->
                    if (name != node.name) load(path) { edit("rename", node.handle, name) }
                }
            }
        }
        if (listing.truncated) summary(t("目录过大，仅显示前 200 项。", "Large folder; showing up to 200 entries."))
        button(t("刷新", "Refresh")) { load() }
    }

    private fun read(handle: String?): Listing {
        val result = contentResolver.query(URI, null, null, handle?.let { arrayOf(it) }, null)
            ?: error("No document response")
        return result.use { c ->
            val nodes = buildList {
                while (size < 200 && c.moveToNext()) {
                    val token = c.getString(0)?.takeIf(HANDLE::matches) ?: continue
                    add(Node(token, c.getString(1) ?: "—", c.getInt(2) != 0,
                        if (c.isNull(3)) null else c.getLong(3).takeIf { it >= 0 }))
                }
            }
            Listing(nodes, c.extras.getBoolean("truncated") || c.count > nodes.size)
        }
    }

    private fun edit(operation: String, handle: String, name: String) {
        val values = ContentValues(3).apply { put("operation", operation); put("handle", handle); put("name", name) }
        check(contentResolver.update(URI, values, null, null) == 1)
    }

    private fun askName(original: String, submit: (String) -> Unit) {
        val input = EditText(this).apply {
            setSingleLine(true)
            filters = arrayOf(InputFilter.LengthFilter(128))
            setText(original)
            selectAll()
        }
        val prompt = AlertDialog.Builder(this).setTitle(t("名称", "Name")).setView(input)
            .setNegativeButton(android.R.string.cancel, null).setPositiveButton(android.R.string.ok, null).show()
        prompt.getButton(AlertDialog.BUTTON_POSITIVE).apply {
            filterTouchesWhenObscured = true
            setOnClickListener {
                val name = input.text.toString().trim()
                if (name.isEmpty() || name == "." || name == ".." || name.any {
                        it == '/' || it == '\\' || it.isISOControl() || Character.getType(it) == Character.FORMAT.toInt()
                    }) input.error = t("请输入有效名称。", "Enter a valid name.")
                else { prompt.dismiss(); submit(name) }
            }
        }
    }

    private fun summary(text: String) { body.addView(theme.pageSummary(text)) }
    private fun button(label: String, action: () -> Unit) {
        body.addView(Button(this).apply {
            text = label
            isAllCaps = false
            filterTouchesWhenObscured = true
            setOnClickListener { action() }
        })
    }

    companion object {
        internal const val PACKAGE = "com.yagay.yfiles"
        private const val AUTHORITY = "com.yagay.yfiles.ysuite.documents-v1"
        private val URI = Uri.parse("content://$AUTHORITY/selected")
        private const val APPROVAL = "com.yagay.ysuite.feature.yfiles.provider.document.ManagedDocumentsApproval"
        private const val GRANT_ACTION = "com.yagay.yfiles.action.GRANT_MANAGED_DOCUMENTS"
        private const val PICK_ACTION = "com.yagay.yfiles.action.PICK_MANAGED_DOCUMENT_TREE"
        private const val ACCESS = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        private const val GRANT = 901
        private const val PICK = 902
        private val HANDLE = Regex("[a-f0-9]{8}-(?:[a-f0-9]{4}-){3}[a-f0-9]{12}")

        internal fun available(context: Context): Boolean = runCatching {
            val provider = context.packageManager.resolveContentProvider(AUTHORITY, 0)
            val approval = context.packageManager.getActivityInfo(ComponentName(PACKAGE, APPROVAL), 0)
            provider != null && provider.packageName == PACKAGE && !provider.exported && provider.enabled &&
                approval.packageName == PACKAGE && approval.exported && approval.enabled
        }.getOrDefault(false)
    }
}
