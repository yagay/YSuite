package com.yagay.ysuite.plugins

import android.Manifest
import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.Uri
import android.nfc.NfcAdapter
import android.nfc.NfcManager
import android.nfc.Tag
import android.nfc.tech.Ndef
import android.os.Bundle
import android.provider.Settings
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import androidx.core.content.ContextCompat
import com.yagay.common.sdk.locale.YLocaleManager
import com.yagay.common.sdk.window.YWindowInsets
import com.yagay.xhongguo.ui.UiTheme
import java.util.concurrent.Executors

/** Suite-owned foreground reader. Never reads card identifiers, writes tags, or exports payloads. */
class SuiteNfcCapabilityActivity : Activity() {
    private data class Observation(val technologies: List<String>, val ndef: Boolean, val recordCount: Int?)
    private val worker = Executors.newSingleThreadExecutor()
    private lateinit var theme: UiTheme
    private lateinit var root: LinearLayout
    private lateinit var body: LinearLayout
    private var resumed = false
    private var reader: NfcAdapter? = null
    private var session = 0L
    private var count = 0
    private var last: Observation? = null
    private var note = 0
    private var receiverRegistered = false
    private var removalReceiverRegistered = false
    private var exportPending = false
    private val adapter get() = getSystemService(NfcManager::class.java)?.defaultAdapter
    private val stateChanges = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action != NfcAdapter.ACTION_ADAPTER_STATE_CHANGED) return
            if (!ready()) { finish(); return }
            if (!canRead()) stopReading()
            render()
        }
    }
    private val packageChanges = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (!ready()) { stopReading(); finish() }
        }
    }

    override fun attachBaseContext(base: Context) =
        super.attachBaseContext(YLocaleManager(base).wrap(base))

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        if (!ready()) { finish(); return }
        exportPending = state?.getBoolean("exportPending") == true
        count = state?.getInt("count")?.coerceAtLeast(0) ?: 0
        last = state?.takeIf { it.getBoolean("observed") }?.let {
            Observation(it.getStringArrayList("tech").orEmpty().filter(PUBLIC_TECH.values::contains),
                it.getBoolean("ndef"), it.getInt("records", -1).takeIf { n -> n >= 0 })
        }
        theme = UiTheme(this, getSharedPreferences("plugin_host_ui", MODE_PRIVATE))
        root = theme.column().apply { setBackgroundColor(theme.page) }
        YWindowInsets.install(window, root)
        body = theme.column().apply {
            val padding = theme.dp(theme.pagePadding)
            setPaddingRelative(padding, theme.dp(12), padding, theme.dp(12))
        }
        root.addView(ScrollView(this).apply { isFillViewport = true; addView(body) },
            LinearLayout.LayoutParams(-1, -1))
        setContentView(root)
    }

    override fun onStart() {
        super.onStart()
        if (!::body.isInitialized || !ready()) { finish(); return }
        receiverRegistered = runCatching {
            ContextCompat.registerReceiver(this, stateChanges, IntentFilter(NfcAdapter.ACTION_ADAPTER_STATE_CHANGED),
                ContextCompat.RECEIVER_EXPORTED)
        }.isSuccess
        removalReceiverRegistered = runCatching {
            ContextCompat.registerReceiver(this, packageChanges, IntentFilter(Intent.ACTION_PACKAGE_REMOVED).apply {
                addDataScheme("package")
            }, ContextCompat.RECEIVER_EXPORTED)
        }.isSuccess
    }

    override fun onResume() {
        super.onResume()
        resumed = true
        if (!::body.isInitialized || !ready()) { finish(); return }
        render()
    }

    override fun onPause() {
        resumed = false
        stopReading()
        super.onPause()
    }

    override fun onStop() {
        if (receiverRegistered) unregisterReceiver(stateChanges)
        if (removalReceiverRegistered) unregisterReceiver(packageChanges)
        receiverRegistered = false
        removalReceiverRegistered = false
        super.onStop()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putBoolean("exportPending", exportPending)
        outState.putInt("count", count)
        last?.let {
            outState.putBoolean("observed", true)
            outState.putStringArrayList("tech", ArrayList(it.technologies))
            outState.putBoolean("ndef", it.ndef)
            outState.putInt("records", it.recordCount ?: -1)
        }
        super.onSaveInstanceState(outState)
    }

    override fun onDestroy() {
        worker.shutdownNow()
        if (::root.isInitialized) YWindowInsets.unbind(root)
        super.onDestroy()
    }

    private fun ready() = SuiteCapabilityPacks.installed(this, SuiteCapabilityPacks.NFC) != null
    private fun permitted() = checkSelfPermission(Manifest.permission.NFC) == PackageManager.PERMISSION_GRANTED
    private fun adapterEnabled() = runCatching { adapter?.isEnabled == true }.getOrDefault(false)
    private fun canRead() = permitted() && adapterEnabled()

    private fun startReading() {
        if (!resumed || !ready() || !canRead() || reader != null) return
        val current = adapter ?: return
        val ticket = ++session
        note = 0
        runCatching {
            current.enableReaderMode(this, { tag -> observe(ticket, tag) }, READER_FLAGS, null)
            reader = current
        }.onFailure { note = R.string.suite_nfc_read_failed }
        render()
    }

    private fun observe(ticket: Long, tag: Tag) {
        // The system discovered this metadata; the app sends no commands to the tag.
        val observation = runCatching {
            val technologies = tag.techList.mapNotNull { PUBLIC_TECH[it] }.distinct().sorted()
            val ndef = Ndef.get(tag)
            Observation(technologies, ndef != null, ndef?.cachedNdefMessage?.records?.size)
        }.getOrNull()
        runOnUiThread {
            if (!resumed || isDestroyed || isFinishing || ticket != session || reader == null) return@runOnUiThread
            if (!ready()) { stopReading(); finish(); return@runOnUiThread }
            if (observation == null) note = R.string.suite_nfc_read_failed else {
                if (count < Int.MAX_VALUE) count++
                note = 0
                last = observation
            }
            render()
        }
    }

    private fun stopReading() {
        ++session
        val activeReader = reader
        reader = null
        if (activeReader != null) runCatching { activeReader.disableReaderMode(this) }
    }

    private fun status(): Int = when {
        adapter == null -> R.string.suite_nfc_unsupported
        !permitted() -> R.string.suite_nfc_permission_unavailable
        !adapterEnabled() -> R.string.suite_nfc_off
        reader != null -> R.string.suite_nfc_scanning
        else -> R.string.suite_nfc_ready
    }

    private fun render() {
        body.removeAllViews()
        action(R.string.suite_nfc_back) { finish() }
        body.addView(theme.sectionTitle(getString(R.string.suite_nfc_title)))
        summary(getString(status()))
        summary(getString(R.string.suite_nfc_privacy))
        if (note != 0) summary(getString(note))
        if (adapter != null && permitted() && !canRead()) action(R.string.suite_nfc_settings, ::openNfcSettings)
        if (canRead()) {
            if (reader == null) action(R.string.suite_nfc_start, ::startReading)
            else action(R.string.suite_nfc_stop) { stopReading(); render() }
        }
        body.addView(theme.sectionTitle(getString(R.string.suite_nfc_diagnostics)))
        summary(getString(R.string.suite_nfc_count, count))
        last?.let {
            val tech = it.technologies.joinToString(", ").ifBlank { getString(R.string.suite_nfc_unknown_tech) }
            summary(getString(R.string.suite_nfc_technologies, tech))
            summary(when {
                !it.ndef -> getString(R.string.suite_nfc_no_ndef)
                it.recordCount == null -> getString(R.string.suite_nfc_ndef_unknown)
                else -> getString(R.string.suite_nfc_ndef_count, it.recordCount)
            })
        }
        if (last != null) action(R.string.suite_nfc_clear) {
            count = 0
            last = null
            note = 0
            render()
        }
        if (!exportPending) action(R.string.suite_nfc_export, ::exportDiagnostics)
    }

    private fun openNfcSettings() {
        if (!ready()) return
        stopReading()
        if (runCatching { startActivity(Intent(Settings.ACTION_NFC_SETTINGS)) }.isSuccess) return
        if (runCatching { startActivity(Intent(Settings.ACTION_WIRELESS_SETTINGS)) }.isFailure) {
            note = R.string.suite_nfc_settings_failed
            render()
        }
    }

    @Suppress("DEPRECATION")
    private fun exportDiagnostics() {
        if (!ready() || exportPending) return
        stopReading()
        exportPending = true
        runCatching {
            startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE)
                .setType("text/plain")
                .putExtra(Intent.EXTRA_TITLE, "YSuite-YNFC-diagnostics.txt"), EXPORT)
        }.onFailure {
            exportPending = false
            note = R.string.suite_nfc_export_failed
            render()
        }
    }

    @Deprecated("Receives the file selected through the Android document picker")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != EXPORT || !exportPending) return
        exportPending = false
        if (!ready()) { finish(); return }
        if (resultCode == RESULT_OK) {
            val uri = data?.data
            if (uri?.scheme != "content") note = R.string.suite_nfc_export_failed
            else writeDiagnostics(uri)
        }
        if (::body.isInitialized) render()
    }

    private fun writeDiagnostics(uri: Uri) {
        val observedTag = last
        val content = buildString {
            appendLine("YSuite / YNFC (public reader mode)")
            appendLine("sdk=" + android.os.Build.VERSION.SDK_INT)
            appendLine("nfc_supported=" + (adapter != null))
            appendLine("host_permission_granted=" + permitted())
            appendLine("adapter_enabled=" + adapterEnabled())
            appendLine("foreground_detections=" + count)
            appendLine("last_technologies=" + observedTag?.technologies?.joinToString(",").orEmpty())
            appendLine("last_ndef_record_count=" + (observedTag?.recordCount?.toString() ?: "unavailable"))
            appendLine("privacy=No tag IDs, tag payloads, card secrets or raw messages.")
        }
        worker.execute {
            val ok = runCatching {
                check(ready())
                val stream = contentResolver.openOutputStream(uri, "wt") ?: error("Document unavailable")
                stream.bufferedWriter(Charsets.UTF_8).use { it.write(content) }
            }.isSuccess
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                if (!ready()) { finish(); return@runOnUiThread }
                note = if (ok) R.string.suite_nfc_exported else R.string.suite_nfc_export_failed
                render()
            }
        }
    }

    private fun summary(value: String) { body.addView(theme.pageSummary(value)) }

    private fun action(label: Int, run: () -> Unit) {
        body.addView(Button(this).apply {
            text = getString(label)
            isAllCaps = false
            filterTouchesWhenObscured = true
            setOnClickListener { if (ready()) run() else finish() }
        })
    }

    private companion object {
        const val EXPORT = 824
        const val READER_FLAGS = NfcAdapter.FLAG_READER_NFC_A or NfcAdapter.FLAG_READER_NFC_B or
            NfcAdapter.FLAG_READER_NFC_F or NfcAdapter.FLAG_READER_NFC_V or NfcAdapter.FLAG_READER_NFC_BARCODE
        val PUBLIC_TECH = mapOf(
            "android.nfc.tech.NfcA" to "NFC-A",
            "android.nfc.tech.NfcB" to "NFC-B",
            "android.nfc.tech.NfcF" to "NFC-F",
            "android.nfc.tech.NfcV" to "NFC-V",
            "android.nfc.tech.Ndef" to "NDEF",
            "android.nfc.tech.NdefFormatable" to "NDEF-formatable",
            "android.nfc.tech.IsoDep" to "ISO-DEP",
            "android.nfc.tech.MifareClassic" to "MIFARE Classic",
            "android.nfc.tech.MifareUltralight" to "MIFARE Ultralight",
            "android.nfc.tech.NfcBarcode" to "NFC Barcode"
        )
    }
}
