package com.yagay.YNFC.nfc

import android.app.Activity
import android.nfc.NfcAdapter
import android.nfc.Tag
import android.nfc.tech.NfcA
import com.yagay.YNFC.CardModel
import com.yagay.YNFC.nfc.foreground.ForegroundNfcReader

/** Purpose-built NFC-A reader mode for the app's explicit one-card scan flow. */
class NfcReaderController(activity: Activity) {
    private val transport = ForegroundNfcReader(activity)

    fun enable(onCard: (CardModel) -> Unit): Result<Unit> = transport.start(
        NfcAdapter.FLAG_READER_NFC_A or NfcAdapter.FLAG_READER_SKIP_NDEF_CHECK, ::parse, onCard
    )

    fun disable() = transport.stop()

    private fun parse(tag: Tag): CardModel? {
        val uid = tag.id?.joinToString("") { "%02X".format(it) }?.uppercase().orEmpty()
        if (uid.isBlank()) return null
        var sak = "08"
        var atqa = "0400"
        runCatching {
            NfcA.get(tag)?.let {
                sak = "%02X".format(it.sak.toInt() and 0xFF)
                atqa = it.atqa.reversedArray().joinToString("") { b -> "%02X".format(b) }.uppercase()
            }
        }
        return CardModel("Card ${uid.takeLast(4)}", uid, sak, atqa)
    }
}
