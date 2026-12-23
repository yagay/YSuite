package com.yagay.yui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.view.View
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import com.google.android.material.appbar.MaterialToolbar

/** UI port only. The independent app owns the SDK instance and supplies Common's real implementation. */
object YUiCommonBridge {
    interface Owner {
        fun isEntry(context: Context): Boolean
        fun ownsWindow(activity: Activity): Boolean
        fun prepareWindow(activity: Activity, dark: Boolean)
        fun bindWindow(root: View)
        fun unbindWindow(root: View)
        fun open(context: Context, destination: Int)
    }

    const val MENU = 0
    const val LANGUAGE = 1
    const val DIAGNOSTICS = 2
    @Volatile private var owner: Owner? = null

    @JvmStatic fun install(implementation: Owner) { owner = implementation }
    @JvmStatic fun enabled(): Boolean = owner != null
    @JvmStatic fun isEntry(context: Context): Boolean = owner?.isEntry(context) == true
    @JvmStatic fun ownsWindow(activity: Activity): Boolean = owner?.ownsWindow(activity) == true
    @JvmStatic fun prepare(activity: Activity, dark: Boolean): Boolean {
        val active = owner ?: return false
        active.prepareWindow(activity, dark)
        return true
    }
    @JvmStatic fun bind(root: View): Boolean {
        val active = owner ?: return false
        active.bindWindow(root)
        return true
    }
    @JvmStatic fun unbind(root: View) { owner?.unbindWindow(root) }
    @JvmStatic fun display(context: Context, destination: Int = MENU) { owner?.open(context,destination) }
    @JvmStatic fun exportDiagnostics(context: Context): Boolean {
        val active = owner ?: return false
        active.open(context,DIAGNOSTICS)
        return true
    }

    @JvmStatic fun addToolbar(toolbar: MaterialToolbar) {
        val context = toolbar.context
        if (isEntry(context)) toolbar.menu.add("YCommon").setOnMenuItemClickListener {
            display(context)
            true
        }
    }

    @JvmStatic fun activity(context: Context): Activity? {
        var next = context
        repeat(24) {
            if (next is Activity) return next as Activity
            if (next !is ContextWrapper) return null
            val base = (next as ContextWrapper).baseContext ?: return null
            if (base === next) return null
            next = base
        }
        return null
    }
}

/** Keeps each native Activity's original UI framework; wraps only its resource context. */
open class YCommonAppCompatActivity : AppCompatActivity() {
    override fun attachBaseContext(newBase: Context) = super.attachBaseContext(YUiLocaleBridge.wrap(newBase))
}
open class YCommonNativeActivity : Activity() {
    override fun attachBaseContext(newBase: Context) = super.attachBaseContext(YUiLocaleBridge.wrap(newBase))
}

@Composable
fun YCommonAction() {
    val context = LocalContext.current
    if (YUiCommonBridge.isEntry(context)) {
        YIconAction(icon = YIcons.Settings, contentDescription = "YCommon", onClick = { YUiCommonBridge.display(context) })
    }
}
