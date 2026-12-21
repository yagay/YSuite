package com.yagay.ysuite.plugins

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.view.WindowInsets
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Toast
import android.text.Editable
import android.text.TextWatcher
import com.yagay.common.CommonDiagnosticPanel
import com.yagay.common.sdk.YCommonAndroid
import com.yagay.common.sdk.plugin.YPluginRegistry
import com.yagay.common.sdk.plugin.YPluginProtocol
import com.yagay.xhongguo.ui.CommonUiComponents
import com.yagay.xhongguo.ui.SharedNavigation
import com.yagay.xhongguo.ui.UiTheme
import java.util.concurrent.Executors
import java.lang.ref.WeakReference
import org.json.JSONArray
import org.json.JSONObject

class PluginHostActivity : Activity() {
    private val worker = Executors.newFixedThreadPool(2)
    private lateinit var registry: YPluginRegistry
    private lateinit var theme: UiTheme
    private lateinit var ui: CommonUiComponents
    private lateinit var content: LinearLayout
    private lateinit var catalog: List<YPluginRegistry.Candidate>
    private var plugins = emptyList<YPluginRegistry.Plugin>()
    private var scanRunning = false
    private var statusRunning = false
    private var exporting = false
    private var page = 0
    private var query = ""
    private val observations = mutableMapOf<String,YPluginProtocol.Status>()
    private val prefs get() = getSharedPreferences("plugin_host_ui",MODE_PRIVATE)
    private val live get() = !isDestroyed && !isFinishing

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        page = state?.getInt("page")?.coerceIn(0,3) ?: 0
        query = state?.getString("query") ?: ""
        registry = YPluginRegistry(applicationContext)
        theme = UiTheme(this,prefs)
        ui = CommonUiComponents(theme)
        theme.window(window)
        catalog = runCatching {
            val data = JSONArray(assets.open("plugins.json").bufferedReader().use { it.readText() })
            (0 until data.length()).map { i ->
                val row = data.getJSONObject(i)
                YPluginRegistry.Candidate(row.getString("id"),row.getString("label"),row.getString("packageName"),row.getString("repository"))
            }
        }.getOrElse { emptyList() }
        val root = theme.column().apply { setBackgroundColor(theme.page) }
        root.setOnApplyWindowInsetsListener { v, insets ->
            val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            v.setPadding(bars.left,bars.top,bars.right,bars.bottom)
            insets
        }
        root.addView(ui.toolbar("YSuite",null,null))
        val scroll = ScrollView(this).apply { isFillViewport = true }
        content = theme.column().apply {
            setPadding(theme.dp(theme.pagePadding),theme.dp(6),theme.dp(theme.pagePadding),theme.dp(10))
        }
        scroll.addView(content)
        root.addView(scroll,LinearLayout.LayoutParams(-1,0,1f))
        val ids = intArrayOf(100,101,102,103)
        val nav = SharedNavigation.create(this,theme,ids,
            intArrayOf(android.R.drawable.ic_menu_view,android.R.drawable.ic_menu_manage,android.R.drawable.ic_menu_info_details,android.R.drawable.ic_menu_preferences),
            arrayOf("首页","插件","诊断","设置")) { next -> page = next; render() }
        root.addView(nav,LinearLayout.LayoutParams(-1,-2))
        setContentView(root)
        SharedNavigation.render(nav,theme,ids[page])
        render()
    }

    override fun onResume() { super.onResume(); refresh() }
    override fun onSaveInstanceState(outState: Bundle) {
        outState.putInt("page",page); outState.putString("query",query)
        super.onSaveInstanceState(outState)
    }
    override fun onDestroy() { worker.shutdownNow(); super.onDestroy() }

    private fun refresh() {
        if (scanRunning || !live) return
        scanRunning = true
        val ref = WeakReference(this)
        val reader = registry
        val known = catalog
        worker.execute {
            val result = runCatching { reader.discover(known) }
            val activity = ref.get() ?: return@execute
            activity.runOnUiThread {
                if (!activity.live) return@runOnUiThread
                activity.scanRunning = false
                result.onSuccess { next ->
                    val old = activity.plugins.associateBy { it.candidate().packageName() }
                    next.forEach { plugin ->
                        val previous = old[plugin.candidate().packageName()]
                        if (!plugin.installed() || previous?.versionCode()!=plugin.versionCode())
                            activity.observations.remove(plugin.candidate().packageName())
                    }
                    activity.plugins = next
                    activity.render()
                }.onFailure { activity.toast("插件清单读取失败：${it.javaClass.simpleName}") }
            }
        }
    }

    private fun render() {
        content.removeAllViews()
        when(page) {
            0 -> {
                content.addView(theme.sectionTitle("我的插件"))
                content.addView(theme.pageSummary("已安装 ${plugins.count { it.installed() }} 个 · Hook 独立运行"))
                if (plugins.none { it.installed() }) content.addView(theme.pageSummary(if(scanRunning) "正在检查…" else "尚未发现已安装的插件。请在插件页安装或打开原有 APK。"))
                plugins.filter { it.installed() }.forEach { row(content,it,false) }
            }
            1 -> {
                content.addView(theme.sectionTitle("插件管理"))
                val search = EditText(this).apply {
                    hint = "搜索插件"; isSingleLine = true
                    setTextColor(theme.text); setHintTextColor(theme.secondary); setText(query)
                }
                content.addView(search)
                val list = theme.column()
                content.addView(list)
                fun filter() {
                    list.removeAllViews()
                    plugins.filter { query.isBlank() || it.candidate().label().contains(query,true) ||
                        it.candidate().packageName().contains(query,true) }.forEach { row(list,it,true) }
                }
                search.addTextChangedListener(object:TextWatcher {
                    override fun beforeTextChanged(s:CharSequence?,start:Int,count:Int,after:Int) {}
                    override fun onTextChanged(s:CharSequence?,start:Int,before:Int,count:Int) { query = s?.toString().orEmpty(); filter() }
                    override fun afterTextChanged(s:Editable?) {}
                })
                filter()
            }
            2 -> {
                content.addView(theme.sectionTitle("诊断中心"))
                val summary = ui.card(content)
                val diagnostics = runCatching { YCommonAndroid.get().diagnostics() }.getOrNull()
                summary.addView(theme.pageSummary("宿主 SDK: ${diagnostics?.state() ?: "未知"} · 插件状态是上次实际观察，不代表当前 Hook 存活"))
                summary.addView(ui.actionRow("刷新插件清单","不会启动任何插件","refresh",click={refresh()}))
                summary.addView(ui.actionRow("导出宿主诊断","仅宿主日志和插件清单；原始插件日志由各 APK 自己导出","download",click={startActivityForResult(CommonDiagnosticPanel.createExportIntent(),42)}))
                plugins.filter { it.installed() }.forEach { plugin ->
                    val card = ui.card(content)
                    val status = observations[plugin.candidate().packageName()]
                    val text = if(status == null || status.runtime()==YPluginProtocol.Runtime.UNKNOWN)
                        "Hook 状态未知" else "${status.runtime()} · 注册 ${status.registeredHooks()} · 已观察 ${status.observedHooks()} · 异常 ${status.errors()} · 观察时间 ${java.util.Date(status.observedAtMillis())}"
                    card.addView(ui.actionRow(plugin.candidate().label(),text,"status"))
                    if(plugin.sameSigner() && plugin.support()==YPluginProtocol.Support.COMPATIBLE)
                        card.addView(ui.actionRow("读取插件状态","显式查询，可能启动目标 Application","refresh",click={probe(plugin)}))
                    else card.addView(theme.pageSummary("尚未提供同签名状态协议；请在插件自身界面检查。"))
                }
            }
            3 -> {
                content.addView(theme.sectionTitle("全局设置"))
                val card = ui.card(content)
                card.addView(ui.actionRow("外观","跟随系统、浅色、深色、纯黑","tune",click={
                    AlertDialog.Builder(this).setTitle("外观").setSingleChoiceItems(
                        arrayOf("跟随系统","浅色","深色","纯黑"),prefs.getInt("ui_theme",0).coerceIn(0,3)
                    ) { dialog, which -> prefs.edit().putInt("ui_theme",which).apply(); dialog.dismiss(); recreate() }.show()
                }))
                card.addView(ui.actionRow("安装及更新","打开 YSuite 项目发布页，安装由 Android 系统确认","download",click={release("YSuite")}))
                card.addView(ui.actionRow("宿主应用信息","Android 官方应用设置","settings",click={details(packageName)}))
                content.addView(theme.pageSummary("插件保留原包名及独立权限。当前预览版与旧集成版共存，不会自动迁移旧应用内部数据、启停 Hook 或授予系统权限。"))
            }
        }
    }

    private fun row(parent:LinearLayout,plugin:YPluginRegistry.Plugin,manage:Boolean) {
        val c = plugin.candidate()
        val card = ui.card(parent)
        val status = if(!plugin.installed()) "未安装／不可见" else
            "${plugin.version()} · ${if(plugin.support()==YPluginProtocol.Support.COMPATIBLE) "插件协议 v1" else "传统 APK"}"
        card.addView(ui.actionRow(c.label(),status,"apps",click={
            if(plugin.installed()) open(plugin)
            else if(c.repository().isNotBlank()) release(c.repository())
        }))
        if(manage && plugin.installed()) {
            card.addView(ui.actionRow("应用管理",c.packageName(),"settings",click={details(c.packageName())}))
            if(c.repository().isNotBlank()) card.addView(ui.actionRow("检查更新","打开项目发布页","download",click={release(c.repository())}))
        }
    }

    private fun open(plugin:YPluginRegistry.Plugin) {
        runCatching { startActivity(registry.openIntent(plugin)) }.onFailure { toast("插件没有可打开的入口，请在应用管理中检查。") }
    }
    private fun details(pkg:String) {
        runCatching { startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.parse("package:$pkg"))) }
            .onFailure { toast("无法打开系统应用设置") }
    }
    private fun release(repo:String) {
        if(!repo.matches(Regex("[A-Za-z0-9_.-]{1,100}"))) return
        runCatching { startActivity(Intent(Intent.ACTION_VIEW,Uri.parse("https://github.com/yagay/$repo/releases"))) }
            .onFailure { toast("无法打开发布页") }
    }
    private fun toast(message:String)=Toast.makeText(this,message,Toast.LENGTH_SHORT).show()

    private fun probe(plugin:YPluginRegistry.Plugin) {
        if(statusRunning) { toast("已有状态读取在进行中"); return }
        statusRunning = true
        val reader = registry
        val ref = WeakReference(this)
        worker.execute {
            val result = runCatching { reader.readStatus(plugin) }.getOrDefault(YPluginProtocol.Status.unknown())
            val activity = ref.get() ?: return@execute
            activity.runOnUiThread {
                if (!activity.live) return@runOnUiThread
                activity.statusRunning = false
                activity.observations[plugin.candidate().packageName()] = result
                activity.render()
            }
        }
    }

    @Deprecated("SAF result")
    override fun onActivityResult(requestCode:Int,resultCode:Int,data:Intent?) {
        super.onActivityResult(requestCode,resultCode,data)
        val destination = data?.data ?: return
        if(requestCode!=42 || resultCode!=RESULT_OK || exporting) return
        exporting = true
        val snapshot = plugins.toList()
        val status = observations.toMap()
        val app = applicationContext
        val ref = WeakReference(this)
        worker.execute {
            val result = runCatching {
                val json = JSONArray()
                snapshot.forEach { p ->
                    val s = status[p.candidate().packageName()]
                    json.put(JSONObject().put("package",p.candidate().packageName()).put("installed",p.installed())
                        .put("version",p.version()).put("protocol",p.support().name).put("sameSigner",p.sameSigner())
                        .put("runtime",s?.runtime()?.name ?: "UNKNOWN").put("observedAt",s?.observedAtMillis() ?: 0))
                }
                CommonDiagnosticPanel.writeExport(app,destination) {
                    val sdk = YCommonAndroid.get()
                    sdk.flushLogs(1000)
                    val files = linkedMapOf("plugins.json" to json.toString(2),"host.txt" to sdk.diagnostics().toString())
                    files.putAll(sdk.collectLogTails())
                    files
                }
            }
            val activity = ref.get() ?: return@execute
            activity.runOnUiThread {
                if(!activity.live) return@runOnUiThread
                activity.exporting = false
                activity.toast(if(result.isSuccess) "诊断已导出" else "诊断导出失败")
            }
        }
    }
}
