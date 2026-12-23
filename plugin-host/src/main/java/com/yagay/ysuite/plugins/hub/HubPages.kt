package com.yagay.ysuite.plugins.hub

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.app.Dialog
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ClipDescription
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PersistableBundle
import android.provider.Settings
import android.text.InputType
import android.text.TextUtils
import android.view.Gravity
import android.view.Window
import android.view.ViewGroup.LayoutParams
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Toast
import androidx.browser.customtabs.CustomTabsIntent
import com.yagay.xhongguo.ui.CommonUiComponents
import com.yagay.xhongguo.ui.UiTheme
import com.yagay.ysuite.plugins.R
import com.yagay.ysuite.plugins.BuildConfig
import org.json.JSONObject
import java.util.Locale
import java.util.concurrent.Executors

internal data class HubProjectPlugin(val label: String,val pkg: String,val repo: String,val preset: HubTarget?)

internal class HubPages(private val host: Activity,private val theme: UiTheme,private val ui: CommonUiComponents,
    private val redraw: () -> Unit) {
    companion object { const val IMPORT=521; const val DIRECTORY=522 }
    private val store = HubStore(host.applicationContext)
    private val worker = Executors.newSingleThreadExecutor()
    private val auth = Executors.newSingleThreadExecutor()
    private var authTask: java.util.concurrent.Future<*>? = null
    private var deviceStarting = false
    private var webStarting = false
    private var webSession: HubWebLogin? = null
    private fun configuredClientId(): String? =
        HubRules.clientId(store.prefs.getString("github_client_id",null)) ?: HubRules.clientId(BuildConfig.GITHUB_APP_CLIENT_ID)
    private var generation = 0
    private var loading = false
    private var loaded = false
    private var projects = emptyList<HubRepo>()
    private var error: String? = null

    fun close() { cancelWeb(); auth.shutdownNow(); worker.shutdownNow() }
    private fun cancelWeb() {
        webSession?.let { session ->
            HubWebReturn.clear(session.returnNonce())
            runCatching { session.close() }
        }
        webSession=null
    }
    private val alive get() = !host.isDestroyed && !host.isFinishing
    private fun s(id: Int,vararg params: Any): String = host.getString(id,*params)
    private fun toast(message: String) { Toast.makeText(host,message,Toast.LENGTH_SHORT).show() }
    private fun open(url: String) {
        val uri = Uri.parse(url)
        val normal = Intent(Intent.ACTION_VIEW,uri)
        // Preserve the user's browser session; direct URLs are user-selected, no external save endpoint.
        val preferred = Intent(normal).setPackage("com.yagay.YBrowser")
        if (runCatching { host.startActivity(preferred) }.isFailure)
            runCatching { host.startActivity(normal) }.onFailure { toast(s(R.string.hub_failed)) }
    }
    private fun row(parent: LinearLayout,title: Int,note: String,icon: String,action: (() -> Unit)?=null) {
        val label = s(title)
        if(action==null) parent.addView(ui.actionRow(label,note,icon))
        else parent.addView(ui.actionRow(label,note,icon,click=action))
    }
    private fun code(t: Throwable) = (t as? HubError)?.reason ?: "unavailable"
    private fun showError(t: Throwable) = toast(hubStatus(host,code(t)))
    private fun <T> job(read: () -> T,finish: (Result<T>) -> Unit) {
        worker.execute { val result = runCatching(read); host.runOnUiThread { if (alive) finish(result) } }
    }
    private fun input(hint: String,value: String="",secret: Boolean=false) = EditText(host).apply {
        this.hint=hint; setText(value); isSingleLine=true; setSelectAllOnFocus(true)
        inputType=InputType.TYPE_CLASS_TEXT or if(secret) InputType.TYPE_TEXT_VARIATION_PASSWORD else InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        if(secret) importantForAutofill=android.view.View.IMPORTANT_FOR_AUTOFILL_NO
    }
    fun startProjects() {
        if (loading || loaded) return
        refresh()
    }
    private fun refresh() {
        if (loading) return
        loading=true; error=null
        val stamp = generation
        val owner = store.prefs.getString("public_owner","yagay") ?: "yagay"
        job({ HubGitHub(store.token()).projects(owner) }) { result ->
            if (stamp == generation) {
                loading=false; loaded=true
                result.onSuccess { projects=it }.onFailure { error=code(it) }
                redraw()
            }
        }
    }
    private fun reset() {
        cancelWeb()
        generation++; loading=false; loaded=false; projects=emptyList(); error=null
    }
    fun list(parent: LinearLayout, query: String, installed: Map<String,List<HubProjectPlugin>>) {
        val desc = store.prefs.getString("project_sort","asc") == "desc"
        val controls = ui.card(parent)
        row(controls,R.string.hub_refresh,if(loading)s(R.string.hub_working) else s(R.string.hub_project_count,projects.size),"refresh") {
            refresh(); redraw()
        }
        row(controls,R.string.hub_sort,s(if(desc)R.string.hub_sort_desc else R.string.hub_sort_asc),"tune") {
            store.prefs.edit().putString("project_sort",if(desc)"asc" else "desc").apply(); redraw()
        }
        error?.let { controls.addView(theme.pageSummary(hubStatus(host,it))) }
        val candidates = projects.associateBy { it.key }.toMutableMap()
        installed.keys.forEach { key -> candidates.putIfAbsent(key,HubRepo(key,false)) }
        val sorted = candidates.values.sortedBy { it.key }.let { if(desc) it.asReversed() else it }
        sorted.filter { p -> p.key.contains(query,true) || installed[p.key].orEmpty().any { it.label.contains(query,true) || it.pkg.contains(query,true) } }
            .forEach { repo ->
                val card=ui.card(parent)
                card.addView(ui.actionRow(repo.key,when {
                    installed.containsKey(repo.key)->installed.getValue(repo.key).joinToString(", ") { it.label }
                    repo.privateRepo-> s(R.string.hub_private)
                    else -> s(R.string.hub_repo_only)
                },"apps",click={
                    val entries=installed[repo.key].orEmpty()
                    if(entries.size == 1) details(entries.first())
                    else details(repo.key, choices=entries)
                }))
            }
    }
    fun details(plugin: HubProjectPlugin) = details(plugin.repo,plugin.pkg,plugin.preset)

    private fun details(raw: String,pkg: String?=null,preset: HubTarget?=null,choices: List<HubProjectPlugin> = emptyList()) {
        val repo = HubRules.repo(raw) ?: return
        val resolved = pkg?.let { store.target(repo,it) ?: preset }
        val body=theme.column()
        val dialog=projectDialog(repo,body)
        val card = ui.card(body)
        row(card,R.string.hub_repository,repo,"apps") { open("https://github.com/$repo") }
        row(card,R.string.hub_actions,s(R.string.hub_actions_note),"status") { open("https://github.com/$repo/actions") }
        if(pkg != null) {
            val own = runCatching { host.packageManager.getPackageInfo(pkg,0) }.getOrNull()
            if (own != null) card.addView(theme.pageSummary(s(R.string.hub_installed,"${own.versionName.orEmpty()} (${own.longVersionCode})",
                java.text.DateFormat.getDateTimeInstance().format(java.util.Date(own.lastUpdateTime)))))
        }
        choices.forEach { plugin ->
            card.addView(ui.actionRow(plugin.label,plugin.pkg,"apps",click={ dialog.dismiss();details(plugin) }))
        }
        val targets = if(pkg==null && choices.isEmpty()) store.targets(repo) else listOfNotNull(resolved)
        targets.forEach { target ->
            card.addView(ui.actionRow(s(R.string.hub_check_build),"${target.artifact} · ${target.branch}","download",click={ build(target) }))
            if (store.verified(target) != null) row(card,R.string.hub_install,target.pkg,"download") { install(target) }
        }
        row(card,R.string.hub_configure,s(R.string.hub_configure_note),"tune") {
            chooseTarget(repo,pkg,resolved,targets) { dialog.dismiss();details(repo,pkg,preset,choices) }
        }
        val chats = ui.card(body)
        row(chats,R.string.hub_bind_chat,s(R.string.hub_bind_note),"apps") {
            val title=input(s(R.string.hub_title))
            val url=input("https://chatgpt.com/c/…")
            val fields=theme.column().apply { addView(title);addView(url) }
            AlertDialog.Builder(host).setTitle(R.string.hub_bind_chat).setView(fields).setNegativeButton(android.R.string.cancel,null)
                .setPositiveButton(android.R.string.ok) { _,_ ->
                    runCatching { store.add(HubChat(repo,title.text.toString(),url.text.toString().trim())) }.onSuccess {
                        dialog.dismiss(); details(repo,pkg,preset,choices)
                    }.onFailure { toast(s(R.string.hub_invalid_chat)) }
                }.show()
        }
        store.chats(repo).forEach { chat ->
            val title=chat.title.ifBlank { s(R.string.hub_open_chat) }
            chats.addView(ui.actionRow(title,chat.url,"apps",click={
                AlertDialog.Builder(host).setTitle(title).setMessage(chat.url)
                    .setPositiveButton(R.string.hub_open_chat) { _,_ -> open(chat.url) }
                    .setNeutralButton(R.string.hub_unbind) { _,_ ->
                        AlertDialog.Builder(host).setMessage(R.string.hub_unbind_confirm)
                            .setNegativeButton(android.R.string.cancel,null).setPositiveButton(R.string.hub_unbind) { _,_ ->
                                runCatching { store.remove(chat) }.onSuccess { dialog.dismiss();details(repo,pkg,preset,choices) }.onFailure(::showError)
                            }.show()
                    }.setNegativeButton(android.R.string.cancel,null).show()
            }))
        }
        dialog.show()
    }
    private fun projectDialog(title:String,body:LinearLayout): Dialog {
        val dialog = Dialog(theme.dialogContext())
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val panel = theme.column().apply {
            background = theme.card(radius = 22,color = theme.page)
            clipToOutline = true
        }
        panel.addView(theme.label(title,size = 20,bold = true).apply {
            setPadding(theme.dp(20),theme.dp(18),theme.dp(20),theme.dp(10))
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            isAccessibilityHeading = true
        },LinearLayout.LayoutParams(-1,-2))
        body.setPadding(theme.dp(16),theme.dp(4),theme.dp(16),theme.dp(4))
        val scroll = ScrollView(host).apply {
            addView(body,android.widget.FrameLayout.LayoutParams(-1,-2))
        }
        panel.addView(scroll,LinearLayout.LayoutParams(-1,0,1f))
        panel.addView(theme.row().apply {
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
            setPadding(theme.dp(16),theme.dp(8),theme.dp(16),theme.dp(14))
            addView(theme.action(s(android.R.string.cancel)) { dialog.dismiss() })
        },LinearLayout.LayoutParams(-1,-2))
        dialog.setContentView(panel)
        dialog.setCanceledOnTouchOutside(true)
        val hostWidth = host.window.decorView.width.takeIf { it > 0 } ?: host.resources.displayMetrics.widthPixels
        val width = (hostWidth - 2 * theme.dp(20)).coerceIn(1,theme.dp(520))
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setLayout(width,LayoutParams.WRAP_CONTENT)
        }
        return dialog
    }

    private fun chooseTarget(repo: String, fixedPkg: String?, candidate: HubTarget?, known: List<HubTarget>, done: () -> Unit) {
        if (fixedPkg != null || known.isEmpty()) { editTarget(repo,fixedPkg,candidate,done); return }
        val entries = known.map { it.pkg } + s(R.string.hub_new_target)
        AlertDialog.Builder(host).setTitle(R.string.hub_configure).setItems(entries.toTypedArray()) { _,n ->
            editTarget(repo,known.getOrNull(n)?.pkg,known.getOrNull(n),done)
        }.show()
    }
    private fun editTarget(repo: String,pkg: String?,existing: HubTarget?,done: () -> Unit) {
        val packageField=input(s(R.string.hub_package),pkg.orEmpty()).apply { isEnabled=pkg==null }
        val workflow=input(s(R.string.hub_workflow),existing?.workflow.orEmpty())
        val branch=input(s(R.string.hub_branch),existing?.branch ?: "main")
        val artifact=input(s(R.string.hub_artifact),existing?.artifact.orEmpty())
        val signer=input(s(R.string.hub_signer),existing?.signer.orEmpty())
        val panel=theme.column().apply { listOf(packageField,workflow,branch,artifact,signer).forEach { addView(it) } }
        val dialog=AlertDialog.Builder(host).setTitle(R.string.hub_configure).setView(ScrollView(host).apply { addView(panel) })
            .setPositiveButton(android.R.string.ok,null).setNegativeButton(android.R.string.cancel,null)
        if(existing != null && store.target(existing.repo,existing.pkg)!=null) dialog.setNeutralButton(R.string.hub_remove_target) { _,_ ->
            store.removeTarget(existing);done()
        }
        dialog.show().also { alert -> alert.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val target=runCatching { HubTarget(repo,packageField.text.toString().trim(),workflow.text.toString().trim(),branch.text.toString().trim(),
                artifact.text.toString().trim(),signer.text.toString().trim().replace(":","").lowercase(Locale.ROOT)) }.getOrNull()
            if(target==null) toast(s(R.string.hub_invalid_target)) else { store.setTarget(target); alert.dismiss();done() }
        } }
    }
    private fun build(target: HubTarget) {
        toast(s(R.string.hub_working))
        job({ HubGitHub(store.token()).builds(target) }) { result ->
            result.onFailure(::showError).onSuccess { builds ->
                val latest = builds.latest
                val usable = builds.downloadable
                val cached = store.verified(target)
                if (latest == null && cached == null) { toast(s(R.string.hub_no_build)); return@onSuccess }
                val summary = listOfNotNull(
                    latest?.let { s(R.string.hub_latest_workflow,"${it.state} · ${it.updated} · #${it.id}") },
                    usable?.let { s(R.string.hub_usable_build,"#${it.id} · ${it.updated} · ${android.text.format.Formatter.formatFileSize(host,it.bytes)}") }
                        ?: builds.lookupError?.let { s(R.string.hub_artifact_lookup_error,it) }
                        ?: s(R.string.hub_no_artifact)
                ).joinToString("\n\n")
                val dialog=AlertDialog.Builder(host).setTitle(target.pkg).setMessage(summary)
                    .setNegativeButton(android.R.string.cancel,null)
                val runToOpen = usable ?: latest
                if (cached != null) dialog.setNeutralButton(R.string.hub_install) { _,_ -> install(target) }
                else if (runToOpen != null) dialog.setNeutralButton(R.string.hub_actions) { _,_ ->
                    open("https://github.com/${target.repo}/actions/runs/${runToOpen.id}")
                }
                if(usable?.artifactId!=null) dialog.setPositiveButton(R.string.hub_download) { _,_ ->
                    if(Build.VERSION.SDK_INT>=33 && host.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED &&
                        !store.prefs.getBoolean("notification_asked",false)) {
                        store.prefs.edit().putBoolean("notification_asked",true).apply()
                        pending=target to usable
                        host.requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS),523)
                    } else download(target,usable)
                }
                dialog.show()
            }
        }
    }
    private var pending: Pair<HubTarget,HubBuild>? = null
    fun permissionResult(code: Int) { if(code==523) { pending?.let { download(it.first,it.second) };pending=null } }
    private fun download(target: HubTarget,build: HubBuild) {
        runCatching { HubDownloadService.start(host,target,build) }.onSuccess { toast(s(R.string.hub_working)) }
            .onFailure(::showError)
    }
    fun diagnostic(parent: LinearLayout) {
        val card=ui.card(parent)
        val raw=store.prefs.getString("download_status",null)
        val status=if(!HubDownloadService.active && raw=="downloading") "download_interrupted" else raw
        row(card,R.string.hub_download,status?.let { hubStatus(host,it) } ?: s(R.string.hub_no_download),"download") { redraw() }
        store.latestVerified()?.let { (saved,_) ->
            val current = store.target(saved.repo,saved.pkg) ?: saved
            if (store.verified(current) != null) row(card,R.string.hub_install,current.pkg,"download") { install(current) }
        }
    }
    private fun install(target: HubTarget) {
        if (HubDownloadService.active) { toast(s(R.string.hub_working)); return }
        val file = store.verified(target) ?: run { toast(s(R.string.hub_no_download)); return }
        if (!host.packageManager.canRequestPackageInstalls()) {
            AlertDialog.Builder(host).setMessage(R.string.hub_allow_install).setNegativeButton(android.R.string.cancel,null)
                .setPositiveButton(android.R.string.ok) { _,_ ->
                    runCatching { host.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,Uri.parse("package:${host.packageName}"))) }.onFailure(::showError)
                }.show()
        } else job({ HubApk.verify(host,file,target) }) { result ->
            result.onFailure(::showError).onSuccess {
                if (!HubDownloadService.active) runCatching { host.startActivity(HubApk.install(host,file)) }.onFailure(::showError)
            }
        }
    }
    fun settings(parent: LinearLayout) {
        val card=ui.card(parent)
        val login=store.prefs.getString("login",null)
        if(BuildConfig.PRIVATE_GITHUB_WEB_LOGIN) {
            row(card,if(login==null) R.string.hub_device else R.string.hub_web_switch,s(R.string.hub_web_note),"apps") { startWebLogin() }
        } else if(login==null) row(card,R.string.hub_device,s(R.string.hub_quick_login_note),"apps") {
            val client=configuredClientId()
            if(client!=null) requestDevice(client,true) else askClientId()
        }
        row(card,R.string.hub_account,login ?: s(R.string.hub_public),"settings") { account() }
        row(card,R.string.hub_directory,if(store.prefs.contains("download_directory")) s(R.string.hub_directory_selected)
            else s(R.string.hub_directory_default),"download") {
            AlertDialog.Builder(host).setTitle(R.string.hub_directory).setNegativeButton(android.R.string.cancel,null)
                .setNeutralButton(R.string.hub_directory_reset) { _,_ ->
                    val uri=store.prefs.getString("download_directory",null)?.let(Uri::parse)
                    uri?.let { runCatching { host.contentResolver.releasePersistableUriPermission(it,Intent.FLAG_GRANT_WRITE_URI_PERMISSION) } }
                    store.prefs.edit().remove("download_directory").apply();redraw()
                }.setPositiveButton(R.string.hub_choose) { _,_ ->
                    host.startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION),DIRECTORY)
                }.show()
        }
        row(card,R.string.hub_import,s(R.string.hub_import_note),"download") {
            host.startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("application/json"),IMPORT)
        }
    }
    fun activityResult(request: Int,result: Int,data: Intent?): Boolean {
        if(request!=IMPORT && request!=DIRECTORY) return false
        val uri=data?.data ?: return true
        if(result!=Activity.RESULT_OK) return true
        if(request==DIRECTORY) {
            runCatching {
                val flag = Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                host.contentResolver.takePersistableUriPermission(uri,flag)
                val old=store.prefs.getString("download_directory",null)?.let(Uri::parse)
                store.prefs.edit().putString("download_directory",uri.toString()).apply()
                if(old!=null && old!=uri) runCatching { host.contentResolver.releasePersistableUriPermission(old,flag) }
            }.onFailure(::showError)
            redraw()
        } else job({
            val text=(host.contentResolver.openInputStream(uri) ?: error("file")).use {
                val bytes = ByteArray(1_000_001); var used=0; while(used<bytes.size) { val n=it.read(bytes,used,bytes.size-used); if(n<0)break; used+=n }
                require(used<=1_000_000); String(bytes,0,used,Charsets.UTF_8)
            }
            store.importLegacy(text)
        }) { r -> r.onSuccess { toast(s(R.string.hub_imported,it));redraw() }.onFailure(::showError) }
        return true
    }
    private fun account() {
        val options=intArrayOf(R.string.hub_other_client,R.string.hub_token,R.string.hub_owner,R.string.hub_disconnect)
        AlertDialog.Builder(host).setTitle(R.string.hub_account).setItems(options.map { s(it) }.toTypedArray()) { _,index ->
            when(index) {
                0 -> askClientId()
                1 -> {
                    val input=input("GitHub fine-grained token",secret=true)
                    AlertDialog.Builder(host).setTitle(R.string.hub_token).setMessage(R.string.hub_token_note).setView(input)
                        .setNegativeButton(android.R.string.cancel,null).setPositiveButton(android.R.string.ok) { _,_ ->
                            val token=input.text.toString().trim()
                            val stamp=generation
                            requireLogin(token,stamp)
                        }.show()
                }
                2 -> {
                    val input=input("GitHub owner",store.prefs.getString("public_owner","yagay").orEmpty())
                    AlertDialog.Builder(host).setTitle(R.string.hub_owner).setView(input)
                        .setNegativeButton(android.R.string.cancel,null).setPositiveButton(android.R.string.ok) { _,_ ->
                            val value=input.text.toString().trim()
                            if(value.matches(Regex("[A-Za-z0-9][A-Za-z0-9-]{0,38}"))) {
                                store.prefs.edit().putString("public_owner",value).apply();reset();redraw()
                            } else toast(s(R.string.hub_invalid_target))
                        }.show()
                }
                3 -> { authTask?.cancel(true); store.disconnect();reset();redraw() }
            }
        }.show()
    }
    private fun startWebLogin() {
        if(!BuildConfig.PRIVATE_GITHUB_WEB_LOGIN) return
        if(webStarting || webSession!=null || deviceStarting || authTask?.isDone==false) {
            toast(s(R.string.hub_working)); return
        }
        webStarting=true
        val stamp=generation
        authTask=auth.submit {
            val opening=runCatching { HubWebLogin.open(BuildConfig.PRIVATE_GITHUB_CALLBACK_PORT) }
            host.runOnUiThread {
                webStarting=false
                if(!alive || stamp!=generation) {
                    opening.getOrNull()?.let { runCatching { it.close() } }
                } else {
                    opening.onSuccess { session -> presentWebLogin(session,stamp) }
                        .onFailure { toast(s(R.string.hub_web_unavailable)) }
                }
            }
        }
    }
    private fun presentWebLogin(session: HubWebLogin,stamp: Int) {
        webSession=session
        val client=HubGitHub(null)
        val page=Uri.parse(client.webAuthorizeUrl(BuildConfig.PRIVATE_GITHUB_CLIENT_ID,session))
        val prompt=AlertDialog.Builder(host).setTitle(R.string.hub_device)
            .setMessage(R.string.hub_web_waiting).setPositiveButton(R.string.hub_web_open,null)
            .setNegativeButton(android.R.string.cancel,null).create()
        fun browser() {
            runCatching { CustomTabsIntent.Builder().setShowTitle(true).build().launchUrl(host,page) }
                .recoverCatching { host.startActivity(Intent(Intent.ACTION_VIEW,page)) }
                .onFailure { prompt.dismiss();showError(it) }
        }
        prompt.setOnDismissListener {
            if(webSession===session) { cancelWeb();authTask?.cancel(true) }
        }
        prompt.show()
        prompt.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener { browser() }
        authTask=auth.submit {
            val result=runCatching {
                val callback=session.await(5*60_000L) { HubWebReturn.arm(session.returnNonce()) }
                val authCode=callback.code() ?: throw HubError("web_" + callback.error())
                client.exchangeWebCode(BuildConfig.PRIVATE_GITHUB_CLIENT_ID,BuildConfig.PRIVATE_GITHUB_CLIENT_SECRET,session,authCode)
            }
            host.runOnUiThread {
                if(webSession!==session) {
                    if(prompt.isShowing) prompt.dismiss()
                    return@runOnUiThread
                }
                webSession=null
                if(prompt.isShowing)prompt.dismiss()
                if(!alive || stamp!=generation)return@runOnUiThread
                result.onSuccess { requireLogin(it,stamp) }.onFailure {
                    if(code(it)=="web_timeout") toast(s(R.string.hub_web_expired))
                    else if(code(it)!="web_cancelled") showError(it)
                }
            }
        }
        browser()
    }
    private fun askClientId() {
        val field=input("GitHub App Client ID",configuredClientId().orEmpty())
        val alert=AlertDialog.Builder(host).setTitle(R.string.hub_other_client).setMessage(R.string.hub_device_note).setView(field)
            .setNegativeButton(android.R.string.cancel,null).setPositiveButton(android.R.string.ok,null).show()
        alert.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val id=HubRules.clientId(field.text.toString())
            if(id==null) { field.error=s(R.string.hub_client_invalid); return@setOnClickListener }
            alert.dismiss()
            requestDevice(id,true)
        }
    }
    private fun requestDevice(client: String,openBrowser: Boolean) {
        if(webStarting || webSession!=null || deviceStarting || authTask?.isDone==false) { toast(s(R.string.hub_working));return }
        deviceStarting=true
        val stamp=generation
        job({ HubGitHub(null).startDevice(client) }) { r ->
            deviceStarting=false
            if(stamp==generation) r.onSuccess { authenticate(it,openBrowser) }.onFailure(::showError)
        }
    }
    private fun openDeviceVerification(userCode: String) {
        val clip=ClipData.newPlainText("GitHub",userCode)
        clip.description.extras=PersistableBundle().apply { putBoolean(ClipDescription.EXTRA_IS_SENSITIVE,true) }
        runCatching {
            (host.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(clip)
        }.onSuccess { toast(s(R.string.hub_device_clipboard)) }
        runCatching { host.startActivity(Intent(Intent.ACTION_VIEW,Uri.parse("https://github.com/login/device"))) }
            .onFailure(::showError)
    }
    private fun authenticate(code: HubDeviceCode,openBrowser: Boolean) {
        authTask?.cancel(true)
        val stamp=generation
        val prompt=AlertDialog.Builder(host).setTitle(R.string.hub_device).setMessage(s(R.string.hub_device_code,code.user))
            .setNegativeButton(android.R.string.cancel,null).setPositiveButton(R.string.hub_open_github,null).create()
        val launchNow=openBrowser && host.hasWindowFocus()
        prompt.setOnDismissListener { authTask?.cancel(true) }
        prompt.show()
        prompt.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            openDeviceVerification(code.user)
        }
        authTask=auth.submit {
            val r=runCatching { HubGitHub(null).waitDevice(code) }
            host.runOnUiThread {
                if(!alive || !prompt.isShowing || stamp!=generation) return@runOnUiThread
                prompt.dismiss()
                r.onSuccess { token ->
                    store.prefs.edit().putString("github_client_id",code.client).apply()
                    requireLogin(token,stamp)
                }.onFailure(::showError)
            }
        }
        if(launchNow) openDeviceVerification(code.user)
    }
    private fun requireLogin(token: String,stamp:Int) {
        job({ require(token.length in 10..1024 && token.matches(Regex("[A-Za-z0-9_-]+"))); HubGitHub(token).identity() }) { r ->
            if(stamp == generation) r.onFailure(::showError).onSuccess { name ->
                runCatching { store.setToken(token,name) }.onSuccess { reset();redraw() }.onFailure(::showError)
            }
        }
    }
}
