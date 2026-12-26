package com.yagay.YSuite

import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.database.ContentObserver
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.UserManager
import android.util.Log
import com.yagay.common.sdk.YCommon
import com.yagay.common.sdk.YCommonAndroid
import com.yagay.yui.YUiLocaleBridge
import com.yagay.suite.core.FeatureRegistry
import com.yagay.suite.core.FeatureRuntimeManager
import com.yagay.suite.core.FeatureStateStore
import com.yagay.suite.core.RootManager
import com.yagay.suite.core.SuiteContract
import com.yagay.suite.core.SuiteCrashTracker
import com.yagay.suite.core.SuiteHookReloadCoordinator
import com.yagay.suite.core.SuiteLog
import com.yagay.suite.core.SuiteXposedServiceBroker

class YSuiteApp : Application() {
    override fun attachBaseContext(base: Context) {
        YUiLocaleBridge.install(SuiteLocaleController::localizedContext)
        super.attachBaseContext(SuiteLocaleController.localizedContext(base))
    }

    @Volatile
    private var initialized = false
    private var unlockReceiver: BroadcastReceiver? = null
    private val recoveryHandler = Handler(Looper.getMainLooper())
    private var brokerRegistered = false
    private var brokerRetryCount = 0
    private var startupRetryCount = 0
    private var mediaTaskRouter: YMiniMediaTaskRouter? = null
    private var mediaPanelObserver: ContentObserver? = null

    override fun onCreate() {
        super.onCreate()

        // OxygenOS may restore an existing YSuite/YMini task instead of
        // sending onNewIntent when the user taps its proxy media card.
        // Register before feature initialization; no additional Xposed Hook.
        runCatching {
            val router = YMiniMediaTaskRouter(this)
            registerActivityLifecycleCallbacks(router)
            mediaTaskRouter = router
            val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
                override fun onChange(selfChange: Boolean) {
                    router.onMediaPanelSignal()
                }
            }
            contentResolver.registerContentObserver(
                Uri.parse("content://$packageName.engine_status"), false, observer)
            mediaPanelObserver = observer
        }.onFailure { Log.w(TAG, "Media task router registration failed", it) }

        runCatching { SuiteCrashTracker.install(this) }
            .onFailure { Log.e(TAG, "Crash tracker initialization failed safely", it) }

        if (!isUserUnlockedSafely()) {
            runCatching { registerUnlockReceiver() }
                .onFailure { Log.e(TAG, "Unlock receiver registration failed safely", it) }
            Log.i(TAG, "User locked; deferring YSuite host initialization until ACTION_USER_UNLOCKED")
            return
        }

        runCatching { SuiteLocaleController.initializeLegacyDelegates(this) }
            .onFailure { Log.w(TAG, "Locale delegate startup failed safely", it) }

        runCatching { initializeUnlockedHost() }
            .onFailure { Log.e(TAG, "YSuite host bootstrap failed safely", it) }
    }

    @Synchronized
    private fun initializeUnlockedHost() {
        if (initialized || !isUserUnlockedSafely()) return
        unlockReceiver?.let { receiver -> runCatching { unregisterReceiver(receiver) } }
        unlockReceiver = null

        safeHostStep("common-sdk") {
            val runtime = runCatching { YCommonAndroid.get() }.getOrElse {
                YCommonAndroid.init(this, YCommon.Options("ysuite"))
            }
            safeSuiteLog(SuiteContract.HOST_MODULE_ID, "Common SDK " + runtime.diagnostics())
        }

        safeHostStep("crash-attribution") {
            SuiteCrashTracker.markActiveFeature(this, null)
        }

        // Each process-global subsystem is isolated. A missing/broken LSPosed service, Root backend,
        // OEM package service or post-update reload path must never prevent the shell from opening.
        ensureXposedBrokerRegistered()
        safeHostStep("root-manager") {
            RootManager.initialize(this)
        }
        safeHostStep("hook-reload") {
            SuiteHookReloadCoordinator.resumePending(this)
        }

        val states = runCatching { FeatureStateStore(this) }
            .getOrElse { error ->
                Log.e(TAG, "Feature state store unavailable; retrying host bootstrap", error)
                scheduleHostStartupRetry()
                return
            }
        val included = runCatching { FeatureRegistry.included() }
            .getOrElse { error ->
                Log.e(TAG, "Feature registry scan failed safely", error)
                emptyList()
            }
        val packageInfo = runCatching { packageManager.getPackageInfo(packageName, 0) }.getOrNull()
        val versionName = packageInfo?.versionName ?: "unknown"
        val versionCode = packageInfo?.longVersionCode ?: -1L

        safeSuiteLog(
            SuiteContract.HOST_MODULE_ID,
            "YSuite host starting; version=$versionName($versionCode); contract=${SuiteContract.REVISION}; " +
                "features=${included.size}; ids=${included.joinToString(",") { it.id }}",
        )

        included.forEach { feature ->
            val enabled = runCatching { states.isEnabled(feature) }
                .getOrElse { error ->
                    safeSuiteError(feature.id, "host state read failed; feature skipped", error)
                    return@forEach
                }
            if (!enabled) {
                safeSuiteLog(feature.id, "host disabled")
                return@forEach
            }

            safeSuiteLog(
                feature.id,
                "host runtime enable requested; class=${feature.runtimeInitializerClassName ?: "none"}",
            )
            runCatching { FeatureRuntimeManager.enable(this, feature) }
                .getOrElse { Result.failure(it) }
                .onSuccess {
                    safeSuiteLog(
                        feature.id,
                        "host runtime enabled; managed=${FeatureRuntimeManager.isManaged(feature.id)}; capabilities owned by YSuite",
                    )
                }
                .onFailure {
                    safeSuiteError(
                        feature.id,
                        "host runtime enable failed; class=${feature.runtimeInitializerClassName ?: "none"}",
                        it,
                    )
                }
        }

        initialized = true
        safeSuiteLog(
            SuiteContract.HOST_MODULE_ID,
            "YSuite host initialized; version=$versionName($versionCode); contract=${SuiteContract.REVISION}; " +
                "features=${included.size}; xposedListeners=${runCatching { SuiteXposedServiceBroker.listenerCount() }.getOrDefault(0)}",
        )
    }

    /** Also retry after returning to the app when the initial bounded boot retries expired. */
    fun retryHostRegistrationOnForeground() {
        recoveryHandler.removeCallbacksAndMessages(null)
        brokerRetryCount = 0
        startupRetryCount = 0
        if (initialized) {
            ensureXposedBrokerRegistered()
            // Initial feature initialization can fail independently of the app shell.
            // Reattach only enabled but missing managed runtimes when returning to YSuite.
            // Otherwise their FeatureHostRegistry entries stay missing indefinitely,
            // and a Root-granted app appears unprivileged to a single module.
            runCatching {
                val states = FeatureStateStore(this)
                FeatureRegistry.included().forEach { feature ->
                    if (states.isEnabled(feature) &&
                        !FeatureRuntimeManager.isRuntimeEnabled(feature.id)
                    ) {
                        // A failure in one feature must not prevent another module
                        // (for example TaskManager) from recovering its Root host.
                        FeatureRuntimeManager.enable(this, feature)
                            .onSuccess {
                                safeSuiteLog(feature.id, "managed feature runtime recovered on foreground")
                            }
                            .onFailure { error ->
                                safeSuiteError(feature.id, "foreground managed feature recovery failed", error)
                            }
                    }
                }
            }.onFailure {
                safeSuiteError(SuiteContract.HOST_MODULE_ID, "foreground feature recovery failed", it)
            }
        } else {
            runCatching { initializeUnlockedHost() }
                .onFailure { safeSuiteError(SuiteContract.HOST_MODULE_ID, "foreground host retry failed", it) }
        }
    }

    private fun ensureXposedBrokerRegistered() {
        if (brokerRegistered) return
        runCatching {
            SuiteXposedServiceBroker.takeOwnership(this)
        }.onSuccess {
            brokerRegistered = true
            brokerRetryCount = 0
        }.onFailure { error ->
            safeSuiteError(SuiteContract.HOST_MODULE_ID, "LSPosed broker registration failed; will retry", error)
            if (brokerRetryCount++ < MAX_RECOVERY_ATTEMPTS) {
                val delayMs = (1L shl brokerRetryCount.coerceAtMost(5)) * 1_000L
                recoveryHandler.postDelayed({ ensureXposedBrokerRegistered() }, delayMs)
            }
        }
    }

    private fun scheduleHostStartupRetry() {
        if (startupRetryCount++ >= MAX_RECOVERY_ATTEMPTS) return
        val delayMs = (1L shl startupRetryCount.coerceAtMost(5)) * 1_000L
        recoveryHandler.postDelayed({
            runCatching { initializeUnlockedHost() }
                .onFailure { safeSuiteError(SuiteContract.HOST_MODULE_ID, "host startup retry failed", it) }
        }, delayMs)
    }

    override fun onTerminate() {
        mediaPanelObserver?.let { runCatching { contentResolver.unregisterContentObserver(it) } }
        mediaPanelObserver = null
        mediaTaskRouter?.let { runCatching { unregisterActivityLifecycleCallbacks(it) } }
        mediaTaskRouter = null
        recoveryHandler.removeCallbacksAndMessages(null)
        runCatching { FeatureRuntimeManager.destroyAll(this) }
            .onFailure { Log.e(TAG, "Feature runtime shutdown failed safely", it) }
        super.onTerminate()
    }

    private fun registerUnlockReceiver() {
        if (unlockReceiver != null) return
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                if (intent?.action == Intent.ACTION_USER_UNLOCKED) {
                    runCatching { initializeUnlockedHost() }
                        .onFailure { Log.e(TAG, "Deferred host bootstrap failed safely", it) }
                }
            }
        }
        unlockReceiver = receiver
        val filter = IntentFilter(Intent.ACTION_USER_UNLOCKED)
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("DEPRECATION")
            registerReceiver(receiver, filter)
        }
    }

    private fun isUserUnlockedSafely(): Boolean = runCatching {
        getSystemService(UserManager::class.java)?.isUserUnlocked != false
    }.getOrElse {
        Log.w(TAG, "Cannot resolve user-unlocked state; assuming unlocked", it)
        true
    }

    private inline fun safeHostStep(name: String, block: () -> Unit) {
        runCatching(block).onFailure { error ->
            Log.e(TAG, "Host subsystem '$name' failed safely", error)
            safeSuiteError(SuiteContract.HOST_MODULE_ID, "host subsystem failed: $name", error)
        }
    }

    private fun safeSuiteLog(moduleId: String, message: String) {
        runCatching { SuiteLog.i(this, moduleId, message) }
            .onFailure { Log.w(TAG, "SuiteLog write failed: $message", it) }
    }

    private fun safeSuiteError(moduleId: String, message: String, error: Throwable) {
        runCatching { SuiteLog.e(this, moduleId, message, error) }
            .onFailure { Log.e(TAG, "$message (SuiteLog unavailable)", error) }
    }

    private companion object {
        const val TAG = "YSuite.App"
        const val MAX_RECOVERY_ATTEMPTS = 5
    }
}
