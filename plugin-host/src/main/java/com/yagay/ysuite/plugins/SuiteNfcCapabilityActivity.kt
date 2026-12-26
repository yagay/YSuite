package com.yagay.ysuite.plugins

import androidx.compose.runtime.Composable
import com.yagay.ysuite.feature.ynfc.YnfcForegroundScreen

/** This route uses the original reader transport, not the vendor or emulation engines. */
class SuiteNfcCapabilityActivity : SuiteCapabilityActivity() {
    override val capability get() = SuiteCapabilityPacks.NFC

    @Composable
    override fun YContent() {
        if (!isFinishing && available()) {
            YnfcForegroundScreen(this, ::available, ::finish)
        }
    }
}
