package com.yagay.ysuite.plugins

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Bundle
import androidx.core.content.ContextCompat
import com.yagay.common.sdk.locale.YLocaleManager
import com.yagay.yui.YComposeActivity

/** Internal page lifetime follows its installed declaration. The feature owns its own workers. */
abstract class SuiteCapabilityActivity : YComposeActivity() {
    internal abstract val capability: SuiteCapabilityPacks.Spec
    private var observing = false
    private val packChanges = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.data?.schemeSpecificPart == capability.pkg &&
                !intent.getBooleanExtra(Intent.EXTRA_REPLACING, false) && !available()) finish()
        }
    }

    final override fun attachBaseContext(newBase: Context) =
        super.attachBaseContext(YLocaleManager(newBase).wrap(newBase))

    final override fun onBeforeYContent(savedInstanceState: Bundle?) {
        if (!available()) finish()
    }

    final override fun onStart() {
        super.onStart()
        if (!available()) {
            finish()
            return
        }
        ContextCompat.registerReceiver(this, packChanges, IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addAction(Intent.ACTION_PACKAGE_REPLACED)
            addDataScheme("package")
        }, ContextCompat.RECEIVER_NOT_EXPORTED)
        observing = true
        if (!available()) finish()
    }

    final override fun onStop() {
        if (observing) {
            unregisterReceiver(packChanges)
            observing = false
        }
        super.onStop()
    }

    protected fun available() = SuiteCapabilityPacks.installed(this, capability) != null
}
