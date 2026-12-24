package com.yagay.ydownload

import com.yagay.common.sdk.plugin.YManagedPage
import com.yagay.common.sdk.plugin.YManagedPageProvider
import com.yagay.ysuite.feature.ydownload.YDownloadSettingsRepository
import com.yagay.ysuite.feature.ydownload.YDownloadRepository
import android.text.format.Formatter
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout

open class DownloadManagedPageProvider : YManagedPageProvider() {
    private val settings by lazy { YDownloadSettingsRepository(requireNotNull(context)) }

    private val repository by lazy { YDownloadRepository(requireNotNull(context)) }

    override fun acceptsManager(packageName: String) = when (context?.packageName) {
        "com.yagay.ydownload.hostedtest" -> packageName == "com.yagay.YSuite.capabilitypilot"
        "com.yagay.ydownload" -> packageName == "com.yagay.YSuite.plugins"
        else -> false
    }

    override fun readPage(page: String): YManagedPage? {
        if (page != "settings") return queuePage(page)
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

    private fun queuePage(page: String): YManagedPage? {
        val n = Regex("queue\\.p([0-9]{1,2})").matchEntire(page)?.groupValues?.get(1)?.toIntOrNull() ?: return null
        val c = context ?: return null
        val zh = c.resources.configuration.locales[0].language == "zh"
        val data = runBlocking { withTimeout(1500) { repository.readManagedQueuePage(n) } }
        fun safeText(value: String) = value.asSequence()
            .filterNot { it.isISOControl() || Character.getType(it) == Character.FORMAT.toInt() }
            .take(150).joinToString("").trim()
        val rows = data.rows.mapIndexed { i, row ->
            val name = safeText(row.fileName).ifEmpty { if (zh) "下载任务" else "Download" }
            val done = Formatter.formatShortFileSize(c, row.bytes)
            val total = if (row.total > 0) " / ${Formatter.formatShortFileSize(c, row.total)}" else ""
            val state = when (row.state.lowercase()) {
                "downloading", "running" -> if (zh) "下载中" else "Downloading"
                "queued", "pending" -> if (zh) "排队中" else "Queued"
                "connecting" -> if (zh) "连接中" else "Connecting"
                "scheduled" -> if (zh) "已计划" else "Scheduled"
                "cancelled" -> if (zh) "已取消" else "Cancelled"
                "paused" -> if (zh) "已暂停" else "Paused"
                "completed", "success" -> if (zh) "已完成" else "Completed"
                "failed", "error" -> if (zh) "失败" else "Failed"
                else -> if (zh) "其他状态" else "Other status"
            }
            YManagedPage.Field("row.n$i", name, "$state · $done$total", emptyList())
        }.toMutableList()
        if (rows.isEmpty()) rows.add(YManagedPage.Field("empty", if (zh) "此页没有下载任务" else "No downloads on this page", "", emptyList()))
        if (data.more) rows.add(YManagedPage.Field("more", if (zh) "还有更多任务" else "More downloads", "", emptyList()))
        return YManagedPage(page, if (zh) "下载队列 · 第 ${n + 1} 页" else "Download queue · Page ${n + 1}", rows)
    }

    override fun writeChoice(page: String, field: String, expected: String, value: String): Boolean =
        page == "settings" && runBlocking { withTimeout(1500) { settings.compareAndSetManagedChoice(field, expected, value) } }
}
