package com.yagay.ysuite.feature.ynfc

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.Uri
import android.nfc.NfcAdapter
import android.os.Build
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.yagay.YNFC.nfc.foreground.ForegroundNfcReader
import com.yagay.ysuite.feature.ynfc.foreground.R
import com.yagay.yui.YDashboardScaffold
import com.yagay.yui.YPageList
import com.yagay.yui.YPrimaryButton
import com.yagay.yui.YSecondaryButton
import com.yagay.yui.YSection
import com.yagay.yui.YStatusLine
import com.yagay.yui.YStatusTone
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * YNFC's one-tag reader workflow with the original reader-mode transport and
 * shared YUI components. Only observations safe enough to export enter this UI.
 */
@Composable
fun YnfcForegroundScreen(activity: ComponentActivity, active: () -> Boolean, onClose: () -> Unit) {
    val transport = remember(activity) { ForegroundNfcReader(activity) }
    val isActive by rememberUpdatedState(active)
    val permission = activity.checkSelfPermission(Manifest.permission.NFC) == PackageManager.PERMISSION_GRANTED
    var resumed by remember { mutableStateOf(false) }
    var enabled by remember(transport) { mutableStateOf(transport.enabled) }
    var reading by remember { mutableStateOf(false) }
    var observed by remember { mutableStateOf<ForegroundNfcReader.Observation?>(null) }
    var detections by remember { mutableStateOf(0) }
    var notice by remember { mutableStateOf<Int?>(null) }
    var exporting by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    fun stop() {
        transport.stop()
        reading = false
    }

    DisposableEffect(activity, transport) {
        val observer = LifecycleEventObserver { _, change ->
            when (change) {
                Lifecycle.Event.ON_RESUME -> {
                    resumed = true
                    enabled = transport.enabled
                    if (!isActive()) stop()
                }
                Lifecycle.Event.ON_PAUSE -> { resumed = false; stop() }
                else -> Unit
            }
        }
        val stateReceiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                enabled = transport.enabled
                if (!enabled || !isActive()) stop()
            }
        }
        val removalReceiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                if (!isActive()) { stop(); activity.finish() }
            }
        }
        @Suppress("DEPRECATION")
        fun register(receiver: BroadcastReceiver, filter: IntentFilter) = runCatching {
            if (Build.VERSION.SDK_INT >= 33) activity.registerReceiver(receiver, filter, Context.RECEIVER_EXPORTED)
            else activity.registerReceiver(receiver, filter)
        }.isSuccess
        val stateRegistered = register(stateReceiver, IntentFilter(NfcAdapter.ACTION_ADAPTER_STATE_CHANGED))
        val removalRegistered = register(removalReceiver, IntentFilter(Intent.ACTION_PACKAGE_REMOVED).apply {
            addDataScheme("package")
        })
        activity.lifecycle.addObserver(observer)
        onDispose {
            activity.lifecycle.removeObserver(observer)
            if (stateRegistered) activity.unregisterReceiver(stateReceiver)
            if (removalRegistered) activity.unregisterReceiver(removalReceiver)
            stop()
        }
    }

    fun scan() {
        enabled = transport.enabled
        if (!resumed || !permission || !enabled || !isActive()) return
        observed = null
        notice = null
        reading = transport.scan observedTag@{ value ->
            if (!isActive() || !resumed) { stop(); return@observedTag }
            // The original flow stops automatically once a single tag is read.
            stop()
            if (detections < Int.MAX_VALUE) detections++
            observed = value
        }.isSuccess
        if (!reading) notice = R.string.ynfc_foreground_read_failed
    }

    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri: Uri? ->
        if (uri == null || uri.scheme != "content" || !isActive()) return@rememberLauncherForActivityResult
        val sample = observed
        val text = buildString {
            appendLine("YNFC foreground diagnostics")
            appendLine("android_api=" + android.os.Build.VERSION.SDK_INT)
            appendLine("adapter_present=" + transport.supported)
            appendLine("adapter_enabled=" + transport.enabled)
            appendLine("suite_nfc_permission=" + permission)
            appendLine("detections=" + detections)
            appendLine("technologies=" + sample?.technologies?.joinToString(",").orEmpty())
            appendLine("ndef_record_count=" + (sample?.ndefRecords?.toString() ?: "unavailable"))
        }
        exporting = true
        scope.launch {
            val saved = withContext(Dispatchers.IO) {
                runCatching {
                    check(isActive())
                    val output = activity.contentResolver.openOutputStream(uri, "wt")
                        ?: error("Document unavailable")
                    output.bufferedWriter(Charsets.UTF_8).use { it.write(text) }
                }.isSuccess
            }
            exporting = false
            if (isActive()) notice = if (saved) R.string.ynfc_foreground_exported
                else R.string.ynfc_foreground_export_failed
        }
    }

    YDashboardScaffold(title = stringResource(R.string.ynfc_foreground_title), actions = {
        YSecondaryButton(text = stringResource(R.string.ynfc_foreground_back), onClick = onClose)
    }) { padding ->
        YPageList(padding) {
            item {
                YSection(stringResource(R.string.ynfc_foreground_status)) {
                    val state = when {
                        !transport.supported -> R.string.ynfc_foreground_unsupported
                        !permission -> R.string.ynfc_foreground_permission
                        !enabled -> R.string.ynfc_foreground_off
                        else -> R.string.ynfc_foreground_ready
                    }
                    YStatusLine(stringResource(R.string.ynfc_foreground_adapter), stringResource(state),
                        if (enabled && permission) YStatusTone.Good else YStatusTone.Warning)
                    if (transport.supported && permission && !enabled) {
                        YSecondaryButton(stringResource(R.string.ynfc_foreground_settings), onClick = {
                            if (!isActive()) return@YSecondaryButton
                            stop()
                            val opened = runCatching { activity.startActivity(Intent(Settings.ACTION_NFC_SETTINGS)) }.isSuccess ||
                                runCatching { activity.startActivity(Intent(Settings.ACTION_WIRELESS_SETTINGS)) }.isSuccess
                            if (!opened) notice = R.string.ynfc_foreground_settings_failed
                        }, modifier = Modifier.fillMaxWidth())
                    }
                }
            }
            item {
                YSection(title = stringResource(R.string.ynfc_foreground_reader),
                    subtitle = stringResource(if (reading) R.string.ynfc_foreground_scanning else R.string.ynfc_foreground_privacy)) {
                    if (reading) YSecondaryButton(stringResource(R.string.ynfc_foreground_stop), ::stop, Modifier.fillMaxWidth())
                    else YPrimaryButton(
                        text = stringResource(if (observed == null) R.string.ynfc_foreground_start else R.string.ynfc_foreground_again),
                        onClick = ::scan, modifier = Modifier.fillMaxWidth(),
                        enabled = transport.supported && permission && enabled && resumed
                    )
                    observed?.let { observation ->
                        YStatusLine(stringResource(R.string.ynfc_foreground_technologies),
                            observation.technologies.joinToString(", ").ifBlank { stringResource(R.string.ynfc_foreground_unknown) })
                        val ndefValue = when {
                            !observation.ndef -> stringResource(R.string.ynfc_foreground_no_ndef)
                            observation.ndefRecords == null -> stringResource(R.string.ynfc_foreground_ndef_unknown)
                            else -> stringResource(R.string.ynfc_foreground_record_count, observation.ndefRecords)
                        }
                        YStatusLine("NDEF", ndefValue)
                    }
                }
            }
            item {
                YSection(stringResource(R.string.ynfc_foreground_diagnostics)) {
                    YStatusLine(stringResource(R.string.ynfc_foreground_detections), detections.toString())
                    notice?.let { YStatusLine(stringResource(R.string.ynfc_foreground_status), stringResource(it)) }
                    if (detections > 0) YSecondaryButton(
                        text = stringResource(R.string.ynfc_foreground_clear),
                        onClick = {
                            if (isActive()) {
                                stop()
                                detections = 0
                                observed = null
                                notice = null
                            }
                        },
                    )
                    YSecondaryButton(
                        text = stringResource(R.string.ynfc_foreground_export),
                        onClick = {
                            if (!isActive()) return@YSecondaryButton
                            stop()
                            runCatching { export.launch("YNFC-foreground-diagnostics.txt") }
                                .onFailure { notice = R.string.ynfc_foreground_export_failed }
                        }, enabled = !exporting, modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
    }
}
