package com.yagay.YSuite.extensions

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.net.Uri
import androidx.core.content.FileProvider
import com.yagay.suite.api.extensions.SuiteExtensionProtocol as Protocol
import com.yagay.suite.core.FeatureRegistry
import java.io.File
import java.security.MessageDigest
import java.util.UUID
import java.util.zip.ZipFile

internal data class ExtensionInfo(
    val id: String,
    val packageName: String,
    val service: ComponentName,
    val label: String,
    val version: String,
    val versionCode: Long,
    val uid: Int,
    val installEpoch: Long,
    val enabled: Boolean,
)

internal data class StagedExtension(val apk: File, val packageName: String, val id: String, val version: String)

/** Android's package manager is the source of truth; no downloaded DEX enters the host. */
internal class ExtensionManager(private val context: Context) {
    private val pm = context.packageManager
    private val prefs = context.getSharedPreferences("hosted_extension_state_v1", Context.MODE_PRIVATE)
    private val hostPackage = context.packageName
    private val embeddedIds = FeatureRegistry.all.map { it.id }.toSet()

    private fun signerSet(info: PackageInfo): Set<String> =
        info.signingInfo?.apkContentsSigners.orEmpty().map {
            MessageDigest.getInstance("SHA-256").digest(it.toByteArray())
                .joinToString("") { b -> "%02x".format(b.toInt() and 0xff) }
        }.toSet()

    @Suppress("DEPRECATION")
    private fun hostSigners(): Set<String> =
        signerSet(pm.getPackageInfo(hostPackage, PackageManager.GET_SIGNING_CERTIFICATES))

    private fun id(service: ServiceInfo): String? =
        service.metaData?.getString(Protocol.META_ID)?.takeIf {
            Protocol.validId(it) && it !in embeddedIds
        }

    private fun compatible(service: ServiceInfo): Boolean =
        service.exported && service.enabled && service.permission == Protocol.PERMISSION &&
            service.applicationInfo.enabled &&
            Protocol.supportsVersion(service.metaData?.getInt(Protocol.META_VERSION, -1) ?: -1) &&
            id(service) != null

    private fun stateKey(packageName: String, id: String, epoch: Long) = "$packageName:$id:$epoch"

    private fun packageBoundary(info: PackageInfo, apk: File): Boolean {
        // V1 is strictly a single APK with one service and no independent Android
        // permissions, Activities, boot receivers or exported provider surfaces.
        if (!info.activities.isNullOrEmpty() || !info.receivers.isNullOrEmpty() ||
            !info.requestedPermissions.isNullOrEmpty() || info.services.orEmpty().size != 1 ||
            info.providers.orEmpty().any { it.exported } ||
            !info.applicationInfo?.splitSourceDirs.isNullOrEmpty()) return false
        return ZipFile(apk).use { zip ->
            val entries = zip.entries()
            while (entries.hasMoreElements()) {
                val n = entries.nextElement().name
                if (n.startsWith("META-INF/xposed/") || n == "assets/xposed_init") return@use false
            }
            true
        }
    }

    private companion object {
        const val MAX_APK_BYTES = 128L * 1024 * 1024
        val PACKAGE_FLAGS = PackageManager.GET_SERVICES or PackageManager.GET_META_DATA or
            PackageManager.GET_SIGNING_CERTIFICATES or PackageManager.GET_ACTIVITIES or
            PackageManager.GET_RECEIVERS or PackageManager.GET_PROVIDERS or PackageManager.GET_PERMISSIONS or
            PackageManager.MATCH_DISABLED_COMPONENTS
    }

    @Suppress("DEPRECATION")
    fun scan(): List<ExtensionInfo> {
        val hostSigners = hostSigners()
        if (hostSigners.isEmpty()) return emptyList()
        val records = pm.queryIntentServices(Intent(Protocol.ACTION), PackageManager.GET_META_DATA)
            .mapNotNull { resolved ->
                runCatching {
                    val service = resolved.serviceInfo ?: return@runCatching null
                    val pkg = service.packageName
                    val id = id(service) ?: return@runCatching null
                    if (pkg == hostPackage || !compatible(service)) return@runCatching null
                    val info = pm.getPackageInfo(pkg, PACKAGE_FLAGS)
                    if (signerSet(info) != hostSigners || !packageBoundary(info, File(service.applicationInfo.sourceDir))) return@runCatching null
                    val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setPackage(pkg)
                    if (pm.queryIntentActivities(launcher, PackageManager.MATCH_DISABLED_COMPONENTS).isNotEmpty())
                        return@runCatching null
                    ExtensionInfo(
                        id, pkg, ComponentName(pkg, service.name),
                        service.applicationInfo.loadLabel(pm).toString().take(120),
                        info.versionName.orEmpty(), info.longVersionCode,
                        service.applicationInfo.uid, info.firstInstallTime,
                        prefs.getBoolean(stateKey(pkg, id, info.firstInstallTime), false),
                    )
                }.getOrNull()
            }
        // Refuse ambiguous IDs and multiple entry services, do not select first.
        val byId = records.groupingBy { it.id }.eachCount()
        val byPackage = records.groupingBy { it.packageName }.eachCount()
        val accepted = records.filter { byId[it.id] == 1 && byPackage[it.packageName] == 1 }
        val allowed = accepted.map { stateKey(it.packageName, it.id, it.installEpoch) }.toSet()
        val stale = prefs.all.keys.filter { it !in allowed }
        if (stale.isNotEmpty()) prefs.edit().apply { stale.forEach { remove(it) } }.apply()
        return accepted.sortedBy { it.label.lowercase() }
    }

    fun setEnabled(plugin: ExtensionInfo, enabled: Boolean) {
        val current = scan().firstOrNull { it.service == plugin.service && it.id == plugin.id && it.installEpoch == plugin.installEpoch }
            ?: error("Extension no longer available")
        prefs.edit().putBoolean(stateKey(current.packageName, current.id, current.installEpoch), enabled).apply()
    }

    @Suppress("DEPRECATION")
    fun stage(uri: Uri): StagedExtension {
        val dir = File(context.cacheDir, "extension-install").apply { mkdirs() }
        dir.listFiles()?.filter { it.isFile && System.currentTimeMillis() - it.lastModified() > 86_400_000L }
            ?.forEach { it.delete() }
        val file = File(dir, UUID.randomUUID().toString() + ".apk")
        try {
            require(uri.scheme == "content") { "Select an APK document" }
            val input = context.contentResolver.openInputStream(uri) ?: error("APK unavailable")
            input.use { source ->
                file.outputStream().use { output ->
                    val buffer = ByteArray(65536)
                    var total = 0L
                    while (true) {
                        val read = source.read(buffer)
                        if (read < 0) break
                        total += read
                        require(total <= MAX_APK_BYTES) { "APK exceeds size limit" }
                        output.write(buffer, 0, read)
                    }
                }
            }
            val info = pm.getPackageArchiveInfo(
                file.absolutePath,
                PACKAGE_FLAGS,
            ) ?: error("Invalid APK")
            require(info.packageName != hostPackage) { "Cannot install the host as a plugin" }
            val signers = signerSet(info)
            require(signers.isNotEmpty() && signers == hostSigners()) { "Extension signing certificate does not match Suite" }
            require(packageBoundary(info, file)) { "APK has standalone permissions, components, split code or Hook metadata" }
            val candidate = info.services.orEmpty().filter { compatible(it) }.singleOrNull()
                ?: error("APK does not contain one supported independent extension service")
            val id = id(candidate) ?: error("Invalid extension ID")
            val installed = runCatching {
                pm.getPackageInfo(info.packageName, PackageManager.GET_SIGNING_CERTIFICATES)
            }.getOrNull()
            if (installed != null) {
                require(signerSet(installed) == signers) { "Installed package signature mismatch" }
                val old = scan().singleOrNull { it.packageName == info.packageName && it.id == id }
                require(old != null) { "Existing package is not a compatible installed extension" }
                require(info.longVersionCode >= old.versionCode) { "Downgrade not allowed" }
            }
            require(scan().none { it.id == id && it.packageName != info.packageName }) { "Extension ID already installed" }
            return StagedExtension(file, info.packageName, id, info.versionName.orEmpty())
        } catch (e: Throwable) {
            file.delete()
            throw e
        }
    }

    @Suppress("DEPRECATION")
    fun installIntent(staged: StagedExtension): Intent {
        val uri = FileProvider.getUriForFile(context, "$hostPackage.extension_install", staged.apk)
        return Intent(Intent.ACTION_INSTALL_PACKAGE).setDataAndType(uri, "application/vnd.android.package-archive")
            .putExtra(Intent.EXTRA_RETURN_RESULT, true)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }

    fun uninstallIntent(plugin: ExtensionInfo): Intent {
        require(scan().any { it.service == plugin.service && it.id == plugin.id && it.installEpoch == plugin.installEpoch })
        return Intent(Intent.ACTION_DELETE, Uri.parse("package:" + plugin.packageName))
    }

}

class ExtensionInstallProvider : FileProvider()
