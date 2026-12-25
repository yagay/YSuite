package com.yagay.ysuite.plugins

import android.content.Context
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import com.yagay.common.sdk.plugin.YManagedPage
import com.yagay.common.sdk.plugin.YManagedPageWire
import com.yagay.common.sdk.plugin.YManagedPageGrant

/** Separates installed, declared and authorized without waking any plugin. */
internal object SuiteManagedAccess {
    enum class State { NOT_INSTALLED, EXTERNAL, UPDATE_REQUIRED, SIGNER_MISMATCH, ENDPOINT_UNAVAILABLE, READY, CONSENT_REQUIRED, GRANTED }

    private val originals = BuildConfig.SUITE_PLUGIN_PACKAGES.split(',').toSet()
    fun isOriginal(pkg: String): Boolean = pkg in originals

    fun consentIntent(context: Context, pkg: String): Intent? {
        if (!isOriginal(pkg)) return null
        val pm = context.packageManager
        return try {
            @Suppress("DEPRECATION")
            val app = pm.getApplicationInfo(pkg, PackageManager.GET_META_DATA)
            if (app.metaData?.getBoolean("com.yagay.ysuite.plugin.MANAGED_CONSENT") != true) return null
            @Suppress("DEPRECATION")
            val provider = pm.resolveContentProvider(pkg + YManagedPageGrant.SUFFIX, 0)
            if (provider == null || provider.packageName != pkg || !provider.enabled || provider.exported) return null
            val name = ComponentName(pkg, "com.yagay.ysuite.plugin.SuiteManagedConsentActivity")
            @Suppress("DEPRECATION")
            val activity = pm.getActivityInfo(name, 0)
            if (activity.packageName != pkg || !activity.enabled || !activity.exported) return null
            Intent().setComponent(name)
        } catch (_: PackageManager.NameNotFoundException) {
            null
        } catch (_: RuntimeException) {
            null
        }
    }

    fun inspect(context: Context, pkg: String): State {
        if (!isOriginal(pkg)) return State.EXTERNAL
        val pm = context.packageManager
        return try {
            @Suppress("DEPRECATION")
            val app = pm.getApplicationInfo(pkg, PackageManager.GET_META_DATA)
            if (app.metaData?.getBoolean("com.yagay.ysuite.plugin.MANAGED_PAGE") != true)
                return State.UPDATE_REQUIRED
            val sameSigner = pm.checkSignatures(context.packageName, pkg) == PackageManager.SIGNATURE_MATCH
            val permission = context.packageName + ".MANAGED_PAGE"
            @Suppress("DEPRECATION")
            val provider = pm.resolveContentProvider(pkg + YManagedPage.SUFFIX, 0)
            if (sameSigner && provider != null && provider.packageName == pkg &&
                provider.readPermission == permission && provider.writePermission == permission &&
                context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED &&
                YManagedPageWire.available(context, pkg)) return State.READY
            if (consentIntent(context, pkg) != null)
                return if (YManagedPageGrant.hasAccess(context, pkg)) State.GRANTED else State.CONSENT_REQUIRED
            if (!sameSigner) State.SIGNER_MISMATCH else State.ENDPOINT_UNAVAILABLE
        } catch (_: PackageManager.NameNotFoundException) {
            State.NOT_INSTALLED
        } catch (_: RuntimeException) {
            State.ENDPOINT_UNAVAILABLE
        }
    }
}
