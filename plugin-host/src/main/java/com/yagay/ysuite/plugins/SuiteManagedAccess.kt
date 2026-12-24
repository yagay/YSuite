package com.yagay.ysuite.plugins

import android.content.Context
import android.content.pm.PackageManager
import com.yagay.common.sdk.plugin.YManagedPage
import com.yagay.common.sdk.plugin.YManagedPageWire

/** Separates installed, declared and authorized without waking any plugin. */
internal object SuiteManagedAccess {
    enum class State { NOT_INSTALLED, EXTERNAL, UPDATE_REQUIRED, SIGNER_MISMATCH, ENDPOINT_UNAVAILABLE, READY }

    private val originals = BuildConfig.SUITE_PLUGIN_PACKAGES.split(',').toSet()
    fun isOriginal(pkg: String): Boolean = pkg in originals

    fun inspect(context: Context, pkg: String): State {
        if (!isOriginal(pkg)) return State.EXTERNAL
        val pm = context.packageManager
        return try {
            @Suppress("DEPRECATION")
            val app = pm.getApplicationInfo(pkg, PackageManager.GET_META_DATA)
            if (app.metaData?.getBoolean("com.yagay.ysuite.plugin.MANAGED_PAGE") != true)
                return State.UPDATE_REQUIRED
            if (pm.checkSignatures(context.packageName, pkg) != PackageManager.SIGNATURE_MATCH)
                return State.SIGNER_MISMATCH
            val permission = context.packageName + ".MANAGED_PAGE"
            @Suppress("DEPRECATION")
            val provider = pm.resolveContentProvider(pkg + YManagedPage.SUFFIX, 0)
            if (provider == null || provider.packageName != pkg || provider.readPermission != permission ||
                provider.writePermission != permission ||
                context.checkSelfPermission(permission) != PackageManager.PERMISSION_GRANTED ||
                !YManagedPageWire.available(context, pkg)) State.ENDPOINT_UNAVAILABLE else State.READY
        } catch (_: PackageManager.NameNotFoundException) {
            State.NOT_INSTALLED
        } catch (_: RuntimeException) {
            State.ENDPOINT_UNAVAILABLE
        }
    }
}
