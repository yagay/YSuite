package com.yagay.yui

import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import androidx.compose.ui.platform.ComposeView
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.startup.Initializer
import java.util.WeakHashMap

class YUiInitializer : Initializer<Unit> {
    override fun create(context: Context) {
        val application = context.applicationContext as? Application ?: return
        YUiRuntime.install(application)
    }

    override fun dependencies(): List<Class<out Initializer<*>>> = emptyList()
}

object YUiRuntime {
    private data class BasePadding(
        val left: Int,
        val top: Int,
        val right: Int,
        val bottom: Int,
    )

    private val originalPadding = WeakHashMap<View, BasePadding>()
    private val lastViewAppearance = WeakHashMap<Activity, YAppearance>()
    private val foregroundActivities = WeakHashMap<Activity, Boolean>()
    private val pendingActivities = WeakHashMap<Activity, Boolean>()
    private var appearanceListener: SharedPreferences.OnSharedPreferenceChangeListener? = null
    private var installed = false

    @JvmStatic
    fun install(application: Application) {
        if (installed) return
        installed = true
        // Keep one observer of the shared appearance file for all View and Compose hosts.
        val appearance = YAppearanceStore(application)
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == null) return@OnSharedPreferenceChangeListener
            val changedKey = key.substringAfterLast('.')
            if (changedKey.startsWith("float_") ||
                changedKey.startsWith("overlay_") ||
                changedKey == "home_swipe_pin" || changedKey == "home_status") {
                // Overlay rendering has its own listener, not Activity chrome.
                return@OnSharedPreferenceChangeListener
            }
            val moduleScope = if (key.startsWith("module.")) {
                key.removePrefix("module.").substringBefore('.')
            } else null
            val foreground = synchronized(foregroundActivities) {
                foregroundActivities.keys.toList()
            }
            foreground.forEach { activity ->
                if (moduleScope == null || moduleScope == YAppearanceStore.moduleIdFor(activity)) {
                    schedule(activity)
                }
            }
        }
        appearanceListener = listener
        appearance.registerPreferenceListener(listener)
        // Do not auto-apply system dynamic colors to only the View side of a mixed UI.
        // The shared Material 3 scheme is applied by theme resources and YTheme.
        application.registerActivityLifecycleCallbacks(
            object : Application.ActivityLifecycleCallbacks {
                override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = schedule(activity)
                override fun onActivityResumed(activity: Activity) {
                    synchronized(foregroundActivities) { foregroundActivities[activity] = true }
                    schedule(activity)
                }
                override fun onActivityStarted(activity: Activity) = Unit
                override fun onActivityPaused(activity: Activity) {
                    synchronized(foregroundActivities) { foregroundActivities.remove(activity) }
                }
                override fun onActivityStopped(activity: Activity) = Unit
                override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
                override fun onActivityDestroyed(activity: Activity) {
                    synchronized(foregroundActivities) { foregroundActivities.remove(activity) }
                    synchronized(lastViewAppearance) { lastViewAppearance.remove(activity) }
                    synchronized(pendingActivities) { pendingActivities.remove(activity) }
                    if (!excluded(activity)) activity.findViewById<View>(android.R.id.content)?.let(YUiCommonBridge::unbind)
                }
            },
        )
    }

    private fun excluded(activity: Activity): Boolean = activity is YUiWindowOptOut || YUiCommonBridge.ownsWindow(activity)

    private fun schedule(activity: Activity) {
        if (excluded(activity)) return
        val enqueue = synchronized(pendingActivities) {
            if (pendingActivities.containsKey(activity)) false
            else {
                pendingActivities[activity] = true
                true
            }
        }
        if (!enqueue) return
        activity.window.decorView.post {
            synchronized(pendingActivities) { pendingActivities.remove(activity) }
            apply(activity)
        }
    }

    private fun apply(activity: Activity) {
        if (activity.isFinishing || activity.isDestroyed || excluded(activity)) return

        YView.applyComposeWindow(activity)

        val content = activity.findViewById<ViewGroup>(android.R.id.content) ?: return
        val compose = containsComposeView(content)
        if (!compose) {
            // Existing XML/View trees retain inflated text and theme values. Rebuild them only
            // after a real visual preference change; Compose reacts via rememberYAppearance.
            val current = YAppearanceStore(activity)
                .appearance(YAppearanceStore.moduleIdFor(activity))
                .copy(homeSwipePin = true, homeStatusVisible = true)
            val previous = synchronized(lastViewAppearance) {
                lastViewAppearance.put(activity, current)
            }
            if (previous != null && previous != current) {
                activity.recreate()
                return
            }
        }
        YView.applyRoot(content)
        // Never mutate component sizes/backgrounds after inflation. Material 3 owns widgets.

        // Compose owns its insets through YScaffold/Scaffold. Traditional View Activities receive
        // exactly one system-bar padding layer here so every standalone app and YSuite behave alike.
        if (compose) {
            ViewCompat.setOnApplyWindowInsetsListener(content, null)
            return
        }

        if (YUiCommonBridge.bind(content)) return

        val base = synchronized(originalPadding) {
            originalPadding.getOrPut(content) {
                BasePadding(content.paddingLeft, content.paddingTop, content.paddingRight, content.paddingBottom)
            }
        }
        ViewCompat.setOnApplyWindowInsetsListener(content) { view, insets ->
            val types = WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            val bars = insets.getInsets(types)
            view.setPadding(
                base.left + bars.left,
                base.top + bars.top,
                base.right + bars.right,
                base.bottom + bars.bottom,
            )
            WindowInsetsCompat.Builder(insets).setInsets(types, Insets.NONE).build()
        }
        ViewCompat.requestApplyInsets(content)
    }

    private fun containsComposeView(view: View): Boolean {
        if (view is ComposeView) return true
        if (view !is ViewGroup) return false
        for (i in 0 until view.childCount) {
            if (containsComposeView(view.getChildAt(i))) return true
        }
        return false
    }

}
