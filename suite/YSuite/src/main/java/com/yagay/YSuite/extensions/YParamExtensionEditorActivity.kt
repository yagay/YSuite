package com.yagay.YSuite.extensions

import android.content.pm.PackageManager
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.*
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.yagay.YSuite.R
import com.yagay.suite.api.InstalledAppCatalog
import com.yagay.suite.api.extensions.YParamExtensionContract as Contract
import com.yagay.suite.core.FeatureRegistry
import com.yagay.suite.core.FeatureStateStore
import com.yagay.yparam.YParamApp
import com.yagay.yparam.data.AppConfig
import com.yagay.yparam.data.ConfigRepository
import com.yagay.yui.*
import io.github.libxposed.service.XposedService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * Real host-side YParam capability adapter. The independent package supplies only
 * its bounded form; installed app enumeration, preferences and LSPosed stay here.
 */
class YParamExtensionEditorActivity : YComposeActivity() {
    private fun session(manager: ExtensionManager): ExtensionInfo {
        val plugin = manager.scan().singleOrNull {
            it.id == Contract.ID && it.packageName == Contract.PACKAGE && it.enabled
        } ?: error("YParam extension unavailable")
        val expectedEpoch = intent.getLongExtra("epoch", -1L)
        require(plugin.installEpoch == expectedEpoch) { "Extension has been reinstalled" }
        require(plugin.versionCode == intent.getLongExtra("version", -1L)) { "Extension was updated" }
        return plugin
    }

    private fun backend() {
        val spec = FeatureRegistry.find("yparam") ?: error("YParam host adapter unavailable")
        check(FeatureStateStore(this).isEnabled(spec)) { "Enable the YParam host runtime first" }
        check(YParamApp.remotePrefs() != null) { "LSPosed is not connected to Suite" }
    }

    private fun verifyTarget(pkg: String) {
        require(pkg != packageName && pkg != Contract.PACKAGE)
        @Suppress("DEPRECATION")
        packageManager.getApplicationInfo(pkg, PackageManager.MATCH_DISABLED_COMPONENTS)
    }

    @Composable
    override fun YContent() {
        val manager = remember { ExtensionManager(applicationContext) }
        val scope = rememberCoroutineScope()
        var fields by remember { mutableStateOf(emptyList<Contract.Field>()) }
        var apps by remember { mutableStateOf(emptyList<InstalledAppCatalog.Entry>()) }
        var query by remember { mutableStateOf("") }
        var includeSystem by remember { mutableStateOf(false) }
        var onlyConfigured by remember { mutableStateOf(false) }
        var configured by remember { mutableStateOf(emptySet<String>()) }
        var target by remember { mutableStateOf<InstalledAppCatalog.Entry?>(null) }
        var form by remember { mutableStateOf(emptyMap<String, String>()) }
        var inScope by remember { mutableStateOf(false) }
        var baseline by remember { mutableStateOf("") }
        var hostEnabled by remember { mutableStateOf(false) }
        var busy by remember { mutableStateOf(true) }
        var status by remember { mutableStateOf("") }
        var generation by remember { mutableIntStateOf(0) }

        fun fail(t: Throwable) { status = t.message?.take(160) ?: t.javaClass.simpleName }
        BackHandler(enabled = target != null) { target = null; form = emptyMap() }
        LifecycleResumeEffect(Unit) {
            generation++
            onPauseOrDispose { }
        }
        LaunchedEffect(generation) {
            busy = true
            try {
                val plugin = withContext(Dispatchers.IO) { session(manager) }
                val page = ExtensionPageClient.fetch(this@YParamExtensionEditorActivity, plugin)
                check(page.hostAction == Contract.ACTION)
                fields = page.fields
                val result = withContext(Dispatchers.IO) {
                    session(manager)
                    InstalledAppCatalog.list(this@YParamExtensionEditorActivity, PackageManager.MATCH_DISABLED_COMPONENTS)
                        .filter { it.packageName != packageName && it.packageName != Contract.PACKAGE }
                        .sortedBy { it.label.lowercase() } to ConfigRepository.configuredPackages()
                }
                apps = result.first
                configured = result.second
                hostEnabled = FeatureRegistry.find("yparam")?.let { FeatureStateStore(this@YParamExtensionEditorActivity).isEnabled(it) } == true
                if (target != null) {
                    val pkg = target!!.packageName
                    inScope = withContext(Dispatchers.IO) { ConfigRepository.isInScope(pkg) }
                }
                status = ""
            } catch (t: CancellationException) { throw t }
            catch (t: Exception) { fields = emptyList(); target = null; fail(t) }
            finally { busy = false }
        }

        fun select(entry: InstalledAppCatalog.Entry) {
            if (busy) return
            busy = true
            scope.launch {
                try {
                    val info = withContext(Dispatchers.IO) {
                        session(manager); backend(); verifyTarget(entry.packageName)
                        val json = JSONObject(ConfigRepository.get(entry.packageName).toJson())
                        Triple(Contract.keys.associateWith { key -> json.optString(key, "") }, ConfigRepository.isInScope(entry.packageName), ConfigRepository.baseline(entry.packageName))
                    }
                    target = entry
                    form = info.first
                    inScope = info.second
                    baseline = info.third
                    status = ""
                } catch (t: CancellationException) { throw t }
                catch (t: Exception) { fail(t) }
                finally { busy = false }
            }
        }

        fun save(reset: Boolean) {
            val entry = target ?: return
            val snapshot = form
            if (busy) return
            busy = true
            scope.launch {
                try {
                    val next = withContext(Dispatchers.IO) {
                        session(manager); backend(); verifyTarget(entry.packageName)
                        if (reset) {
                            check(ConfigRepository.reset(entry.packageName)) { "Reset failed" }
                            Contract.keys.associateWith { "" }
                        } else {
                            val json = JSONObject()
                            Contract.values(snapshot).forEach { (key, value) -> json.put(key, value) }
                            check(ConfigRepository.ensureBaseline(this@YParamExtensionEditorActivity, entry.packageName)) { "Baseline capture failed" }
                            check(ConfigRepository.save(entry.packageName, AppConfig.fromJson(json.toString()))) { "Save failed" }
                            snapshot
                        }
                    }
                    form = next
                    configured = withContext(Dispatchers.IO) { ConfigRepository.configuredPackages() }
                    baseline = withContext(Dispatchers.IO) { ConfigRepository.baseline(entry.packageName) }
                    status = getString(R.string.extension_yparam_saved)
                } catch (t: CancellationException) { throw t }
                catch (t: Exception) { fail(t) }
                finally { busy = false }
            }
        }

        fun requestScope() {
            val entry = target ?: return
            if (busy) return
            busy = true
            scope.launch {
                try {
                    withContext(Dispatchers.IO) { session(manager); backend(); verifyTarget(entry.packageName) }
                    ConfigRepository.requestScope(entry.packageName, object : XposedService.OnScopeEventListener {
                        override fun onScopeRequestApproved(approved: List<String>) {
                            runOnUiThread {
                                if (!isDestroyed && target?.packageName == entry.packageName) {
                                    inScope = approved.contains(entry.packageName)
                                    status = getString(if (inScope) R.string.extension_yparam_scope_yes else R.string.extension_yparam_scope_no)
                                }
                            }
                        }
                        override fun onScopeRequestFailed(message: String) {
                            runOnUiThread { if (!isDestroyed) status = message.orEmpty().take(160) }
                        }
                    })
                } catch (t: CancellationException) { throw t }
                catch (t: Exception) { fail(t) }
                finally { busy = false }
            }
        }

        YDashboardScaffold(title = "YParam") { padding ->
            YPageList(padding = padding) {
                item {
                    YSecondaryButton(stringResource(R.string.home_back), enabled = !busy, onClick = {
                        if (target == null) finish() else { target = null; status = "" }
                    })
                    if (status.isNotBlank()) YUiText(status)
                }
                val entry = target
                if (entry == null) {
                    item {
                        YSection(title = stringResource(R.string.extension_yparam_apps)) {
                            if (!hostEnabled) {
                                YPrimaryButton(stringResource(R.string.extension_yparam_enable_host), enabled = !busy && fields.isNotEmpty(), onClick = {
                                    busy = true
                                    scope.launch {
                                        try {
                                            hostEnabled = withContext(Dispatchers.IO) {
                                                session(manager)
                                                val spec = FeatureRegistry.find("yparam") ?: error("YParam adapter missing")
                                                val states = FeatureStateStore(this@YParamExtensionEditorActivity)
                                                states.setEnabled(spec, true)
                                                states.isEnabled(spec)
                                            }
                                            check(hostEnabled) { "Host runtime enable failed" }
                                        } catch (t: CancellationException) { throw t }
                                        catch (t: Exception) { fail(t) }
                                        finally { busy = false }
                                    }
                                })
                            }
                            YTextField(query, { query = it }, stringResource(R.string.extension_yparam_search))
                            YSwitchItem(title = stringResource(R.string.extension_yparam_system), checked = includeSystem, onCheckedChange = { includeSystem = it })
                            YSwitchItem(title = stringResource(R.string.extension_yparam_configured), checked = onlyConfigured, onCheckedChange = { onlyConfigured = it })
                        }
                    }
                    val filtered = apps.filter {
                        (includeSystem || !it.system) && (!onlyConfigured || it.packageName in configured) &&
                            (it.label.contains(query, true) || it.packageName.contains(query, true))
                    }
                    items(filtered.size, key = { filtered[it].packageName }) { index ->
                        val app = filtered[index]
                        YSection(title = app.label, subtitle = app.packageName) {
                            YSecondaryButton(stringResource(R.string.extension_yparam_edit), enabled = !busy && hostEnabled && fields.isNotEmpty(), onClick = { select(app) })
                        }
                    }
                } else {
                    item {
                        YSection(title = entry.label, subtitle = entry.packageName) {
                            YUiText(stringResource(if (inScope) R.string.extension_yparam_scope_yes else R.string.extension_yparam_scope_no))
                            YSecondaryButton(stringResource(R.string.extension_yparam_scope), enabled = !busy, onClick = { requestScope() })
                            YPrimaryButton(stringResource(R.string.extension_yparam_save), enabled = !busy, onClick = { save(false) })
                            YSecondaryButton(stringResource(R.string.extension_yparam_clear), enabled = !busy, onClick = { save(true) })
                            YSecondaryButton(stringResource(R.string.extension_yparam_tablet), enabled = !busy, onClick = { form = form + Contract.preset("tablet") })
                            YSecondaryButton(stringResource(R.string.extension_yparam_compact), enabled = !busy, onClick = { form = form + Contract.preset("compact") })
                            YSecondaryButton(stringResource(R.string.extension_yparam_uk), enabled = !busy, onClick = { form = form + Contract.preset("uk") })
                            if (baseline.isNotBlank()) YUiText(stringResource(R.string.extension_yparam_baseline, baseline))
                        }
                    }
                    items(fields.size, key = { fields[it].key }) { index ->
                        val field = fields[index]
                        YTextField(form[field.key].orEmpty(), { form = form + (field.key to it) },
                            field.label, supportingText = field.hint.ifBlank { stringResource(R.string.extension_yparam_default) }, enabled = !busy)
                    }
                }
            }
        }
    }
}
