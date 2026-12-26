package com.yagay.ysuite.plugins

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** React only to Android's protected full-uninstall broadcast, not ordinary upgrades. */
class SuitePackRemovalReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_PACKAGE_FULLY_REMOVED ||
            intent.data?.schemeSpecificPart != SuiteCapabilityPacks.DOWNLOAD.pkg) return
        val pending = goAsync()
        val app = context.applicationContext
        Thread({
            try {
                if (SuiteCapabilityPacks.installed(app, SuiteCapabilityPacks.DOWNLOAD) == null) {
                    runCatching { SuiteDownloadCapabilityActivity.cancelActiveOnPackRemoval(app) }
                }
            } finally {
                pending.finish()
            }
        }, "suite-download-pack-removal").start()
    }
}
