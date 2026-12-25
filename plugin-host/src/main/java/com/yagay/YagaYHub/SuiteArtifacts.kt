package com.yagay.YagaYHub

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import java.io.File
import org.json.JSONObject

internal const val SUITE_MANAGER_ARTIFACT = "YSuite-plugin-host-arm64-debug"

internal data class SuiteBuild(val name: String, val packageName: String, val artifactName: String) {
    val description get() = "YSuite 独立构建 · " + artifactName
}

internal fun suiteBuildCatalog(context: Context): List<SuiteBuild> = runCatching {
    val raw = context.assets.open("suite-build-artifacts.json").bufferedReader().use { it.readText() }
    val root = JSONObject(raw)
    require(root.getInt("schema") == 1)
    val rows = root.getJSONArray("builds")
    require(rows.length() <= 512)
    buildList {
        add(SuiteBuild("YSuite Manager", "com.yagay.YSuite.plugins", SUITE_MANAGER_ARTIFACT))
        repeat(rows.length()) { i ->
            val entry = rows.getJSONObject(i)
            val pkg = entry.getString("package")
            val artifact = entry.getString("artifact")
            if (pkg.matches(Regex("[A-Za-z][A-Za-z0-9_]*(?:\\.[A-Za-z][A-Za-z0-9_]*)+")) &&
                artifact.matches(Regex("[a-z][a-z0-9-]{0,63}-arm64-debug")) &&
                artifact != "ci-fixture-arm64-debug" && artifact != "ci-standard-arm64-debug") {
                add(SuiteBuild(entry.getString("name").take(80), pkg, artifact))
            }
        }
    }.distinctBy { it.packageName }
}.getOrDefault(listOf(SuiteBuild("YSuite Manager", "com.yagay.YSuite.plugins", SUITE_MANAGER_ARTIFACT)))

internal fun expectedSuitePackage(context: Context, owner: String, repo: String, artifact: String): String? =
    if (!owner.equals("yagay", true) || !repo.equals("YSuite", true)) null
    else suiteBuildCatalog(context).singleOrNull { it.artifactName == artifact }?.packageName

@Suppress("DEPRECATION")
internal fun validInstallCandidate(context: Context, file: File, expected: String?): Boolean = runCatching {
    val pm = context.packageManager
    val flag = PackageManager.GET_SIGNING_CERTIFICATES
    val candidate = if (Build.VERSION.SDK_INT >= 33) {
        pm.getPackageArchiveInfo(file.path, PackageManager.PackageInfoFlags.of(flag.toLong()))
    } else pm.getPackageArchiveInfo(file.path, flag)
    requireNotNull(candidate)
    require(expected == null || candidate.packageName == expected)
    val signers = requireNotNull(candidate.signingInfo?.apkContentsSigners).toSet()
    require(signers.isNotEmpty())
    val current = try {
        if (Build.VERSION.SDK_INT >= 33) pm.getPackageInfo(candidate.packageName, PackageManager.PackageInfoFlags.of(flag.toLong()))
        else pm.getPackageInfo(candidate.packageName, flag)
    } catch (_: PackageManager.NameNotFoundException) { null }
    if (current != null) {
        require(candidate.longVersionCode >= current.longVersionCode)
        require(signers == current.signingInfo?.apkContentsSigners?.toSet())
    }
    true
}.getOrDefault(false)
