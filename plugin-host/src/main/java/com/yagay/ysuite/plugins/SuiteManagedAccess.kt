package com.yagay.ysuite.plugins

import android.content.Context
import android.content.pm.PackageManager
import com.yagay.common.sdk.plugin.YManagedPage
import com.yagay.common.sdk.plugin.YManagedPageWire

/** Separates installed, declared and authorized without waking any plugin. */
internal object SuiteManagedAccess {
    enum class State { NOT_INSTALLED, EXTERNAL, UPDATE_REQUIRED, SIGNER_MISMATCH, ENDPOINT_UNAVAILABLE, READY }

    fun inspect(context: Context, pkg: String): State {
        val pm = context.packageManager
        return try {
            @Suppress("DEPRECATION")
            val app = pm.getApplicationInfo(pkg, PackageManager.GET_META_DATA)
            val meta = app.metaData ?: return State.EXTERNAL
            // Match the package's own monorepo declaration, not a copied title or app icon.
            if (meta.getString("com.yagay.ysuite.plugin.ID").isNullOrBlank() ||
                meta.getString("com.yagay.ysuite.RELEASE_TAG_PREFIX").isNullOrBlank()) return State.EXTERNAL
            if (!meta.getBoolean("com.yagay.ysuite.plugin.MANAGED_PAGE")) return State.UPDATE_REQUIRED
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
