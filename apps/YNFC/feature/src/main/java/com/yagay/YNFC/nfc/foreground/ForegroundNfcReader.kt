package com.yagay.YNFC.nfc.foreground

import android.app.Activity
import android.nfc.NfcAdapter
import android.nfc.NfcManager
import android.nfc.Tag
import android.nfc.tech.Ndef

/**
 * YNFC's original reader-mode transport, shared with the Suite foreground library.
 * Only the safe metadata projection is public when compiled into Suite.
 */
class ForegroundNfcReader(private val activity: Activity) {
    private val adapter = activity.getSystemService(NfcManager::class.java)?.defaultAdapter
    @Volatile private var generation = 0L
    @Volatile private var running = false
    val supported: Boolean get() = adapter != null
    val enabled: Boolean get() = runCatching { adapter?.isEnabled == true }.getOrDefault(false)

    data class Observation(val technologies: List<String>, val ndefRecords: Int?, val ndef: Boolean)

    fun scan(onObserved: (Observation) -> Unit): Result<Unit> =
        start(PUBLIC_FLAGS, ::observe, onObserved)

    @Synchronized
    internal fun <T : Any> start(flags: Int, project: (Tag) -> T?, onResult: (T) -> Unit): Result<Unit> =
        runCatching {
            if (running) return@runCatching
            val nfc = adapter ?: error("NFC adapter unavailable")
            val revision = ++generation
            running = true
            try {
                nfc.enableReaderMode(activity, { tag ->
                    if (running && generation == revision) {
                        runCatching { project(tag) }.getOrNull()?.let { value ->
                            activity.runOnUiThread {
                                if (running && generation == revision) onResult(value)
                            }
                        }
                    }
                }, flags, null)
            } catch (error: Exception) {
                running = false
                generation++
                throw error
            }
        }

    @Synchronized
    fun stop() {
        if (!running) return
        running = false
        generation++
        runCatching { adapter?.disableReaderMode(activity) }
    }

    private fun observe(tag: Tag): Observation {
        val ndef = Ndef.get(tag)
        return Observation(tag.techList.mapNotNull(TECHNOLOGIES::get).distinct().sorted(),
            ndef?.cachedNdefMessage?.records?.size, ndef != null)
    }

    companion object {
        private const val PUBLIC_FLAGS = NfcAdapter.FLAG_READER_NFC_A or NfcAdapter.FLAG_READER_NFC_B or
            NfcAdapter.FLAG_READER_NFC_F or NfcAdapter.FLAG_READER_NFC_V or NfcAdapter.FLAG_READER_NFC_BARCODE
        private val TECHNOLOGIES = mapOf(
            "android.nfc.tech.NfcA" to "NFC-A", "android.nfc.tech.NfcB" to "NFC-B",
            "android.nfc.tech.NfcF" to "NFC-F", "android.nfc.tech.NfcV" to "NFC-V",
            "android.nfc.tech.Ndef" to "NDEF", "android.nfc.tech.IsoDep" to "ISO-DEP",
            "android.nfc.tech.NfcBarcode" to "NFC Barcode",
        )
    }
}
