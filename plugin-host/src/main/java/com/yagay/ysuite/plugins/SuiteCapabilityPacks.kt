package com.yagay.ysuite.plugins

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager

/** An installed declaration only selects host-owned code; never read or execute plugin code. */
internal object SuiteCapabilityPacks {
    const val FILES_PACKAGE = "com.yagay.yfiles.capability"
    const val FILES_LEGACY_PACKAGE = "com.yagay.yfiles"
    const val FILES_ID = "files.saf"
    private const val PROTOCOL = "com.yagay.ysuite.CAPABILITY_PROTOCOL"
    private const val ID = "com.yagay.ysuite.CAPABILITY_ID"
    const val FLAGS = PackageManager.GET_META_DATA or PackageManager.GET_PERMISSIONS or
        PackageManager.GET_ACTIVITIES or PackageManager.GET_SERVICES or
        PackageManager.GET_RECEIVERS or PackageManager.GET_PROVIDERS

    internal fun isFilesDeclaration(info: PackageInfo): Boolean {
        val app = info.applicationInfo ?: return false
        val metadata = app.metaData ?: return false
        return info.packageName == FILES_PACKAGE && app.enabled &&
            app.flags and ApplicationInfo.FLAG_HAS_CODE == 0 &&
            info.requestedPermissions.isNullOrEmpty() && info.activities.isNullOrEmpty() &&
            info.services.isNullOrEmpty() && info.receivers.isNullOrEmpty() &&
            info.providers.isNullOrEmpty() &&
            metadata.getInt(PROTOCOL, -1) == 1 && metadata.getString(ID) == FILES_ID
    }

    @Suppress("DEPRECATION")
    fun files(context: Context): PackageInfo? = runCatching {
        context.packageManager.getPackageInfo(FILES_PACKAGE, FLAGS).takeIf(::isFilesDeclaration)
    }.getOrNull()
}
