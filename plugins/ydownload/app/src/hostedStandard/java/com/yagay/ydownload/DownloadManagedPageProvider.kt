package com.yagay.ydownload

import com.yagay.common.sdk.plugin.YManagedPage
import com.yagay.common.sdk.plugin.YManagedPageProvider
import com.yagay.ysuite.feature.ydownload.YDownloadSettingsRepository
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout

class DownloadManagedPageProvider : YManagedPageProvider() {
    private val settings by lazy { YDownloadSettingsRepository(requireNotNull(context)) }

    override fun acceptsManager(packageName: String) = packageName == "com.yagay.YSuite.capabilitypilot"

    override fun readPage(page: String): YManagedPage? {
        if (page != "settings") return null
        val c = context ?: return null
        val zh = c.resources.configuration.locales[0].language == "zh"
        fun label(cn: String, en: String) = if (zh) cn else en
        val options = listOf(YManagedPage.Choice("off", label("关闭", "Off")), YManagedPage.Choice("on", label("开启", "On")))
        val labels = linkedMapOf(
            "wifi" to label("仅 Wi-Fi 下载", "Download over Wi-Fi only"),
            "retry" to label("失败后自动重试", "Retry failed downloads"),
            "resume" to label("网络恢复后继续", "Resume when network returns"),
            "notifications" to label("下载通知", "Download notifications"),
        )
        val data = runBlocking { withTimeout(1500) { settings.readManagedChoices() } }
        return YManagedPage("settings", label("下载设置", "Download settings"),
            labels.map { (id, title) -> YManagedPage.Field(id, title, data.getValue(id), options) })
    }

    override fun writeChoice(page: String, field: String, expected: String, value: String): Boolean =
        page == "settings" && runBlocking { withTimeout(1500) { settings.compareAndSetManagedChoice(field, expected, value) } }
}
