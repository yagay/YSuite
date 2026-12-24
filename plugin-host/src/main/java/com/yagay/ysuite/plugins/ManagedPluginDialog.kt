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

    @JvmStatic fun show(activity: Activity, pkg: String, label: String) {
        val zh = activity.resources.configuration.locales[0].language == "zh"
        val unavailable = if (zh) "插件未授权、已更新或暂不可用。请返回后重试。" else
            "The extension is unauthorized, updated or unavailable. Go back and retry."
        val loading = if (zh) "正在读取插件设置…" else "Loading extension settings…"
        val theme = UiTheme(activity, null)
        val body = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            val pad = theme.dp(16)
            setPadding(pad, pad, pad, pad)
        }
        val scroll = ScrollView(activity).apply { addView(body) }
        val dialog = AlertDialog.Builder(activity).setTitle(label).setView(scroll)
            .setNegativeButton(android.R.string.cancel, null).create()

        fun message(value: String) {
            body.removeAllViews()
            body.addView(TextView(activity).apply { text = value })
        }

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
                    CommonManagedPageView.render(body, theme, data.fields().map { field ->
                        CommonManagedPageView.Row(field.id(), field.label(), field.value(),
                            field.choices().map { CommonManagedPageView.Choice(it.id(), it.label()) })
                    }) { id, choice -> load { YManagedPageWire.edit(activity, pkg, snapshot, id, choice) } }
                }
            }
        }
        dialog.show()
        load { YManagedPageWire.fetch(activity, pkg, "settings") }
    }
}
