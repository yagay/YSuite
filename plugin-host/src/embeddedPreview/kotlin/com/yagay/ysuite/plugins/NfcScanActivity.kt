package com.yagay.ysuite.plugins

import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.provider.Settings
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import com.yagay.YNFC.nfc.foreground.ForegroundNfcReader
import com.yagay.common.sdk.window.YWindowInsets

/** Suite owns reader mode. A signed caller may only request a visible one-tag scan. */
class NfcScanActivity : Activity() {
    private lateinit var reader: ForegroundNfcReader
    private lateinit var scan: Button
    private lateinit var message: TextView

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        setResult(RESULT_CANCELED)
        if (!validCaller()) { finish(); return }
        reader = ForegroundNfcReader(this)
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val insets = (16 * resources.displayMetrics.density).toInt()
            setPadding(insets, insets, insets, insets)
        }
        message = TextView(this)
        scan = Button(this).apply {
            setText(R.string.host_nfc_scan)
            setOnClickListener {
                if (!validCaller() || !reader.enabled) return@setOnClickListener
                isEnabled = false
                message.setText(R.string.host_nfc_wait)
                if (reader.scan observation@ { reading ->
                        if (!validCaller() || isFinishing || isDestroyed) return@observation
                        reader.stop()
                        setResult(RESULT_OK, Intent().apply {
                            putStringArrayListExtra("technologies", ArrayList(reading.technologies))
                            reading.ndefRecords?.let { putExtra("ndef_count", it) }
                        })
                        finish()
                    }.isFailure) {
                    message.setText(R.string.host_nfc_failed)
                    isEnabled = true
                }
            }
        }
        panel.addView(message)
        panel.addView(scan)
        panel.addView(Button(this).apply {
            setText(R.string.host_nfc_settings)
            setOnClickListener {
                runCatching { startActivity(Intent(Settings.ACTION_NFC_SETTINGS)) }
                    .onFailure { message.setText(R.string.host_nfc_failed) }
            }
        }, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        panel.addView(Button(this).apply {
            setText(android.R.string.cancel)
            setOnClickListener { finish() }
        })
        setContentView(panel)
        YWindowInsets.install(window, panel)
    }

    override fun onResume() {
        super.onResume()
        if (!::reader.isInitialized) return
        if (!validCaller()) { finish(); return }
        scan.isEnabled = reader.enabled
        message.setText(when {
            !reader.supported -> R.string.host_nfc_unsupported
            !reader.enabled -> R.string.host_nfc_disabled
            else -> R.string.host_nfc_prompt
        })
    }

    override fun onPause() {
        if (::reader.isInitialized) reader.stop()
        super.onPause()
    }

    private fun validCaller(): Boolean {
        val caller = callingPackage ?: return false
        return caller == "com.yagay.ynfc.suitepreview" &&
            packageManager.checkSignatures(packageName, caller) == PackageManager.SIGNATURE_MATCH
    }
}
