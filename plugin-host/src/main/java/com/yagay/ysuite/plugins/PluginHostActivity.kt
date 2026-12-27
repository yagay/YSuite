package com.yagay.ysuite.plugins

import android.app.Activity
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.app.AlertDialog
import android.content.Intent
import android.content.Context
import android.content.BroadcastReceiver
import android.content.IntentFilter
import androidx.core.content.ContextCompat
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.View
import com.yagay.common.sdk.window.YWindowInsets
import android.widget.Button
import android.widget.EditText
import android.widget.ImageView
import android.widget.Space
import android.widget.TextView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.CheckBox
import android.widget.Toast
import android.text.Editable
import android.text.TextWatcher
import com.yagay.common.CommonDiagnosticPanel
import com.yagay.common.sdk.YCommonAndroid
import com.yagay.common.sdk.device.YDeviceCompat
import com.yagay.common.sdk.diagnostic.YDiagnosticSnapshot
import com.yagay.common.sdk.locale.YLocaleManager
import com.yagay.common.sdk.locale.YLocalePolicy
import com.yagay.common.sdk.locale.YLocaleBridge
import com.yagay.common.sdk.locale.YLocaleFormatter
import com.yagay.common.core.R as CommonR
import java.util.Locale
import java.util.TimeZone
import com.yagay.common.sdk.plugin.YManagedPageWire
import com.yagay.common.sdk.plugin.YPluginRegistry
import com.yagay.common.sdk.plugin.YPluginProtocol
import com.yagay.common.sdk.plugin.YPluginPlan
import com.yagay.common.sdk.plugin.YProcessStatusJournal
import com.yagay.common.services.YUpdatePolicy
import com.yagay.xhongguo.ui.CommonUiComponents
import com.yagay.xhongguo.ui.SharedNavigation
import com.yagay.xhongguo.ui.UiTheme
import java.util.concurrent.Executors
import java.lang.ref.WeakReference
import org.json.JSONArray
import org.json.JSONObject
import com.yagay.ysuite.plugins.hub.HubPages
import com.yagay.ysuite.plugins.hub.HubRules
import com.yagay.ysuite.plugins.hub.HubProjectPlugin
import com.yagay.ysuite.plugins.hub.HubTarget
import com.yagay.ysuite.plugins.hub.HubStore
import com.yagay.common.sdk.plugin.YPluginLauncherIcons

class PluginHostActivity : Activity() {
    private val worker = Executors.newFixedThreadPool(2)
    private lateinit var registry: YPluginRegistry
    private lateinit var lifecycle: PluginLifecycle
    private var stagingPlugin = false
    private lateinit var theme: UiTheme
    private lateinit var ui: CommonUiComponents
    private lateinit var content: LinearLayout
    private var safeRoot: View? = null
    private var repositories = emptyMap<String,YPluginRegistry.Repository>()
    private var projectPlugins = emptyMap<String,HubProjectPlugin>()
    private var plan: YPluginPlan.Result? = null
    private val processObservations = mutableMapOf<String,YProcessStatusJournal.Summary>()
    private var updateRunning = false
    private data class Discovery(val plugins:List<YPluginRegistry.Plugin>,val descriptors:Map<String,YPluginProtocol.Descriptor>,
        val repositories:Map<String,YPluginRegistry.Repository>,val projects:Map<String,HubProjectPlugin>,val icons:Map<String,Boolean>,val homeIcons:Map<String,Drawable>,val plan:YPluginPlan.Result)
    private var plugins = emptyList<YPluginRegistry.Plugin>()
    private var hostedPacks = emptyList<SuiteCapabilityPacks.Spec>()
    private val packChanges = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (SuiteCapabilityPacks.all.any { it.pkg == intent.data?.schemeSpecificPart }) refreshCapabilityPacks()
        }
    }
    private var descriptors = emptyMap<String,YPluginProtocol.Descriptor>()
    private var scanRunning = false
    private var scanAgain = false
    private val localPluginRequestCode = 728
    private val iconRequestCode = 727
    private var iconRequestPending = false
    private var launcherIcons = emptyMap<String,Boolean>()
    private var homeIcons = emptyMap<String,Drawable>()
    private var iconDialog: AlertDialog? = null
    private var iconList: LinearLayout? = null
    private var statusRunning = false
    private var exporting = false
    private var page = 0
    private var query = ""
    private var githubMode = false
    private lateinit var hub: HubPages
    private val hubListener=android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if(key=="download_status" && live && page==2) render()
    }
    private val sdkObservations = mutableMapOf<String,YPluginRegistry.SdkStatus>()
    private val observations = mutableMapOf<String,YPluginProtocol.Status>()
    private val prefs get() = getSharedPreferences("plugin_host_ui",MODE_PRIVATE)
    private val live get() = !isDestroyed && !isFinishing

    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(YLocaleManager(base).wrap(base))
    }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        page = state?.getInt("page")?.coerceIn(0,3) ?: 0
        query = state?.getString("query") ?: ""
        githubMode = state?.getBoolean("githubMode") ?: false
        iconRequestPending = state?.getBoolean("iconRequestPending") ?: false
        if (intent.getBooleanExtra("hub_diagnostics",false)) page = 2
        registry = YPluginRegistry(applicationContext)
        lifecycle = PluginLifecycle(applicationContext)
        theme = UiTheme(this,prefs)
        ui = CommonUiComponents(theme)
        hub = HubPages(this,theme,ui,::render)
        HubStore(this).prefs.registerOnSharedPreferenceChangeListener(hubListener)
        val root = theme.column().apply { setBackgroundColor(theme.page) }
        YWindowInsets.install(window,root)
        safeRoot=root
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
            arrayOf(getString(R.string.home),getString(R.string.plugins),getString(R.string.diagnostics),getString(R.string.settings))) { next -> page = next; render() }
        root.addView(nav,LinearLayout.LayoutParams(-1,-2))
        setContentView(root)
        SharedNavigation.render(nav,theme,ids[page])
        render()
        if (page == 3 && state?.getBoolean("iconDialogOpen") == true) showLauncherIconList()
    }

    override fun onStart() {
        super.onStart()
        ContextCompat.registerReceiver(this, packChanges, IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addAction(Intent.ACTION_PACKAGE_REPLACED)
            addDataScheme("package")
        }, ContextCompat.RECEIVER_EXPORTED)
        refreshCapabilityPacks()
    }

    override fun onStop() {
        unregisterReceiver(packChanges)
        super.onStop()
    }

    override fun onResume() { super.onResume(); if (page == 2) render(); refresh() }

    private fun refreshCapabilityPacks() {
        if (!live) return
        val installed = SuiteCapabilityPacks.all.filter { SuiteCapabilityPacks.installed(this, it) != null }
        if (hostedPacks != installed) {
            hostedPacks = installed
            render()
        }
    }
    override fun onRequestPermissionsResult(requestCode:Int,permissions:Array<out String>,results:IntArray) {
        super.onRequestPermissionsResult(requestCode,permissions,results)
        hub.permissionResult(requestCode)
    }
    override fun onSaveInstanceState(outState: Bundle) {
        outState.putInt("page",page); outState.putString("query",query); outState.putBoolean("githubMode",githubMode)
        outState.putBoolean("iconDialogOpen",iconDialog?.isShowing == true)
        outState.putBoolean("iconRequestPending",iconRequestPending)
        super.onSaveInstanceState(outState)
    }
    override fun onWindowFocusChanged(hasFocus:Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if(hasFocus && ::theme.isInitialized) YWindowInsets.appearance(window,theme.dark)
    }
    override fun onDestroy() {
        iconDialog?.dismiss()
        safeRoot?.let { YWindowInsets.unbind(it) }
        safeRoot=null
        worker.shutdownNow()
        if (::hub.isInitialized) {
            HubStore(this).prefs.unregisterOnSharedPreferenceChangeListener(hubListener)
            hub.close()
        }
        super.onDestroy()
    }

    private fun refresh() {
        if (!live) return
        if (scanRunning) { scanAgain = true; return }
        scanRunning = true
        val ref = WeakReference(this)
        val reader = registry
        worker.execute {
            val result = runCatching {
                val discovered=reader.discoverDeclared().filter { it.installed() }.sortedBy { it.candidate().label().lowercase(Locale.ROOT) }
                val declared=discovered.associate { it.candidate().packageName() to reader.describe(it) }
                val repos=discovered.mapNotNull { plugin -> reader.repository(plugin)?.let { plugin.candidate().packageName() to it } }.toMap()
                val app = ref.get()?.applicationContext ?: return@execute
                val projects = discovered.mapNotNull { plugin -> projectFor(app,plugin,repos[plugin.candidate().packageName()]) }
                    .associateBy { it.pkg }
                val icons = discovered.mapNotNull { plugin ->
                    val pkg = plugin.candidate().packageName()
                    YPluginLauncherIcons.manageable(app,pkg)?.let { pkg to it }
                }.toMap()
                val homeIcons = discovered.mapNotNull { plugin ->
                    val pkg = plugin.candidate().packageName()
                    runCatching { app.packageManager.getApplicationIcon(pkg) }.getOrNull()?.let { pkg to it }
                }.toMap()
                Discovery(discovered,declared,repos,projects,icons,homeIcons,reader.planDiscovered(discovered))
            }
            val activity = ref.get() ?: return@execute
            activity.runOnUiThread {
                if (!activity.live) return@runOnUiThread
                activity.scanRunning = false
                result.onSuccess { discovery ->
                    val next=discovery.plugins
                    activity.descriptors=discovery.descriptors
                    activity.repositories=discovery.repositories
                    activity.projectPlugins=discovery.projects
                    activity.launcherIcons=discovery.icons
                    activity.homeIcons=discovery.homeIcons
                    activity.plan=discovery.plan
                    val current=next.map { it.candidate().packageName() }.toSet()
                    activity.observations.keys.retainAll(current)
                    activity.sdkObservations.keys.retainAll(current)
                    activity.processObservations.keys.retainAll(current)
                    val old = activity.plugins.associateBy { it.candidate().packageName() }
                    next.forEach { plugin ->
                        val previous = old[plugin.candidate().packageName()]
                        if (!plugin.installed() || previous?.versionCode()!=plugin.versionCode() || previous?.sameSigner()!=plugin.sameSigner()) {
                            activity.observations.remove(plugin.candidate().packageName())
                            activity.sdkObservations.remove(plugin.candidate().packageName())
                            activity.processObservations.remove(plugin.candidate().packageName())
                        }
                    }
                    activity.plugins = next
                    activity.render()
                }.onFailure { activity.toast(activity.getString(R.string.scan_failed,it.javaClass.simpleName)) }
                activity.renderLauncherIconList()
                if (activity.scanAgain) {
                    activity.scanAgain = false
                    activity.refresh()
                }
            }
        }
    }

    private fun projectFor(context: Context,plugin: YPluginRegistry.Plugin,repo: YPluginRegistry.Repository?): HubProjectPlugin? {
        val candidate = plugin.candidate()
        val pkg = candidate.packageName()
        val key = repo?.let { HubRules.repo(it.owner()+"/"+it.name()) }
        val entry = plugin.entry()
        if (repo == null && plugin.support() == YPluginProtocol.Support.COMPATIBLE &&
            entry?.className == "com.yagay.ysuite.standalone.StandaloneLauncherActivity" && entry.packageName == pkg) {
            val route = runCatching {
                val app = context.packageManager.getApplicationInfo(pkg,android.content.pm.PackageManager.GET_META_DATA)
                val metadata = app.metaData ?: return@runCatching null
                HubRules.standaloneBuild(entry.className,candidate.id(),
                    metadata.getString("com.yagay.ysuite.standalone.FEATURE_ID"),
                    metadata.getString("com.yagay.ysuite.standalone.ACTIONS_ARTIFACT"),
                    app.loadLabel(context.packageManager).toString(),
                    metadata.getString("com.yagay.ysuite.standalone.ACTIONS_BRANCH"))
            }.getOrNull()
            if (route != null && HubRules.target(pkg,route.workflow(),route.branch(),route.artifact())) {
                return HubProjectPlugin(candidate.label(),pkg,route.repo(),
                    HubTarget(route.repo(),pkg,route.workflow(),route.branch(),route.artifact()))
            }
        }
        if (repo == null || key == null) return null
        val id = candidate.id()
        val preset = if (key == "yagay/ysuite" && id.matches(Regex("[a-z][a-z0-9-]{0,63}")) &&
            PluginReleaseSource.prefix(context,plugin,repo) != null)
            HubTarget(key,pkg,"plugins-ci.yml",declaredActionsBranch(context,pkg),"$id-arm64-debug") else null
        return HubProjectPlugin(candidate.label(),pkg,key,preset)
    }

    private fun declaredActionsBranch(context: Context,pkg: String): String =
        runCatching {
            context.packageManager.getApplicationInfo(pkg,android.content.pm.PackageManager.GET_META_DATA)
                .metaData?.getString("com.yagay.ysuite.ACTIONS_BRANCH")
        }.getOrNull()?.takeIf { it.matches(Regex("[A-Za-z0-9][A-Za-z0-9._/-]{0,179}")) && !it.contains("..") } ?: "main"

    private fun render() {
        content.removeAllViews()
        when(page) {
            0 -> renderHome()
            1 -> {
                content.addView(theme.sectionTitle(getString(R.string.manage_plugins)))
                content.addView(ui.actionRow(getString(R.string.refresh_list),getString(R.string.refresh_note),"refresh",click={refresh()}))
                content.addView(ui.actionRow(getString(R.string.lifecycle_install),getString(R.string.lifecycle_install_note),"download",click={installLocalPlugin()}))
                val mode=ui.card(content)
                mode.addView(ui.actionRow(getString(if (githubMode) R.string.hub_installed_tab else R.string.hub_projects),
                    getString(if (githubMode) R.string.hub_projects else R.string.hub_installed_tab),"apps",click={githubMode=!githubMode;render()}))
                if(githubMode) hub.startProjects()
                else if(plugins.isEmpty() && hostedPacks.isEmpty()) content.addView(theme.pageSummary(if(scanRunning) getString(R.string.checking) else getString(R.string.no_plugins)))
                val search = EditText(this).apply {
                    hint = getString(if(githubMode) R.string.hub_search else R.string.search_plugins); isSingleLine = true
                    setTextColor(theme.text); setHintTextColor(theme.secondary); setText(query)
                }
                content.addView(search)
                val list = theme.column()
                content.addView(list)
                fun filter() {
                    list.removeAllViews()
                    if (githubMode) {
                        hub.list(list,query,projectPlugins.values.groupBy { it.repo })
                    } else {
                        renderCapabilityPacks(list, true, query)
                        val legacy = plugins.filter { query.isBlank() ||
                            it.candidate().label().contains(query,true) ||
                            it.candidate().packageName().contains(query,true) }
                        if (legacy.isNotEmpty()) {
                            list.addView(theme.sectionTitle(getString(R.string.suite_pack_legacy)))
                            list.addView(theme.pageSummary(getString(R.string.suite_pack_legacy_note)))
                            legacy.forEach { row(list,it,true) }
                        }
                    }
                }
                search.addTextChangedListener(object:TextWatcher {
                    override fun beforeTextChanged(s:CharSequence?,start:Int,count:Int,after:Int) {}
                    override fun onTextChanged(s:CharSequence?,start:Int,before:Int,count:Int) { query = s?.toString().orEmpty(); filter() }
                    override fun afterTextChanged(s:Editable?) {}
                })
                filter()
            }
            2 -> {
                content.addView(theme.sectionTitle(getString(R.string.diagnostic_center)))
                hub.diagnostic(content)
                val summary = ui.card(content)
                val diagnostics = runCatching { YCommonAndroid.get().diagnostics() }.getOrNull()
                summary.addView(theme.pageSummary(getString(R.string.host_sdk,diagnostics?.state()?.name ?: getString(R.string.unknown))))
                summary.addView(ui.actionRow(getString(R.string.refresh_list),getString(R.string.refresh_note),"refresh",click={refresh()}))
                summary.addView(ui.actionRow(getString(R.string.export_diagnostics),getString(R.string.export_note),"download",click={startActivityForResult(CommonDiagnosticPanel.createExportIntent(),42)}))
                plugins.filter { it.installed() }.forEach { plugin ->
                    val card = ui.card(content)
                    val status = observations[plugin.candidate().packageName()]
                    val text = if(status == null || status.runtime()==YPluginProtocol.Runtime.UNKNOWN)
                        getString(R.string.hook_unknown) else getString(R.string.hook_observation,status.runtime().name,status.registeredHooks(),status.observedHooks(),status.errors(),YLocaleFormatter.dateTime(status.observedAtMillis(),YLocaleManager(this).effectiveLocale(),TimeZone.getDefault()))
                    card.addView(ui.actionRow(plugin.candidate().label(),text,"status"))
                    val descriptor=descriptors[plugin.candidate().packageName()]
                    if(descriptor!=null && descriptor.sdkVersion().isNotBlank())
                        card.addView(theme.pageSummary("SDK "+descriptor.sdkVersion()+" · "+descriptor.capabilities().joinToString(", ")))
                    processObservations[plugin.candidate().packageName()]?.let { process ->
                        card.addView(theme.pageSummary(getString(R.string.process_observations,process.recent(),process.expired(),process.unreadable())))
                        if(process.truncated())card.addView(theme.pageSummary(getString(R.string.process_partial)))
                    }
                    plan?.blocked()?.get(plugin.candidate().id())?.let { issues ->
                        card.addView(theme.pageSummary(getString(R.string.plan_issues,issues.joinToString(", ") { it.name })))
                    }
                    sdkObservations[plugin.candidate().packageName()]?.let { sdk ->
                        card.addView(theme.pageSummary("SDK: "+sdk.state()+" · "+sdk.modules()+" · "+sdk.logState()))
                    }
                    if(plugin.sameSigner() && plugin.support()==YPluginProtocol.Support.COMPATIBLE)
                        card.addView(ui.actionRow(getString(R.string.read_status),getString(R.string.read_note),"refresh",click={probe(plugin)}))
                    else card.addView(theme.pageSummary(getString(R.string.status_unavailable)))
                }
            }
            3 -> {
                content.addView(theme.sectionTitle(getString(R.string.global_settings)))
                val card = ui.card(content)
                card.addView(ui.actionRow(getString(R.string.plugin_desktop_icon),getString(R.string.plugin_icon_hint),"apps",click={showLauncherIconList()}))
                if (BuildConfig.CAPABILITY_PILOT) {
                    card.addView(ui.actionRow(getString(R.string.capability_pilot),getString(R.string.capability_pilot_note),"tune",click={
                        startActivity(Intent().setClassName(packageName,"com.yagay.ysuite.pilot.PilotActivity"))
                    }))
                }
                card.addView(ui.actionRow(getString(R.string.appearance),getString(R.string.appearance_note),"tune",click={
                    AlertDialog.Builder(this).setTitle(getString(R.string.appearance)).setSingleChoiceItems(
                        arrayOf(getString(R.string.system),getString(R.string.light),getString(R.string.dark),getString(R.string.black)),prefs.getInt("ui_theme",0).coerceIn(0,3)
                    ) { dialog, which -> prefs.edit().putInt("ui_theme",which).apply(); dialog.dismiss(); recreate() }.show()
                }))
                card.addView(ui.actionRow(getString(CommonR.string.yc_global_language),languageLabel(YLocaleManager(this).effectiveChoice()),"tune",click={
                    chooseLanguage(getString(CommonR.string.yc_global_language), YLocaleManager(this).localChoice(),false) { value ->
                        YLocaleManager(this).setLocalChoice(value); recreate()
                    }
                }))
                card.addView(ui.actionRow(getString(CommonR.string.yc_sync_language),getString(if(YLocaleBridge.enabled(this)) CommonR.string.yc_enabled else CommonR.string.yc_disabled),"tune",click={
                    YLocaleBridge.setEnabled(this,!YLocaleBridge.enabled(this)); render()
                }))
                content.addView(theme.pageSummary(getString(R.string.locale_sync_note)))
                plugins.filter { it.installed() && it.sameSigner() && it.support()==YPluginProtocol.Support.COMPATIBLE }.forEach { plugin ->
                    val pkg=plugin.candidate().packageName()
                    card.addView(ui.actionRow(plugin.candidate().label(),getString(CommonR.string.yc_plugin_language)+": "+languageLabel(YLocaleBridge.override(this,pkg)),"tune",click={
                        chooseLanguage(plugin.candidate().label(),YLocaleBridge.override(this,pkg),true) { value ->
                            YLocaleBridge.setOverride(this,pkg,value); render()
                        }
                    }))
                }
                card.addView(ui.actionRow(getString(R.string.install_update),getString(R.string.install_note),"download",click={release("YSuite")}))
                card.addView(ui.actionRow(getString(R.string.host_app),getString(R.string.android_settings),"settings",click={details(packageName)}))
                content.addView(theme.pageSummary(getString(R.string.migration_note)))
                hub.settings(content)
            }
        }
    }

    private fun renderHome() {
        if (BuildConfig.FILES_EMBEDDING_TRIAL) {
            content.addView(ui.actionRow(getString(R.string.files_embedding_title),
                getString(R.string.files_embedding_subtitle), "apps",
                click = { startActivity(Intent(this, FilesEmbeddingActivity::class.java)) }))
        }
        val installed = plugins.filter { it.installed() && !shadowedByCapabilityPack(it) }
        val isGrid = prefs.getString("home_layout","grid") != "list"
        val header = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        header.addView(theme.sectionTitle(getString(R.string.my_plugins)),LinearLayout.LayoutParams(0,-2,1f))
        header.addView(Button(this,null,android.R.attr.borderlessButtonStyle).apply {
            val current = getString(if (isGrid) R.string.home_layout_grid else R.string.home_layout_list)
            text = current
            contentDescription = getString(R.string.home_layout) + ": " + current
            isAllCaps = false
            setTextColor(theme.text)
            minHeight = theme.dp(48)
            setOnClickListener {
                AlertDialog.Builder(this@PluginHostActivity)
                    .setTitle(R.string.home_layout)
                    .setSingleChoiceItems(arrayOf(getString(R.string.home_layout_grid),getString(R.string.home_layout_list)),
                        if (isGrid) 0 else 1) { dialog, index ->
                        val choice = if (index == 0) "grid" else "list"
                        prefs.edit().putString("home_layout",choice).apply()
                        dialog.dismiss()
                        render()
                    }.show()
            }
        },LinearLayout.LayoutParams(-2,-2))
        content.addView(header)
        content.addView(theme.pageSummary(getString(R.string.installed_count,installed.size + hostedPacks.size)))
        renderCapabilityPacks(content, false, "")
        if (installed.isEmpty()) {
            if (hostedPacks.isEmpty()) content.addView(theme.pageSummary(getString(if (scanRunning) R.string.checking else R.string.no_plugins)))
            return
        }
        if (!isGrid) {
            installed.forEach { plugin ->
                content.addView(homeTile(plugin,false),LinearLayout.LayoutParams(-1,-2).apply { bottomMargin = theme.dp(6) })
            }
            return
        }
        installed.chunked(2).forEach { pair ->
            val row = LinearLayout(this)
            pair.forEachIndexed { index, plugin ->
                row.addView(homeTile(plugin,true),LinearLayout.LayoutParams(0,-1,1f).apply {
                    if (index == 0) marginEnd = theme.dp(8)
                })
            }
            if (pair.size == 1) row.addView(Space(this),LinearLayout.LayoutParams(0,0,1f))
            content.addView(row,LinearLayout.LayoutParams(-1,-2).apply { bottomMargin = theme.dp(8) })
        }
    }

    private fun homeTile(plugin:YPluginRegistry.Plugin,grid:Boolean): LinearLayout {
        val label = plugin.candidate().label()
        val pkg = plugin.candidate().packageName()
        val tile = LinearLayout(this).apply {
            orientation = if (grid) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
            gravity = if (grid) Gravity.CENTER else Gravity.CENTER_VERTICAL
            minimumHeight = theme.dp(if (grid) 96 else 54)
            setPadding(theme.dp(12),theme.dp(8),theme.dp(12),theme.dp(8))
            background = GradientDrawable().apply {
                setColor(theme.page)
                cornerRadius = theme.dp(12).toFloat()
                val text = theme.text
                setStroke(theme.dp(1),Color.argb(46,Color.red(text),Color.green(text),Color.blue(text)))
            }
            val feedback = TypedValue()
            if (context.theme.resolveAttribute(android.R.attr.selectableItemBackground,feedback,true) && feedback.resourceId != 0) {
                foreground = context.getDrawable(feedback.resourceId)
            }
            isFocusable = true
            contentDescription = label
            setOnClickListener { open(plugin) }
        }
        val icon = ImageView(this).apply {
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            val found = homeIcons[pkg]
            if (found == null) setImageResource(android.R.drawable.sym_def_app_icon)
            else setImageDrawable(found.constantState?.newDrawable(resources)?.mutate() ?: found)
        }
        val iconSize = theme.dp(if (grid) 36 else 30)
        tile.addView(icon,LinearLayout.LayoutParams(iconSize,iconSize).apply {
            if (grid) bottomMargin = theme.dp(6) else marginEnd = theme.dp(10)
        })
        val name = TextView(this).apply {
            text = label
            setTextColor(theme.text)
            textSize = 14f
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            if (grid) gravity = Gravity.CENTER
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        tile.addView(name,if (grid) LinearLayout.LayoutParams(-1,-2) else LinearLayout.LayoutParams(0,-2,1f))
        return tile
    }

    private fun showLauncherIconList() {
        if (iconDialog?.isShowing == true) return
        val list = theme.column().apply {
            setPadding(theme.dp(20),theme.dp(8),theme.dp(20),theme.dp(8))
        }
        val scroll = ScrollView(this).apply { addView(list) }
        val dialog = AlertDialog.Builder(this)
            .setTitle(R.string.plugin_desktop_icon)
            .setView(scroll)
            .setPositiveButton(android.R.string.ok,null)
            .create()
        iconDialog = dialog
        iconList = list
        dialog.setOnDismissListener {
            if (iconDialog === dialog) {
                iconDialog = null
                iconList = null
            }
        }
        dialog.show()
        refresh()
        renderLauncherIconList()
    }

    private fun renderLauncherIconList() {
        val list = iconList ?: return
        list.removeAllViews()
        list.addView(theme.pageSummary(getString(R.string.plugin_icon_hint)))
        if (launcherIcons.isEmpty()) {
            list.addView(theme.pageSummary(getString(if (scanRunning) R.string.checking else R.string.plugin_icon_empty)))
        }
        for (plugin in plugins) {
            val candidate = plugin.candidate()
            val pkg = candidate.packageName()
            val shown = launcherIcons[pkg]
            if (shown == null) {
                list.addView(ui.actionRow(candidate.label(),getString(R.string.plugin_icon_unavailable),"apps"))
                continue
            }
            list.addView(CheckBox(this).apply {
                text = candidate.label()
                setTextColor(theme.text)
                isChecked = !shown
                isEnabled = !iconRequestPending
                minimumHeight = theme.dp(48)
                filterTouchesWhenObscured = true
                setOnClickListener {
                    val requestedShown = !isChecked
                    isChecked = !shown // Keep observed state until the plugin confirms and we read it again.
                    requestLauncherIcon(pkg,shown,requestedShown)
                }
            }, LinearLayout.LayoutParams(-1,-2))
        }
    }

    private fun requestLauncherIcon(pkg:String,shown:Boolean,requested:Boolean) {
        if (iconRequestPending) return
        if (YPluginLauncherIcons.manageable(this,pkg) != shown) {
            refresh()
            return
        }
        iconRequestPending = true
        renderLauncherIconList()
        runCatching { startActivityForResult(YPluginLauncherIcons.request(pkg,requested),iconRequestCode) }
            .onFailure {
                iconRequestPending = false
                renderLauncherIconList()
                toast(getString(R.string.settings_failed))
                refresh()
            }
    }

    private fun languageLabel(choice:String):String = when(choice) {
        YLocalePolicy.INHERIT -> getString(CommonR.string.yc_inherit)
        YLocalePolicy.SYSTEM -> getString(CommonR.string.yc_system)
        else -> YLocalePolicy.displayName(choice, Locale.forLanguageTag(choice))
    }

    private fun chooseLanguage(title:String,current:String,inherit:Boolean,onChosen:(String)->Unit) {
        val choices=(if(inherit) listOf(YLocalePolicy.INHERIT) else emptyList()) + listOf(YLocalePolicy.SYSTEM) + YLocalePolicy.LANGUAGES
        AlertDialog.Builder(this).setTitle(title).setSingleChoiceItems(
            choices.map(::languageLabel).toTypedArray(),choices.indexOf(current).coerceAtLeast(0)
        ) { dialog,index -> dialog.dismiss(); onChosen(choices[index]) }.show()
    }

    private fun shadowedByCapabilityPack(plugin: YPluginRegistry.Plugin): Boolean =
        hostedPacks.any { it.legacy == plugin.candidate().packageName() }

    private fun renderCapabilityPacks(parent: LinearLayout, manage: Boolean, filter: String) {
        hostedPacks.filter { filter.isBlank() || getString(it.title).contains(filter, true) ||
            it.pkg.contains(filter, true) }.forEach { spec ->
            val card = ui.card(parent)
            card.addView(ui.actionRow(getString(spec.title), getString(spec.owner), "apps", click = {
                if (SuiteCapabilityPacks.installed(this, spec) != null) startActivity(Intent(this, spec.page))
            }))
            if (manage) card.addView(ui.actionRow(getString(R.string.lifecycle_uninstall),
                getString(R.string.suite_pack_remove), "settings", click = {
                    if (SuiteCapabilityPacks.installed(this, spec) != null) openSystem(lifecycle.uninstall(spec.pkg))
                }))
        }
    }

    private fun row(parent:LinearLayout,plugin:YPluginRegistry.Plugin,manage:Boolean) {
        val c = plugin.candidate()
        val card = ui.card(parent)
        val status = if(!plugin.installed()) getString(R.string.not_installed) else
            getString(R.string.plugin_version,plugin.version(),getString(if(plugin.support()==YPluginProtocol.Support.COMPATIBLE) R.string.protocol_v1 else R.string.legacy_apk))
        card.addView(ui.actionRow(c.label(),status,"apps",click={
            if(plugin.installed()) open(plugin)
        }))
        if(manage && plugin.installed()) {
            if(!plugin.sameSigner())card.addView(theme.pageSummary(getString(R.string.independent_signature)))
            plan?.blocked()?.get(c.id())?.let { issues ->
                card.addView(theme.pageSummary(getString(R.string.plan_issues,issues.joinToString(", ") { it.name })))
            }
            card.addView(ui.actionRow(getString(R.string.lifecycle_permissions),getString(R.string.lifecycle_permissions_note),"settings",click={showPluginPermissions(plugin)}))
            card.addView(ui.actionRow(getString(R.string.lifecycle_open_features),c.packageName(),"apps",click={openStandalone(plugin)}))
            card.addView(ui.actionRow(getString(R.string.lifecycle_uninstall),getString(R.string.lifecycle_uninstall_note),"settings",click={uninstallPlugin(plugin)}))
            if(plugin.sameSigner() && plugin.support()==YPluginProtocol.Support.COMPATIBLE &&
                descriptors[c.packageName()]?.capabilities()?.contains("locale")==true) {
                card.addView(ui.actionRow("YCommon · "+getString(CommonR.string.yc_settings),getString(CommonR.string.yc_global_language),"settings",click={
                    runCatching { startActivity(registry.integrationSettings(plugin)) }.onFailure { toast(getString(R.string.settings_failed)) }
                }))
            }
            projectPlugins[c.packageName()]?.let { project ->
                card.addView(ui.actionRow(getString(R.string.hub_project),project.repo,"apps",click={hub.details(project)}))
            }
            repositories[c.packageName()]?.let { repo ->
                card.addView(ui.actionRow(getString(R.string.check_updates),repo.owner()+"/"+repo.name(),"download",click={checkUpdate(plugin,repo)}))
            }
        }
    }

    private fun open(plugin:YPluginRegistry.Plugin) {
        val pkg = plugin.candidate().packageName()
        if (pkg == ManagedFilesActivity.PACKAGE && ManagedFilesActivity.available(this)) {
            startActivity(Intent(this, ManagedFilesActivity::class.java))
            return
        }
        if (SuiteManagedAccess.isOriginal(pkg)) {
            // Route official plugins internally even when their installed build cannot provide settings.
            startActivity(ManagedPluginPageActivity.open(this, pkg))
            return
        }
        // Extensions outside this repository retain the existing route.
        if (plugin.sameSigner() && YManagedPageWire.available(this, pkg)) {
            ManagedPluginDialog.show(this, pkg, plugin.candidate().label())
        } else {
            openStandalone(plugin)
        }
    }

    private fun openStandalone(plugin: YPluginRegistry.Plugin) {
        runCatching { startActivity(registry.openIntent(plugin)) }.onFailure { toast(getString(R.string.no_entry)) }
    }
    private fun details(pkg:String) = openSystem(lifecycle.appSettings(pkg))

    private fun openSystem(intent: Intent) {
        runCatching { startActivity(intent) }.onFailure { toast(getString(R.string.settings_failed)) }
    }

    private fun selectedPlugin(plugin:YPluginRegistry.Plugin): Boolean =
        plugin.installed() && plugin.candidate().packageName() != packageName &&
            plugins.any { it.installed() && it.candidate().packageName() == plugin.candidate().packageName() }

    private fun uninstallPlugin(plugin:YPluginRegistry.Plugin) {
        if (selectedPlugin(plugin)) openSystem(lifecycle.uninstall(plugin.candidate().packageName()))
    }

    private fun showPluginPermissions(plugin:YPluginRegistry.Plugin) {
        if (!selectedPlugin(plugin)) return
        val candidate = plugin.candidate()
        worker.execute {
            val state = runCatching { lifecycle.permissions(candidate.packageName()) }
            runOnUiThread {
                if (!live || !selectedPlugin(plugin)) return@runOnUiThread
                val lines = state.getOrNull()?.joinToString("\n") { permission ->
                    getString(R.string.lifecycle_permission_line, permission.label,
                        getString(if (permission.granted) R.string.lifecycle_granted else R.string.lifecycle_not_granted))
                }
                val summary = when {
                    lines == null -> getString(R.string.lifecycle_permissions_unknown)
                    lines.isBlank() -> getString(R.string.lifecycle_permissions_empty)
                    else -> lines
                }
                AlertDialog.Builder(this).setTitle(getString(R.string.lifecycle_permissions_title,candidate.label()))
                    .setMessage(summary + "\n\n" + getString(R.string.lifecycle_system_approval))
                    .setNegativeButton(android.R.string.cancel,null)
                    .setPositiveButton(R.string.lifecycle_open_system) { _,_ -> details(candidate.packageName()) }
                    .show()
            }
        }
    }

    private fun installLocalPlugin() {
        if (stagingPlugin) return
        if (!lifecycle.canInstall()) {
            AlertDialog.Builder(this).setMessage(R.string.lifecycle_install_access)
                .setNegativeButton(android.R.string.cancel,null)
                .setPositiveButton(R.string.lifecycle_open_system) { _,_ -> openSystem(lifecycle.installerSettings()) }
                .show()
            return
        }
        runCatching { startActivityForResult(lifecycle.pickApk(),localPluginRequestCode) }
            .onFailure { toast(getString(R.string.settings_failed)) }
    }

    private fun stageLocalPlugin(uri: Uri) {
        if (stagingPlugin || !live) return
        stagingPlugin = true
        worker.execute {
            val staged = runCatching { lifecycle.stage(uri) }
            runOnUiThread {
                stagingPlugin = false
                val apk = staged.getOrNull()
                if (!live) {
                    apk?.file?.delete()
                    return@runOnUiThread
                }
                if (apk == null) {
                    toast(getString(R.string.lifecycle_invalid_apk))
                    return@runOnUiThread
                }
                AlertDialog.Builder(this)
                    .setTitle(R.string.lifecycle_install)
                    .setMessage(getString(R.string.lifecycle_review_apk,apk.packageName,apk.version))
                    .setNegativeButton(android.R.string.cancel) { _,_ -> apk.file.delete() }
                    .setOnCancelListener { apk.file.delete() }
                    .setPositiveButton(R.string.lifecycle_continue_system) { _,_ ->
                        if (lifecycle.canInstall()) {
                            runCatching { startActivity(lifecycle.install(apk)) }.onFailure {
                                apk.file.delete()
                                toast(getString(R.string.settings_failed))
                            }
                        } else {
                            apk.file.delete()
                            installLocalPlugin()
                        }
                    }.show()
            }
        }
    }
    private fun release(repo:String) {
        if(!repo.matches(Regex("[A-Za-z0-9_.-]{1,100}"))) return
        runCatching { startActivity(Intent(Intent.ACTION_VIEW,Uri.parse("https://github.com/yagay/$repo/releases"))) }
            .onFailure { toast(getString(R.string.release_failed)) }
    }
    private fun checkUpdate(plugin:YPluginRegistry.Plugin,repo:YPluginRegistry.Repository) {
        if(updateRunning) { toast(getString(R.string.status_running)); return }
        val installed=runCatching { YUpdatePolicy.Version.parse(plugin.version()) }.getOrNull()
        if(installed==null){openPage(repo.releases());return}
        updateRunning=true
        val ref=WeakReference(this)
        val currentCommon=runCatching { YUpdatePolicy.Version.parse(descriptors[plugin.candidate().packageName()]?.sdkVersion().orEmpty()) }
            .getOrDefault(YUpdatePolicy.Version(0,0,0))
        val prefix=PluginReleaseSource.prefix(applicationContext,plugin,repo)
        worker.execute {
            val result=runCatching { YUpdatePolicy.choose(installed,currentCommon,android.os.Build.VERSION.SDK_INT,false,PluginReleaseSource.fetch(repo,prefix)) }
            val activity=ref.get() ?: return@execute
            activity.runOnUiThread {
                if(!activity.live)return@runOnUiThread
                activity.updateRunning=false
                val decision=result.getOrNull()
                val release=decision?.release()
                val message=if(decision==null)activity.getString(R.string.update_unavailable)
                    else if(release==null)activity.getString(R.string.update_no_release)
                    else activity.getString(R.string.update_result,decision.state().name,release.version().let { "${it.major()}.${it.minor()}.${it.patch()}" })+"\n\n"+release.notes()
                AlertDialog.Builder(activity).setTitle(plugin.candidate().label()).setMessage(message)
                    .setNegativeButton(android.R.string.cancel,null).setPositiveButton(R.string.release_page){_,_->activity.openPage(release?.page() ?: repo.releases())}.show()
            }
        }
    }

    private fun openPage(url:String){
        runCatching { startActivity(Intent(Intent.ACTION_VIEW,Uri.parse(url))) }.onFailure { toast(getString(R.string.release_failed)) }
    }

    private fun toast(message:String)=Toast.makeText(this,message,Toast.LENGTH_SHORT).show()

    private fun probe(plugin:YPluginRegistry.Plugin) {
        if(statusRunning) { toast(getString(R.string.status_running)); return }
        statusRunning = true
        val reader = registry
        val ref = WeakReference(this)
        worker.execute {
            val multi = runCatching { reader.readProcessStatus(plugin) }.getOrNull()
            val result = if(multi!=null && multi.recent()>0) multi.aggregate() else runCatching { reader.readStatus(plugin) }.getOrDefault(YPluginProtocol.Status.unknown())
            val sdk = runCatching { reader.readSdkStatus(plugin) }.getOrDefault(YPluginRegistry.SdkStatus("UNKNOWN",0,0,"UNKNOWN"))
            val activity = ref.get() ?: return@execute
            activity.runOnUiThread {
                if (!activity.live) return@runOnUiThread
                activity.statusRunning = false
                if(activity.plugins.none { it.candidate().packageName()==plugin.candidate().packageName() && it.versionCode()==plugin.versionCode() })return@runOnUiThread
                if(multi!=null)activity.processObservations[plugin.candidate().packageName()]=multi
                else activity.processObservations.remove(plugin.candidate().packageName())
                activity.sdkObservations[plugin.candidate().packageName()] = sdk
                activity.observations[plugin.candidate().packageName()] = result
                activity.render()
            }
        }
    }

    @Deprecated("SAF result")
    override fun onActivityResult(requestCode:Int,resultCode:Int,data:Intent?) {
        super.onActivityResult(requestCode,resultCode,data)
        if (requestCode == iconRequestCode) {
            iconRequestPending = false
            // A cancellation or a successful request both require reading Android again.
            refresh()
            return
        }
        if (requestCode == localPluginRequestCode) {
            if (resultCode == RESULT_OK) data?.data?.let(::stageLocalPlugin)
            return
        }
        if(hub.activityResult(requestCode,resultCode,data))return
        val destination = data?.data ?: return
        if(requestCode!=42 || resultCode!=RESULT_OK || exporting) return
        exporting = true
        val snapshot = plugins.toList()
        val status = observations.toMap()
        val declared = descriptors.toMap()
        val sdkStatus = sdkObservations.toMap()
        val processStatus=processObservations.toMap()
        val blocked=plan?.blocked().orEmpty()
        val app = applicationContext
        val ref = WeakReference(this)
        worker.execute {
            val result = runCatching {
                val json = JSONArray()
                snapshot.forEach { p ->
                    val s = status[p.candidate().packageName()]
                    val d = declared[p.candidate().packageName()]
                    val sdk = sdkStatus[p.candidate().packageName()]
                    json.put(JSONObject().put("sdkRuntime",sdk?.state()?:"UNKNOWN").put("sdkLogState",sdk?.logState()?:"UNKNOWN").put("package",p.candidate().packageName()).put("installed",p.installed())
                        .put("version",p.version()).put("protocol",p.support().name).put("sameSigner",p.sameSigner())
                        .put("managedPage",SuiteManagedAccess.inspect(app,p.candidate().packageName()).name)
                        .put("runtime",s?.runtime()?.name ?: "UNKNOWN").put("observedAt",s?.observedAtMillis() ?: 0)
                        .put("processRecent",processStatus[p.candidate().packageName()]?.recent()?:0)
                        .put("processExpired",processStatus[p.candidate().packageName()]?.expired()?:0)
                        .put("planIssues",JSONArray(blocked[p.candidate().id()]?.map { it.name } ?: emptyList<String>()))
                        .put("declaredSdk",d?.sdkVersion().orEmpty()).put("declaredCapabilities",JSONArray(d?.capabilities() ?: emptySet<String>())))
                }
                CommonDiagnosticPanel.writeExport(app,destination) {
                    val sdk = YCommonAndroid.get()
                    sdk.flushLogs(1000)
                    val device=YDeviceCompat.inspect(app)
                    val fields=YDiagnosticSnapshot.collect(sdk,null)
                    val files = linkedMapOf("plugins.json" to json.toString(2),"host.txt" to sdk.diagnostics().toString(),
                        "foundation.json" to JSONObject(fields).toString(2),
                        "device.json" to JSONObject().put("family",device.family().name).put("api",device.api()).put("manufacturer",device.manufacturer())
                            .put("model",device.model()).put("nfc",device.nfc()).put("arm64",device.arm64()).toString(2))
                    files["manager-download.json"]=JSONObject().put("state",HubStore(app).prefs.getString("download_status","none")).toString(2)
                    files.putAll(sdk.collectLogTails())
                    files
                }
            }
            val activity = ref.get() ?: return@execute
            activity.runOnUiThread {
                if(!activity.live) return@runOnUiThread
                activity.exporting = false
                activity.toast(activity.getString(if(result.isSuccess) R.string.export_success else R.string.export_failed))
            }
        }
    }
}
