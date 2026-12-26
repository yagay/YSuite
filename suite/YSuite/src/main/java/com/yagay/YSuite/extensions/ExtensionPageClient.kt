package com.yagay.YSuite.extensions

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import com.yagay.suite.api.extensions.SuiteExtensionProtocol as Protocol
import com.yagay.suite.api.extensions.YParamExtensionContract as YParam
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeout
import java.util.UUID
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

internal data class ExtensionPage(val title: String, val body: String, val hostAction: String?, val fields: List<YParam.Field> = emptyList())

/** One short-lived authenticated request. No plugin code executes in the Suite process. */
internal object ExtensionPageClient {
    suspend fun fetch(context: Context, plugin: ExtensionInfo): ExtensionPage = withTimeout(5000) {
        suspendCancellableCoroutine { continuation ->
            val nonce = UUID.randomUUID().toString()
            val handler = Handler(Looper.getMainLooper())
            var bound = false
            lateinit var connection: ServiceConnection

            fun release() {
                if (bound) {
                    bound = false
                    runCatching { context.unbindService(connection) }
                }
            }
            fun fail(error: Throwable) {
                release()
                if (continuation.isActive) continuation.resumeWithException(error)
            }
            val reply = Messenger(Handler(Looper.getMainLooper()) { msg ->
                if (msg.what != Protocol.PAGE_RESPONSE || msg.sendingUid != plugin.uid)
                    return@Handler true
                runCatching {
                    val data = msg.data
                    require(data.getString(Protocol.KEY_NONCE) == nonce)
                    val title = data.getString(Protocol.KEY_TITLE)
                    val body = data.getString(Protocol.KEY_BODY)
                    val action = data.getString(Protocol.KEY_ACTION)
                    require(Protocol.validPage(title, body, action))
                    val fields = if (action == YParam.ACTION) {
                        require(plugin.id == YParam.ID && plugin.packageName == YParam.PACKAGE)
                        YParam.parseFields(data.getStringArrayList(YParam.KEY_FIELDS))
                    } else emptyList()
                    ExtensionPage(title!!, body!!, action, fields)
                }.onSuccess { page ->
                    release()
                    if (continuation.isActive) continuation.resume(page)
                }.onFailure { fail(it) }
                true
            })
            connection = object : ServiceConnection {
                override fun onServiceConnected(name: ComponentName, service: IBinder) {
                    if (!continuation.isActive) { release(); return }
                    runCatching {
                        require(name == plugin.service)
                        val request = Message.obtain(null, Protocol.PAGE_REQUEST).apply {
                            replyTo = reply
                            data = Bundle().apply {
                                putString(Protocol.KEY_NONCE, nonce)
                                putString(YParam.KEY_LOCALE, context.resources.configuration.locales[0].toLanguageTag())
                            }
                        }
                        Messenger(service).send(request)
                    }.onFailure { fail(it) }
                }
                override fun onServiceDisconnected(name: ComponentName) = fail(IllegalStateException("Extension disconnected"))
                override fun onBindingDied(name: ComponentName) = fail(IllegalStateException("Extension binding expired"))
                override fun onNullBinding(name: ComponentName) = fail(IllegalStateException("Extension rejected binding"))
            }
            continuation.invokeOnCancellation { handler.post { release() } }
            try {
                bound = context.bindService(Intent(Protocol.ACTION).setComponent(plugin.service), connection, Context.BIND_AUTO_CREATE)
                if (!bound) fail(IllegalStateException("Extension unavailable"))
            } catch (error: Throwable) {
                fail(error)
            }
        }
    }
}
