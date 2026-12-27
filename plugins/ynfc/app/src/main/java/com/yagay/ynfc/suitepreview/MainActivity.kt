package com.yagay.ynfc.suitepreview

import android.app.Activity
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.yagay.ysuite.embedded.TrustedEmbeddedPluginActivity
import com.yagay.suite.capability.SuiteCapability
import com.yagay.yui.YDashboardScaffold
import com.yagay.yui.YPageList
import com.yagay.yui.YPrimaryButton
import com.yagay.yui.YSection
import com.yagay.yui.YStatusLine
import com.yagay.yui.YStatusTone

class MainActivity : TrustedEmbeddedPluginActivity() {
    @Composable
    override fun PluginContent() {
        var result by remember { mutableStateOf<List<String>>(emptyList()) }
        var ndefCount by remember { mutableStateOf<Int?>(null) }
        var status by remember { mutableStateOf("尚未读取") }
        val scan = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { reply ->
            val data = reply.data
            if (reply.resultCode == Activity.RESULT_OK && data != null) {
                result = data.getStringArrayListExtra(SuiteCapability.NFC_TECHNOLOGIES).orEmpty()
                ndefCount = data.getIntExtra(SuiteCapability.NFC_NDEF_COUNT, -1).takeIf { it >= 0 }
                status = "读取完成"
            } else {
                status = "未读取"
            }
        }
        YDashboardScaffold(title = "YNFC") { padding ->
            YPageList(padding) {
                item {
                    YSection("前台读卡") {
                        YStatusLine("状态", status, YStatusTone.Neutral)
                        YPrimaryButton(text = "通过 YSuite 扫描", onClick = {
                            result = emptyList()
                            ndefCount = null
                            runCatching {
                                scan.launch(Intent(SuiteCapability.NFC_SCAN.action).setClassName(
                                    SuiteCapability.HOST_PACKAGE,
                                    SuiteCapability.ENTRY_CLASS,
                                ))
                            }.onFailure { status = "YSuite 未提供 NFC 读卡" }
                        })
                    }
                }
                if (result.isNotEmpty() || ndefCount != null) item {
                    YSection("读取结果") {
                        YStatusLine("卡片类型", result.joinToString(" / "), YStatusTone.Neutral)
                        YStatusLine("NDEF 记录数", ndefCount?.toString() ?: "不可用", YStatusTone.Neutral)
                    }
                }
            }
        }
    }
}
