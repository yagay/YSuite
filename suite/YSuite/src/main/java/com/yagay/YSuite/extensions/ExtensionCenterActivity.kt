package com.yagay.YSuite.extensions

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.*
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.yagay.YSuite.R
import com.yagay.suite.api.extensions.SuiteExtensionProtocol as Protocol
import com.yagay.suite.api.extensions.YParamExtensionContract as YParam
import com.yagay.suite.core.SuiteLog
import com.yagay.yui.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The only UI for independent extensions; none of their Activities are launched. */
class ExtensionCenterActivity : YComposeActivity() {
    @Composable
    override fun YContent() {
        val manager = remember { ExtensionManager(applicationContext) }
        val scope = rememberCoroutineScope()
        var installed by remember { mutableStateOf(emptyList<ExtensionInfo>()) }
        var selected by remember { mutableStateOf<ExtensionInfo?>(null) }
        var page by remember { mutableStateOf<ExtensionPage?>(null) }
        var staged by remember { mutableStateOf<StagedExtension?>(null) }
        var status by remember { mutableStateOf<String?>(null) }
        var revision by remember { mutableIntStateOf(0) }
        var busy by remember { mutableStateOf(false) }

        BackHandler(enabled = page != null) { page = null; selected = null }

        fun refresh() {
            revision++
            page = null
            selected = null
        }
        fun failure(error: Throwable) {
            SuiteLog.e(this, "ysuite", "Independent extension operation failed", error)
            status = getString(R.string.extension_operation_failed, error.message?.take(160) ?: error.javaClass.simpleName)
        }
        fun launchAction(action: () -> Unit) { runCatching(action).onFailure { failure(it) } }

        val systemAction = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
            staged?.apk?.delete()
            staged = null
            refresh()
        }
        val allowSources = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
            // User must explicitly click Install again after granting this system setting.
        }
        val chooseApk = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null && !busy) {
                busy = true
                scope.launch {
                    try {
                        staged?.apk?.delete()
                        staged = null
                        status = null
                        staged = withContext(Dispatchers.IO) { manager.stage(uri) }
                    } catch (error: CancellationException) { throw error }
                    catch (error: Exception) { failure(error) }
                    finally { busy = false }
                }
            }
        }
        LifecycleResumeEffect(Unit) {
            refresh()
            onPauseOrDispose { }
        }
        // Runtime scan also handles reinstall, uninstallation and signer change.
        val context = this
        DisposableEffect(Unit) {
            val receiver = object : android.content.BroadcastReceiver() {
                override fun onReceive(c: android.content.Context?, intent: Intent?) { refresh() }
            }
            val filter = android.content.IntentFilter().apply {
                addAction(Intent.ACTION_PACKAGE_ADDED)
                addAction(Intent.ACTION_PACKAGE_REMOVED)
                addAction(Intent.ACTION_PACKAGE_REPLACED)
                addDataScheme("package")
            }
            androidx.core.content.ContextCompat.registerReceiver(context, receiver, filter, androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED)
            onDispose { context.unregisterReceiver(receiver) }
        }
        LaunchedEffect(revision) {
            try {
                installed = withContext(Dispatchers.IO) { manager.scan() }
            } catch (error: CancellationException) { throw error }
            catch (error: Exception) { installed = emptyList(); failure(error) }
        }
        fun open(plugin: ExtensionInfo) {
            if (busy) return
            busy = true
            val openingRevision = revision
            scope.launch {
                try {
                    val current = withContext(Dispatchers.IO) {
                        manager.scan().singleOrNull { it.service == plugin.service && it.enabled }
                    } ?: error("Extension disabled or no longer installed")
                    val remote = ExtensionPageClient.fetch(applicationContext, current)
                    if (openingRevision == revision && withContext(Dispatchers.IO) {
                            manager.scan().any { it.service == current.service && it.enabled && it.uid == current.uid && it.installEpoch == current.installEpoch && it.versionCode == current.versionCode }
                        }) {
                        selected = current
                        page = remote
                    }
                } catch (error: CancellationException) { throw error }
                catch (error: Exception) { failure(error) }
                finally { busy = false }
            }
        }

        YDashboardScaffold(title = stringResource(R.string.extension_center_title)) { padding ->
            YPageList(padding = padding) {
                item {
                    YSecondaryButton(stringResource(R.string.home_back), onClick = {
                        if (page != null) { page = null; selected = null } else finish()
                    })
                }
                if (status != null) item { YUiText(status.orEmpty()) }
                val remote = page
                val plugin = selected
                if (remote != null && plugin != null) {
                    item {
                        YSection(title = remote.title, subtitle = plugin.label) {
                            YUiText(remote.body)
                            if (remote.hostAction == YParam.ACTION && plugin.id == YParam.ID && plugin.packageName == YParam.PACKAGE) {
                                YPrimaryButton(stringResource(R.string.extension_yparam_edit), enabled = !busy, onClick = {
                                    startActivity(Intent(this@ExtensionCenterActivity, YParamExtensionEditorActivity::class.java)
                                        .putExtra("epoch", plugin.installEpoch).putExtra("version", plugin.versionCode))
                                })
                            }
                            if (remote.hostAction == Protocol.ACTION_EXPORT_DIAGNOSTICS) {
                                YPrimaryButton(stringResource(R.string.export_full_diagnostic), enabled = !busy, onClick = {
                                    // Known host action only. No arbitrary command, parameters or privileges.
                                    busy = true
                                    scope.launch {
                                        try {
                                            val path = withContext(Dispatchers.IO) {
                                                check(manager.scan().any { it.service == plugin.service && it.enabled && it.installEpoch == plugin.installEpoch && it.versionCode == plugin.versionCode })
                                                SuiteLog.export(this@ExtensionCenterActivity, null, "Independent extension: " + plugin.id)
                                            }
                                            status = getString(R.string.diagnostic_saved, plugin.label, path)
                                        } catch (error: CancellationException) { throw error }
                                        catch (error: Exception) { failure(error) }
                                        finally { busy = false }
                                    }
                                })
                            }
                        }
                    }
                } else {
                    item {
                        YSection(title = stringResource(R.string.extension_install_title),
                            subtitle = stringResource(R.string.extension_install_summary)) {
                            YPrimaryButton(stringResource(R.string.extension_choose_apk), enabled = !busy,
                                onClick = { chooseApk.launch(arrayOf("application/vnd.android.package-archive", "application/octet-stream")) })
                            YSecondaryButton(stringResource(R.string.extension_refresh), enabled = !busy, onClick = { refresh() })
                        }
                    }
                    staged?.let { candidate ->
                        item {
                            YSection(title = candidate.id, subtitle = candidate.packageName + " · " + candidate.version) {
                                YPrimaryButton(stringResource(R.string.extension_confirm_install), enabled = !busy, onClick = {
                                    if (!packageManager.canRequestPackageInstalls()) {
                                        launchAction { allowSources.launch(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + packageName))) }
                                    } else {
                                        launchAction { systemAction.launch(manager.installIntent(candidate)) }
                                    }
                                })
                                YSecondaryButton(stringResource(android.R.string.cancel), onClick = {
                                    candidate.apk.delete(); staged = null
                                })
                            }
                        }
                    }
                    if (installed.isEmpty()) item {
                        YUiText(stringResource(R.string.extension_none))
                    }
                    items(installed.size, key = { installed[it].packageName }) { index ->
                        val item = installed[index]
                        YSection(title = item.label, subtitle = item.packageName + " · " + item.version) {
                            YSwitchItem(title = stringResource(R.string.enable_feature),
                                checked = item.enabled, enabled = !busy, onCheckedChange = { next ->
                                    if (!busy) {
                                        busy = true
                                        scope.launch {
                                            try { withContext(Dispatchers.IO) { manager.setEnabled(item, next) }; refresh() }
                                            catch (error: CancellationException) { throw error }
                                            catch (error: Exception) { failure(error) }
                                            finally { busy = false }
                                        }
                                    }
                                })
                            YPrimaryButton(stringResource(R.string.open_feature), enabled = item.enabled && !busy,
                                onClick = { open(item) })
                            YSecondaryButton(stringResource(R.string.extension_uninstall), enabled = !busy, onClick = {
                                busy = true
                                scope.launch {
                                    try {
                                        val intent = withContext(Dispatchers.IO) { manager.uninstallIntent(item) }
                                        systemAction.launch(intent)
                                    } catch (error: CancellationException) { throw error }
                                    catch (error: Exception) { failure(error) }
                                    finally { busy = false }
                                }
                            })
                        }
                    }
                }
            }
        }
    }
}
