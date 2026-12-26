package com.yagay.YSuite

import android.content.Context
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.heightIn
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.yagay.suite.api.HostCapabilityRequestResult
import com.yagay.suite.api.HostCapabilityState
import com.yagay.suite.core.FeatureSpec
import com.yagay.suite.core.RootManager
import com.yagay.suite.core.SuiteCapability
import com.yagay.suite.core.SuiteHostPermissions
import com.yagay.yui.YDialogConfirmButton
import com.yagay.yui.YDialogDismissButton
import com.yagay.yui.YSecondaryButton
import com.yagay.yui.YStatusLine
import com.yagay.yui.YStatusTone
import com.yagay.yui.YUiAlertDialog
import com.yagay.yui.YUiText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal object SuitePluginPermissions {
    fun snapshot(context: Context, feature: FeatureSpec, root: Boolean?, xposed: Boolean):
        Map<SuiteCapability, HostCapabilityState> =
        feature.sharedCapabilities.associateWith { cap ->
            when (cap) {
                // Never open a Root shell from UI rendering or while checking whether to navigate.
                SuiteCapability.ROOT -> if (root == true) HostCapabilityState.GRANTED
                    else if (root == false) HostCapabilityState.NOT_GRANTED else HostCapabilityState.UNKNOWN
                SuiteCapability.LSPOSED -> if (xposed) HostCapabilityState.GRANTED else HostCapabilityState.UNKNOWN
                else -> SuiteHostPermissions.state(context, feature, cap)
            }
        }

    fun needsReview(context: Context, feature: FeatureSpec, root: Boolean?, xposed: Boolean): Boolean =
        snapshot(context, feature, root, xposed).values.any { it != HostCapabilityState.GRANTED }
}

@Composable
internal fun MainActivity.SuitePluginPermissionDialog(
    feature: FeatureSpec,
    label: String,
    rootAvailable: Boolean?,
    xposedConnected: Boolean,
    onDismiss: () -> Unit,
    onContinue: () -> Unit,
) {
    var revision by remember(feature.id) { mutableIntStateOf(0) }
    var working by remember(feature.id) { mutableStateOf(false) }
    var result by remember(feature.id) { mutableStateOf<HostCapabilityRequestResult?>(null) }
    val scope = rememberCoroutineScope()
    LifecycleResumeEffect(feature.id) {
        revision++
        onPauseOrDispose { }
    }
    val states = remember(feature.id, revision, rootAvailable, xposedConnected) {
        SuitePluginPermissions.snapshot(this, feature, rootAvailable, xposedConnected)
    }
    YUiAlertDialog(
        onDismissRequest = { if (!working) onDismiss() },
        title = { YUiText(stringResource(R.string.plugin_permissions_for, label)) },
        text = {
            Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                YUiText(stringResource(R.string.plugin_permissions_explanation))
                states.forEach { (cap, state) ->
                    val granted = state == HostCapabilityState.GRANTED
                    val title = localizedCapabilityName(cap)
                    YStatusLine(title, stringResource(when (state) {
                        HostCapabilityState.GRANTED -> R.string.status_authorized
                        HostCapabilityState.NOT_GRANTED -> R.string.status_not_authorized
                        HostCapabilityState.NOT_SUPPORTED -> R.string.status_not_available
                        else -> R.string.status_unknown
                    }), if (granted) YStatusTone.Good else YStatusTone.Warning)
                    if (!granted && state != HostCapabilityState.NOT_SUPPORTED) {
                        YSecondaryButton(
                            text = stringResource(R.string.plugin_permission_request, title),
                            enabled = !working,
                            onClick = {
                                working = true
                                scope.launch {
                                    try {
                                        result = if (cap == SuiteCapability.ROOT) {
                                            withContext(Dispatchers.IO) {
                                                RootManager.invalidate()
                                                SuiteHostPermissions.request(this@SuitePluginPermissionDialog, feature, cap)
                                            }
                                        } else {
                                            SuiteHostPermissions.request(this@SuitePluginPermissionDialog, feature, cap)
                                        }
                                        revision++
                                    } finally { working = false }
                                }
                            },
                        )
                    }
                }
                if (result == HostCapabilityRequestResult.MANUAL_ACTION_REQUIRED) {
                    YUiText(stringResource(R.string.plugin_permission_manual))
                } else if (result == HostCapabilityRequestResult.FAILED) {
                    YUiText(stringResource(R.string.plugin_permission_failed))
                }
            }
        },
        confirmButton = { YDialogConfirmButton(stringResource(R.string.plugin_permission_continue), onClick = { if (!working) onContinue() }) },
        dismissButton = { YDialogDismissButton(stringResource(android.R.string.cancel), onClick = { if (!working) onDismiss() }) },
    )
}
