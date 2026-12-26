package com.yagay.ysuite.plugins

import android.app.Activity
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import androidx.annotation.StringRes

/** Compile-time Suite routes only. Package metadata never supplies code or privileges. */
internal object SuiteCapabilityPacks {
    internal data class Spec(
        val id: String, val pkg: String, val legacy: String,
        @StringRes val title: Int, @StringRes val owner: Int, val page: Class<out Activity>,
    )

    val FILES = Spec("files.saf", "com.yagay.yfiles.capability", "com.yagay.yfiles",
        R.string.suite_files_title, R.string.suite_files_owner, SuiteFilesCapabilityActivity::class.java)
    val DOWNLOAD = Spec("downloads.original", "com.yagay.ydownload.capability", "com.yagay.ydownload",
        R.string.suite_pack_downloads, R.string.suite_pack_downloads_description, SuiteDownloadCapabilityActivity::class.java)
    val NOTIFY = Spec("notifications.original", "com.yagay.ynotify.capability", "com.yagay.YNotify",
        R.string.suite_pack_notify, R.string.suite_pack_notify_description, com.yagay.YNotify.ui.MainActivity::class.java)
    val NFC = Spec("nfc.reader", "com.yagay.ynfc.capability", "com.yagay.YNFC",
        R.string.suite_pack_nfc, R.string.suite_pack_nfc_description, SuiteNfcCapabilityActivity::class.java)
    val all = listOf(FILES, DOWNLOAD, NOTIFY, NFC)

    @JvmStatic
    fun notificationPackAvailable(context: Context) = installed(context, NOTIFY) != null
    private const val PROTOCOL = "com.yagay.ysuite.CAPABILITY_PROTOCOL"
    private const val ID = "com.yagay.ysuite.CAPABILITY_ID"
    const val FLAGS = PackageManager.GET_META_DATA or PackageManager.GET_PERMISSIONS or
        PackageManager.GET_ACTIVITIES or PackageManager.GET_SERVICES or
        PackageManager.GET_RECEIVERS or PackageManager.GET_PROVIDERS

    internal fun declared(info: PackageInfo): Spec? {
        val app = info.applicationInfo ?: return null
        val metadata = app.metaData ?: return null
        if (!app.enabled || app.flags and ApplicationInfo.FLAG_HAS_CODE != 0 ||
            !info.requestedPermissions.isNullOrEmpty() || !info.activities.isNullOrEmpty() ||
            !info.services.isNullOrEmpty() || !info.receivers.isNullOrEmpty() ||
            !info.providers.isNullOrEmpty() ||
            !info.instrumentation.isNullOrEmpty() || metadata.getInt(PROTOCOL, -1) != 1) return null
        val id = metadata.getString(ID)
        return all.singleOrNull { it.pkg == info.packageName && it.id == id }
    }

    @Suppress("DEPRECATION")
    fun installed(context: Context, spec: Spec): PackageInfo? = runCatching {
        context.packageManager.getPackageInfo(spec.pkg, FLAGS or PackageManager.GET_INSTRUMENTATION)
            .takeIf { declared(it) == spec }
    }.getOrNull()

    fun files(context: Context): PackageInfo? = installed(context, FILES)
}
