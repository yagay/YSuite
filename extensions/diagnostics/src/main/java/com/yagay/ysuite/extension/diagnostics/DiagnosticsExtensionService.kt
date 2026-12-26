package com.yagay.ysuite.extension.diagnostics

import android.app.Service
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import com.yagay.suite.api.extensions.SuiteExtensionProtocol as Protocol

/** An independently installed, permission-free extension. Suite renders its page. */
class DiagnosticsExtensionService : Service() {
    private val endpoint by lazy {
        Messenger(Handler(Looper.getMainLooper()) { message ->
            if (message.what != Protocol.PAGE_REQUEST || !isSuiteCaller(message.sendingUid))
                return@Handler true
            val nonce = message.data.getString(Protocol.KEY_NONCE)
            if (nonce.isNullOrBlank() || nonce.length > 64) return@Handler true
            val runtime = Runtime.getRuntime()
            val memoryMb = (runtime.totalMemory() - runtime.freeMemory()) / (1024 * 1024)
            val body = getString(R.string.runtime_body, android.os.Process.myPid(), memoryMb)
            val reply = Message.obtain(null, Protocol.PAGE_RESPONSE).apply {
                data = Bundle().apply {
                    putString(Protocol.KEY_NONCE, nonce)
                    putString(Protocol.KEY_TITLE, getString(R.string.app_name))
                    putString(Protocol.KEY_BODY, body)
                    putString(Protocol.KEY_ACTION, Protocol.ACTION_EXPORT_DIAGNOSTICS)
                }
            }
            runCatching { message.replyTo?.send(reply) }
            true
        })
    }

    override fun onBind(intent: Intent?): IBinder? =
        if (intent?.action == Protocol.ACTION) endpoint.binder else null

    private fun isSuiteCaller(uid: Int): Boolean =
        uid >= 0 && packageManager.getPackagesForUid(uid).orEmpty().contains(HOST_PACKAGE) &&
            packageManager.checkSignatures(packageName, HOST_PACKAGE) == PackageManager.SIGNATURE_MATCH

    private companion object { const val HOST_PACKAGE = "com.yagay.YSuite" }
}
