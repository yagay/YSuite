package com.yagay.ysuite.plugins

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.pm.PermissionInfo
import android.net.Uri
import android.provider.Settings
import com.yagay.ysuite.plugins.hub.HubApk
import java.io.File

/** Ordinary package management: system UI owns every install, uninstall and grant. */
internal class PluginLifecycle(private val context: Context) {
    private val pm get() = context.packageManager

    data class Permission(val name: String, val label: String, val granted: Boolean)
    data class LocalApk(val file: File, val packageName: String, val version: String)

    fun pickApk(): Intent = Intent(Intent.ACTION_OPEN_DOCUMENT)
        .addCategory(Intent.CATEGORY_OPENABLE)
        .setType("*/*")
        .putExtra(Intent.EXTRA_MIME_TYPES, arrayOf(APK_MIME, "application/octet-stream"))
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)

    fun canInstall(): Boolean = pm.canRequestPackageInstalls()

    fun installerSettings(): Intent = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, packageUri(context.packageName))

    fun appSettings(pkg: String): Intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, packageUri(pkg))

    fun uninstall(pkg: String): Intent {
        require(pkg != context.packageName)
        return Intent(Intent.ACTION_DELETE, packageUri(pkg))
    }

    @Suppress("DEPRECATION")
    fun permissions(pkg: String): List<Permission> {
        val info = pm.getPackageInfo(pkg, PackageManager.GET_PERMISSIONS)
        return info.requestedPermissions.orEmpty().mapIndexedNotNull { index, name ->
            val permission = try {
                pm.getPermissionInfo(name, 0)
            } catch (_: PackageManager.NameNotFoundException) {
                return@mapIndexedNotNull null
            }
            if (permission.protection != PermissionInfo.PROTECTION_DANGEROUS) return@mapIndexedNotNull null
            val flags = info.requestedPermissionsFlags?.getOrNull(index) ?: 0
            val granted = (flags and PackageInfo.REQUESTED_PERMISSION_GRANTED) != 0
            Permission(name, permission.loadLabel(pm)?.toString()?.ifBlank { name } ?: name, granted)
        }.distinctBy { it.name }.sortedWith(compareBy<Permission> { it.label }.thenBy { it.name })
    }

    /**
     * The user picked this local document, not a URL. Copy once into a bounded private file;
     * the same bytes inspected here are handed to Android. Repository downloads still use Hub verification.
     */
    @Suppress("DEPRECATION")
    fun stage(uri: Uri): LocalApk {
        require(uri.scheme == "content")
        val dir = File(HubApk.dir(context), "installer/local").apply { mkdirs() }
        val cutoff = System.currentTimeMillis() - 24L * 60 * 60 * 1000
        dir.listFiles { f -> f.isFile && f.name.startsWith("plugin-") && f.name.endsWith(".apk") }
            ?.filter { it.lastModified() in 1L until cutoff }?.forEach { it.delete() }
        val file = File.createTempFile("plugin-", ".apk", dir)
        var ready = false
        try {
            val input = context.contentResolver.openInputStream(uri) ?: error("No local document")
            input.use { stream ->
                file.outputStream().buffered().use { out ->
                    HubApk.bounded(stream) { bytes, count -> out.write(bytes, 0, count) }
                }
            }
            val info = pm.getPackageArchiveInfo(file.absolutePath, SuiteCapabilityPacks.FLAGS or PackageManager.GET_INSTRUMENTATION)
                ?: error("Not an APK")
            require(info.packageName != context.packageName)
            require(SuiteCapabilityPacks.declared(info) != null || info.activities.orEmpty().any {
                val meta = it.metaData ?: return@any false
                it.exported && it.enabled && meta.containsKey("com.yagay.ycommon.PLUGIN_ID") &&
                    meta.containsKey("com.yagay.ycommon.PLUGIN_PROTOCOL")
            }) { "Not a declared plugin" }
            ready = true
            return LocalApk(file, info.packageName, info.versionName ?: info.longVersionCode.toString())
        } finally {
            if (!ready) file.delete()
        }
    }

    @Suppress("DEPRECATION")
    fun install(apk: LocalApk): Intent {
        val intent = HubApk.install(context, apk.file)
        val installers = pm.queryIntentActivities(intent, PackageManager.MATCH_DEFAULT_ONLY or PackageManager.MATCH_SYSTEM_ONLY)
        val default = pm.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY or PackageManager.MATCH_SYSTEM_ONLY)
        val selected = installers.singleOrNull() ?: installers.firstOrNull {
            it.activityInfo.packageName == default?.activityInfo?.packageName &&
                it.activityInfo.name == default?.activityInfo?.name
        } ?: error("Android installer not available")
        return intent.setClassName(selected.activityInfo.packageName, selected.activityInfo.name)
    }

    private fun packageUri(pkg: String): Uri = Uri.fromParts("package", pkg, null)

    private companion object {
        const val APK_MIME = "application/vnd.android.package-archive"
    }
}
