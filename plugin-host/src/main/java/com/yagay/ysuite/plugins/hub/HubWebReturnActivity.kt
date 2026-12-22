package com.yagay.ysuite.plugins.hub

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import com.yagay.ysuite.plugins.BuildConfig
import com.yagay.ysuite.plugins.PluginHostActivity

/** Browser return only. Tokens never enter this exported component. */
class HubWebReturnActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val uri=intent?.data
        if (BuildConfig.PRIVATE_GITHUB_WEB_LOGIN && intent?.action==Intent.ACTION_VIEW &&
            uri?.scheme=="ysuite-private-github" && uri.host=="oauth" && uri.path=="/complete" &&
            HubWebReturn.take(uri.getQueryParameter("return_key"))) {
            startActivity(Intent(this,PluginHostActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
        }
        finish()
    }
}

internal object HubWebReturn {
    private var expected: String? = null
    private var expires = 0L
    @Synchronized fun arm(key: String) { expected=key;expires=SystemClock.elapsedRealtime()+60_000 }
    @Synchronized fun clear(key: String) { if(expected==key)expected=null }
    @Synchronized fun take(key: String?): Boolean {
        if(key==null || key!=expected || SystemClock.elapsedRealtime()>expires) return false
        expected=null
        return true
    }
}
