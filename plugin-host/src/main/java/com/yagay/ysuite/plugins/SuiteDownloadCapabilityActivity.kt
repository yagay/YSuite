package com.yagay.ysuite.plugins

import android.app.Activity
import android.app.AlertDialog
import android.app.DownloadManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.InputFilter
import android.text.InputType
import android.text.format.Formatter
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Toast
import com.yagay.common.sdk.locale.YLocaleManager
import com.yagay.common.sdk.window.YWindowInsets
import com.yagay.xhongguo.ui.UiTheme
import java.net.URI
import java.util.UUID
import java.util.concurrent.Executors

/** The capability APK supplies no executable code. All downloads and URI grants belong to Suite. */
class SuiteDownloadCapabilityActivity : Activity() {
    private data class Transfer(
        val id: Long, val title: String, val state: Int, val downloaded: Long, val total: Long,
    )

    private val worker = Executors.newSingleThreadExecutor()
    private val handler = Handler(Looper.getMainLooper())
    private val manager get() = getSystemService(DownloadManager::class.java)
    private var epoch = 0L
    private var exportId = 0L
    private var resumed = false
    private var queued = false
    private var previous: List<Transfer>? = null
    private lateinit var theme: UiTheme
    private lateinit var root: LinearLayout
    private lateinit var queue: LinearLayout

    private val refresh = object : Runnable {
        override fun run() {
            if (!resumed) return
            if (!active()) { finish(); return }
            refreshQueue()
            handler.postDelayed(this, 1500L)
        }
    }

    override fun attachBaseContext(base: Context) =
        super.attachBaseContext(YLocaleManager(base).wrap(base))

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val info = SuiteCapabilityPacks.installed(this, SuiteCapabilityPacks.DOWNLOAD)
            ?: run { finish(); return }
        epoch = info.firstInstallTime
        if (epoch <= 0L) { finish(); return }
        exportId = state?.getLong("exportId") ?: 0L
        theme = UiTheme(this, getSharedPreferences("plugin_host_ui", MODE_PRIVATE))
        val panel = theme.column()
        val pad = theme.dp(theme.pagePadding)
        panel.setPaddingRelative(pad, theme.dp(12), pad, theme.dp(12))
        panel.addView(theme.sectionTitle(getString(R.string.suite_download_title)))
        panel.addView(theme.pageSummary(getString(R.string.suite_download_hint)))
        action(panel, getString(R.string.suite_download_add), ::downloadPrompt)
        if (android.os.Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) !=
            android.content.pm.PackageManager.PERMISSION_GRANTED) {
            action(panel, getString(R.string.suite_download_allow_notifications)) {
                requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), NOTIFICATION)
            }
        }
        queue = theme.column()
        panel.addView(queue)
        root = theme.column().apply { setBackgroundColor(theme.page) }
        root.addView(ScrollView(this).apply { isFillViewport = true; addView(panel) },
            LinearLayout.LayoutParams(-1, -1))
        YWindowInsets.install(window, root)
        setContentView(root)
        previous = emptyList()
        render(emptyList())
    }

    override fun onResume() {
        super.onResume()
        if (!::queue.isInitialized) return
        resumed = true
        handler.post(refresh)
    }

    override fun onPause() {
        resumed = false
        handler.removeCallbacks(refresh)
        super.onPause()
    }

    override fun onSaveInstanceState(state: Bundle) {
        state.putLong("exportId", exportId)
        super.onSaveInstanceState(state)
    }

    override fun onDestroy() {
        worker.shutdownNow()
        if (::root.isInitialized) YWindowInsets.unbind(root)
        super.onDestroy()
    }

    private fun active() = epoch > 0L &&
        SuiteCapabilityPacks.installed(this, SuiteCapabilityPacks.DOWNLOAD)?.firstInstallTime == epoch

    private fun downloadPrompt() {
        val input = EditText(this).apply {
            setSingleLine(true)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI or
                InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            filters = arrayOf(InputFilter.LengthFilter(2048))
            hint = "https://"
            isSaveEnabled = false
        }
        val dialog = AlertDialog.Builder(this).setTitle(R.string.suite_download_add)
            .setView(input)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(android.R.string.ok, null).show()
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).apply {
            filterTouchesWhenObscured = true
            setOnClickListener {
                val url = downloadUri(input.text.toString().trim())
                if (url == null) input.error = getString(R.string.suite_download_invalid)
                else {
                    input.text.clear()
                    dialog.dismiss()
                    enqueue(url)
                }
            }
        }
    }

    private fun enqueue(url: Uri) {
        worker.execute {
            val ok = runCatching {
                check(active())
                synchronized(taskLock) {
                    check(ids(this, epoch).size < MAX_TRANSFERS)
                    val title = safeFileName(url.lastPathSegment)
                        .ifBlank { getString(R.string.suite_download_default_file) }
                    val name = UUID.randomUUID().toString().take(12) + "-" + title
                    val request = DownloadManager.Request(url)
                        .setTitle(title)
                        .setDestinationInExternalFilesDir(this, Environment.DIRECTORY_DOWNLOADS, name)
                        .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                    val id = requireNotNull(manager).enqueue(request)
                    check(id > 0L)
                    if (!prefs(this).edit().putStringSet(taskKey(epoch), ids(this, epoch)
                            .mapTo(linkedSetOf()) { it.toString() }.apply { add(id.toString()) }).commit()) {
                        manager?.remove(id)
                        error("Could not persist task ownership")
                    }
                }
            }.isSuccess
            operationDone(ok)
        }
    }

    private fun refreshQueue() {
        if (queued || isFinishing || isDestroyed) return
        queued = true
        worker.execute {
            val state = runCatching {
                check(active())
                val known = synchronized(taskLock) { ids(this, epoch) }
                if (known.isEmpty()) emptyList() else transfers(requireNotNull(manager), known)
            }
            runOnUiThread {
                queued = false
                if (!resumed || isDestroyed || isFinishing || !active()) return@runOnUiThread
                val rows = state.getOrNull()
                if (rows != null && rows != previous) {
                    previous = rows
                    render(rows)
                } else if (rows == null && previous != null) {
                    previous = null
                    queue.removeAllViews()
                    queue.addView(theme.pageSummary(getString(R.string.suite_download_failed)))
                }
            }
        }
    }

    private fun render(transfers: List<Transfer>) {
        queue.removeAllViews()
        if (transfers.isEmpty()) queue.addView(theme.pageSummary(getString(R.string.suite_download_empty)))
        for (item in transfers) {
            queue.addView(theme.sectionTitle(item.title.ifBlank { getString(R.string.suite_download_default_file) }))
            val status = when (item.state) {
                DownloadManager.STATUS_PENDING -> R.string.suite_download_pending
                DownloadManager.STATUS_PAUSED -> R.string.suite_download_waiting
                DownloadManager.STATUS_RUNNING -> R.string.suite_download_running
                DownloadManager.STATUS_SUCCESSFUL -> R.string.suite_download_complete
                DownloadManager.STATUS_FAILED -> R.string.suite_download_job_failed
                else -> R.string.suite_download_unavailable
            }
            val sizes = if (item.total > 0)
                getString(R.string.suite_download_progress, Formatter.formatShortFileSize(this, item.downloaded),
                    Formatter.formatShortFileSize(this, item.total)) else ""
            queue.addView(theme.pageSummary(listOf(getString(status), sizes).filter(String::isNotEmpty).joinToString(" · ")))
            if (item.state == DownloadManager.STATUS_SUCCESSFUL) {
                action(queue, getString(R.string.suite_download_export)) { selectDestination(item) }
            }
            val deleteFile = item.state == DownloadManager.STATUS_SUCCESSFUL
            val activeTransfer = item.state in activeStates
            action(queue, getString(when {
                deleteFile -> R.string.suite_download_delete
                activeTransfer -> R.string.suite_download_cancel
                else -> R.string.suite_download_remove
            })) {
                AlertDialog.Builder(this)
                    .setMessage(if (deleteFile) R.string.suite_download_delete_confirm
                        else R.string.suite_download_remove_confirm)
                    .setNegativeButton(android.R.string.cancel, null)
                    .setPositiveButton(android.R.string.ok) { _, _ -> remove(item.id) }.show()
            }
        }
    }

    private fun remove(id: Long) {
        worker.execute {
            val ok = runCatching {
                check(active())
                synchronized(taskLock) {
                    val known = ids(this, epoch)
                    check(id in known)
                    requireNotNull(manager).remove(id)
                    check(prefs(this).edit().putStringSet(taskKey(epoch), (known - id)
                        .mapTo(linkedSetOf()) { it.toString() }).commit())
                }
            }.isSuccess
            operationDone(ok)
        }
    }

    @Suppress("DEPRECATION")
    private fun selectDestination(item: Transfer) {
        if (exportId > 0L || !active()) return
        exportId = item.id
        runCatching {
            startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE)
                .setType("application/octet-stream")
                .putExtra(Intent.EXTRA_TITLE, item.title.ifBlank { getString(R.string.suite_download_default_file) }), EXPORT)
        }.onFailure { exportId = 0L; operationDone(false) }
    }

    @Deprecated("The system document picker returns the user-approved destination")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != EXPORT) return
        val id = exportId
        exportId = 0L
        val target = data?.data
        if (id <= 0L || resultCode != RESULT_OK || target == null || target.scheme != "content" || !active()) return
        worker.execute {
            val ok = runCatching {
                synchronized(taskLock) { check(id in ids(this, epoch)) }
                check(active())
                val service = requireNotNull(manager)
                check(transfers(service, setOf(id)).single().state == DownloadManager.STATUS_SUCCESSFUL)
                android.os.ParcelFileDescriptor.AutoCloseInputStream(service.openDownloadedFile(id)).use { source ->
                    requireNotNull(contentResolver.openOutputStream(target, "w")).use { output ->
                        val bytes = ByteArray(64 * 1024)
                        var nextCheck = 0L
                        while (true) {
                            check(!Thread.currentThread().isInterrupted)
                            val now = SystemClock.elapsedRealtime()
                            if (now >= nextCheck) {
                                check(active())
                                nextCheck = now + 500L
                            }
                            val count = source.read(bytes)
                            if (count < 0) break
                            if (count > 0) output.write(bytes, 0, count)
                        }
                    }
                }
            }.isSuccess
            operationDone(ok)
        }
    }

    private fun operationDone(ok: Boolean) {
        runOnUiThread {
            if (isDestroyed || isFinishing || !active()) return@runOnUiThread
            Toast.makeText(this, if (ok) R.string.suite_download_done else R.string.suite_download_failed,
                Toast.LENGTH_SHORT).show()
            if (resumed) refreshQueue()
        }
    }

    private fun action(parent: LinearLayout, label: String, run: () -> Unit) {
        parent.addView(Button(this).apply {
            text = label
            isAllCaps = false
            filterTouchesWhenObscured = true
            setOnClickListener { if (active()) run() else finish() }
        })
    }

    companion object {
        private const val MAX_TRANSFERS = 64
        private const val EXPORT = 811
        private const val NOTIFICATION = 813
        private const val PREFIX = "owned:"
        private val taskLock = Any()
        private val activeStates = setOf(DownloadManager.STATUS_PENDING, DownloadManager.STATUS_RUNNING,
            DownloadManager.STATUS_PAUSED)

        private fun prefs(context: Context) = context.getSharedPreferences("suite_download_capability", Context.MODE_PRIVATE)
        private fun taskKey(epoch: Long) = PREFIX + epoch
        private fun ids(context: Context, epoch: Long): Set<Long> = prefs(context)
            .getStringSet(taskKey(epoch), emptySet()).orEmpty().mapNotNull { it.toLongOrNull() }
            .filter { it > 0L }.take(MAX_TRANSFERS).toSet()

        /** Blocks user info and IP literal hosts; no URL, path or token is stored in Suite prefs. */
        private fun downloadUri(raw: String): Uri? = runCatching {
            val url = URI(raw)
            check(raw.length in 9..2048 && url.scheme == "https" && url.host?.contains('.') == true &&
                url.rawUserInfo == null && url.rawFragment == null && url.port in setOf(-1, 443) &&
                url.host.any { it in 'a'..'z' || it in 'A'..'Z' })
            Uri.parse(url.toASCIIString())
        }.getOrNull()

        private fun safeFileName(leaf: String?): String = leaf.orEmpty()
            .map { ch -> if (ch.isLetterOrDigit() || ch in " ._-()") ch else '_' }
            .joinToString("").take(96).trim(' ', '.')

        private fun transfers(service: DownloadManager, requested: Set<Long>): List<Transfer> {
            check(requested.isNotEmpty() && requested.size <= MAX_TRANSFERS)
            val found = mutableMapOf<Long, Transfer>()
            requireNotNull(service.query(DownloadManager.Query().setFilterById(*requested.toLongArray())))
                .use { c ->
                    while (c.moveToNext()) {
                        val id = c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_ID))
                        if (id !in requested) continue
                        found[id] = Transfer(id, safeFileName(c.getString(c.getColumnIndexOrThrow(DownloadManager.COLUMN_TITLE))),
                            c.getInt(c.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS)),
                            c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR)).coerceAtLeast(0L),
                            c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES)))
                    }
                }
            return requested.sortedDescending().map { found[it] ?: Transfer(it, "", 0, 0, -1) }
        }

        /** Invoke off-main after a non-replacing removal. Skip rows already reported as finished.
         * DownloadManager exposes no atomic check-and-cancel if completion races this operation. */
        internal fun cancelActiveOnPackRemoval(context: Context) {
            if (SuiteCapabilityPacks.installed(context, SuiteCapabilityPacks.DOWNLOAD) != null) return
            synchronized(taskLock) {
                val service = context.getSystemService(DownloadManager::class.java) ?: return
                val state = prefs(context)
                for (key in state.all.keys.filter { it.startsWith(PREFIX) }) {
                    val epoch = key.removePrefix(PREFIX).toLongOrNull() ?: continue
                    val known = ids(context, epoch)
                    if (known.isEmpty()) continue
                    val active = transfers(service, known).filter { it.state in activeStates }.map { it.id }
                    if (active.isNotEmpty()) {
                        service.remove(*active.toLongArray())
                        state.edit().putStringSet(key, (known - active.toSet()).mapTo(linkedSetOf()) { it.toString() }).commit()
                    }
                }
            }
        }
    }
}
