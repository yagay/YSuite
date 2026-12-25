package com.yagay.ysuite.plugins

import android.app.Activity
import android.app.AlertDialog
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.yagay.common.sdk.plugin.YManagedPageWire.Snapshot
import com.yagay.common.sdk.plugin.YManagedPageWire
import com.yagay.xhongguo.ui.CommonManagedPageView
import com.yagay.xhongguo.ui.UiTheme
import java.util.concurrent.Executors

/** Internal manager screen: no foreign Activity, UI code, intent or privileged API is used. */
object ManagedPluginDialog {
    private val worker = Executors.newFixedThreadPool(2)

    @JvmStatic fun show(activity: Activity, pkg: String, label: String) = open(activity, pkg, label, false)

    @JvmStatic fun showDownloadQueue(activity: Activity, pkg: String, label: String) = open(activity, pkg, label, true)

    private fun open(activity: Activity, pkg: String, label: String, queue: Boolean) {
        val zh = activity.resources.configuration.locales[0].language == "zh"
        val unavailable = if (zh) "插件未授权、已更新或暂不可用。请返回后重试。" else
            "The extension is unauthorized, updated or unavailable. Go back and retry."
        val loading = if (zh) "正在读取插件页面…" else "Loading extension page…"
        val theme = UiTheme(activity, null)
        val body = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            val pad = theme.dp(16)
            setPadding(pad, pad, pad, pad)
        }
        val scroll = ScrollView(activity).apply { addView(body) }
        val builder = AlertDialog.Builder(activity).setTitle(label).setView(scroll)
            .setNegativeButton(android.R.string.cancel, null)
        if (!queue && pkg == "com.yagay.ydownload" &&
            SuiteManagedAccess.inspect(activity, pkg) == SuiteManagedAccess.State.READY) {
            builder.setNeutralButton(R.string.suite_managed_download_queue) { _, _ ->
                showDownloadQueue(activity, pkg, label)
            }
        }
        val dialog = builder.create()

        fun message(value: String) {
            body.removeAllViews()
            body.addView(TextView(activity).apply { text = value })
        }

        var queuePage = 0
        fun load(read: () -> Snapshot?) {
            message(loading)
            worker.execute {
                val snapshot = runCatching(read).getOrNull()
                activity.runOnUiThread {
                    if (!dialog.isShowing || activity.isFinishing || activity.isDestroyed) return@runOnUiThread
                    if (snapshot == null) { message(unavailable); return@runOnUiThread }
                    body.removeAllViews()
                    val data = snapshot.page()
                    dialog.setTitle(data.title())
                    if (queue) {
                        val controls = LinearLayout(activity)
                        body.addView(controls)
                        fun nav(title: String, enabled: Boolean, target: Int) {
                            controls.addView(android.widget.Button(activity).apply {
                                text = title
                                isEnabled = enabled
                                setOnClickListener {
                                    queuePage = target
                                    load { YManagedPageWire.fetch(activity, pkg, "queue.p$target") }
                                }
                            })
                        }
                        nav(if (zh) "上一页" else "Previous", queuePage > 0, queuePage - 1)
                        nav(if (zh) "刷新" else "Refresh", true, queuePage)
                        nav(if (zh) "下一页" else "Next",
                            data.fields().any { it.id() == "more" } && queuePage < 99, queuePage + 1)
                        scroll.scrollTo(0, 0)
                    }
                    CommonManagedPageView.render(body, theme, data.fields().filterNot { queue && it.id() == "more" }.map { field ->
                        CommonManagedPageView.Row(field.id(), field.label(), field.value(),
                            field.choices().map { CommonManagedPageView.Choice(it.id(), it.label()) })
                    }) { id, choice -> load { YManagedPageWire.edit(activity, pkg, snapshot, id, choice) } }
                }
            }
        }
        dialog.show()
        load { YManagedPageWire.fetch(activity, pkg, if (queue) "queue.p0" else "settings") }
    }
}
