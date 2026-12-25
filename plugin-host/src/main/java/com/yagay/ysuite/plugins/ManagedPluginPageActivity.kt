package com.yagay.ysuite.plugins

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.app.AlertDialog
import android.os.Build
import android.os.Bundle
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import com.yagay.common.sdk.locale.YLocaleManager
import com.yagay.common.sdk.plugin.YManagedPageGrant
import com.yagay.common.sdk.plugin.YManagedPageWire
import com.yagay.common.sdk.plugin.YManagedPageWire.Snapshot
import com.yagay.common.sdk.window.YWindowInsets
import com.yagay.xhongguo.ui.CommonManagedPageView
import com.yagay.xhongguo.ui.CommonUiComponents
import com.yagay.xhongguo.ui.UiTheme
import java.util.concurrent.Executors

/** A normal YSuite screen, including when an older plugin has no readable settings. */
class ManagedPluginPageActivity : Activity() {
    companion object {
        private const val PACKAGE = "suite_original_plugin"
        private const val QUEUE = "queue_page"
        private const val CONSENT_PENDING = "consent_pending"
        private const val REQUEST_CONSENT = 643
        private const val DOWNLOAD = "com.yagay.ydownload"

        internal fun open(context: Context, pkg: String) =
            Intent(context, ManagedPluginPageActivity::class.java).putExtra(PACKAGE, pkg)
    }

    private var root: LinearLayout? = null
    private lateinit var page: LinearLayout
    private lateinit var scroll: ScrollView
    private lateinit var title: TextView
    private lateinit var theme: UiTheme
    private lateinit var pkg: String
    private var label = ""
    private var queue = -1
    private var consentPending = false
    private var generation = 0L
    private val worker = Executors.newSingleThreadExecutor()
    private var unregisterBack: (() -> Unit)? = null

    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(YLocaleManager(base).wrap(base))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val selected = intent.getStringExtra(PACKAGE)
        if (selected == null || !SuiteManagedAccess.isOriginal(selected)) {
            finish()
            return
        }
        pkg = selected
        consentPending = savedInstanceState?.getBoolean(CONSENT_PENDING) ?: false
        queue = if (pkg == DOWNLOAD) savedInstanceState?.getInt(QUEUE, -1)?.coerceIn(-1, 99) ?: -1 else -1
        label = runCatching {
            @Suppress("DEPRECATION")
            packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString()
        }.getOrDefault(pkg)

        theme = UiTheme(this, getSharedPreferences("plugin_host_ui", MODE_PRIVATE))
        val layout = theme.column().apply { setBackgroundColor(theme.page) }
        root = layout
        YWindowInsets.install(window, layout)
        val toolbar = LinearLayout(this).apply {
            gravity = android.view.Gravity.CENTER_VERTICAL
            setPadding(theme.dp(12), theme.dp(6), theme.dp(12), theme.dp(6))
        }
        toolbar.addView(Button(this).apply {
            text = getString(R.string.suite_managed_back)
            setOnClickListener { back() }
        })
        title = theme.pageSummary(label)
        toolbar.addView(title, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = theme.dp(12) })
        layout.addView(toolbar)
        page = theme.column().apply {
            val padding = theme.dp(theme.pagePadding)
            setPadding(padding, theme.dp(6), padding, theme.dp(10))
        }
        scroll = ScrollView(this).apply { isFillViewport = true; addView(page) }
        layout.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(layout)
        if (Build.VERSION.SDK_INT >= 33) {
            unregisterBack = Api33Back.register(this, ::back)
        }
    }

    override fun onResume() {
        super.onResume()
        if (::page.isInitialized) reload()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putInt(QUEUE, queue)
        outState.putBoolean(CONSENT_PENDING, consentPending)
        super.onSaveInstanceState(outState)
    }

    @Deprecated("Uses the platform Activity result grant")
    override fun onActivityResult(request: Int, result: Int, data: Intent?) {
        super.onActivityResult(request, result, data)
        if (request != REQUEST_CONSENT || !consentPending || !::pkg.isInitialized) return
        consentPending = false
        if (result == RESULT_OK && !YManagedPageGrant.accept(this, pkg, data)) {
            Toast.makeText(this, R.string.suite_managed_consent_failed, Toast.LENGTH_SHORT).show()
        }
        queue = -1
        reload()
    }

    @Suppress("DEPRECATION")
    private fun requestConsent() {
        if (consentPending) return
        val target = SuiteManagedAccess.consentIntent(this, pkg) ?: return
        consentPending = true
        runCatching { startActivityForResult(target, REQUEST_CONSENT) }.onFailure {
            consentPending = false
            Toast.makeText(this, R.string.suite_managed_consent_failed, Toast.LENGTH_SHORT).show()
            reload()
        }
    }

    private fun releaseConsent() {
        AlertDialog.Builder(this).setMessage(R.string.suite_managed_revoke_confirm)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.suite_managed_revoke) { _, _ ->
                runCatching {
                    contentResolver.releasePersistableUriPermission(YManagedPageGrant.settingsUri(pkg), YManagedPageGrant.ACCESS)
                }
                reload()
            }.show()
    }

    @Deprecated("Legacy back dispatcher")
    override fun onBackPressed() = back()

    private fun back() {
        if (queue >= 0) {
            queue = -1
            scroll.scrollTo(0, 0)
            reload()
        } else finish()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus && ::theme.isInitialized) YWindowInsets.appearance(window, theme.dark)
    }

    override fun onDestroy() {
        generation++
        unregisterBack?.invoke()
        unregisterBack = null
        root?.let { YWindowInsets.unbind(it) }
        root = null
        worker.shutdownNow()
        super.onDestroy()
    }

    private fun reload() {
        val id = if (queue < 0) "settings" else "queue.p$queue"
        load { access ->
            if (access == SuiteManagedAccess.State.GRANTED)
                if (id == "settings") YManagedPageGrant.fetch(applicationContext, pkg) else null
            else YManagedPageWire.fetch(applicationContext, pkg, id)
        }
    }

    private fun load(read: (SuiteManagedAccess.State) -> Snapshot?) {
        val ticket = ++generation
        page.removeAllViews()
        page.addView(theme.pageSummary(getString(R.string.suite_managed_loading)))
        worker.execute {
            val access = SuiteManagedAccess.inspect(applicationContext, pkg)
            val snapshot = if (access == SuiteManagedAccess.State.READY || access == SuiteManagedAccess.State.GRANTED)
                runCatching { read(access) }.getOrNull() else null
            runOnUiThread {
                if (ticket != generation || isDestroyed || isFinishing) return@runOnUiThread
                page.removeAllViews()
                title.text = snapshot?.page()?.title() ?: label
                if (snapshot == null) {
                    val reason = when (access) {
                        SuiteManagedAccess.State.UPDATE_REQUIRED -> R.string.suite_managed_update_required
                        SuiteManagedAccess.State.SIGNER_MISMATCH -> R.string.suite_managed_consent_update
                        SuiteManagedAccess.State.CONSENT_REQUIRED -> R.string.suite_managed_consent_required
                        SuiteManagedAccess.State.NOT_INSTALLED -> R.string.not_installed
                        else -> R.string.suite_managed_endpoint_unavailable
                    }
                    CommonUiComponents(theme).card(page).addView(theme.pageSummary(getString(reason)))
                    if (access == SuiteManagedAccess.State.CONSENT_REQUIRED) {
                        action(page, R.string.suite_managed_consent_request, !consentPending, ::requestConsent)
                    }
                    action(page, R.string.suite_managed_refresh, true, ::reload)
                    return@runOnUiThread
                }
                val fields = snapshot.page().fields()
                CommonManagedPageView.render(page, theme, fields.filterNot { queue >= 0 && it.id() == "more" }.map {
                    CommonManagedPageView.Row(it.id(), it.label(), it.value(),
                        it.choices().map { choice -> CommonManagedPageView.Choice(choice.id(), choice.label()) })
                }) { field, choice ->
                    load { current ->
                        if (current != access) null
                        else if (current == SuiteManagedAccess.State.GRANTED)
                            YManagedPageGrant.edit(applicationContext, pkg, snapshot, field, choice)
                        else YManagedPageWire.edit(applicationContext, pkg, snapshot, field, choice)
                    }
                }
                if (access == SuiteManagedAccess.State.GRANTED) {
                    action(page, R.string.suite_managed_revoke, true, ::releaseConsent)
                }
                if (access == SuiteManagedAccess.State.READY && pkg == DOWNLOAD && queue < 0) {
                    action(page, R.string.suite_managed_download_queue, true) { showQueue(0) }
                } else if (queue >= 0) {
                    val controls = LinearLayout(this)
                    page.addView(controls)
                    action(controls, R.string.suite_managed_previous, queue > 0) { showQueue(queue - 1) }
                    action(controls, R.string.suite_managed_refresh, true, ::reload)
                    action(controls, R.string.suite_managed_next, queue < 99 && fields.any { it.id() == "more" }) {
                        showQueue(queue + 1)
                    }
                }
            }
        }
    }

    private fun showQueue(index: Int) {
        queue = index.coerceIn(0, 99)
        scroll.scrollTo(0, 0)
        reload()
    }

    @androidx.annotation.RequiresApi(33)
    private object Api33Back {
        fun register(activity: Activity, back: () -> Unit): () -> Unit {
            val dispatcher = activity.onBackInvokedDispatcher
            val callback = OnBackInvokedCallback { back() }
            dispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, callback)
            return { dispatcher.unregisterOnBackInvokedCallback(callback) }
        }
    }

    private fun action(parent: LinearLayout, labelId: Int, enabled: Boolean, onClick: () -> Unit) {
        parent.addView(Button(this).apply {
            text = getString(labelId)
            isEnabled = enabled
            setOnClickListener { onClick() }
        })
    }
}
