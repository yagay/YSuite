package com.yagay.ysuite.dynamic

import android.content.Context
import android.os.Environment
import android.os.SystemClock
import com.yagay.ysuite.dynamic.cloud.*
import com.yagay.common.sdk.YCommonAndroid
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import org.json.JSONArray
import org.json.JSONObject

/** Host-owned cloud account sessions. The original provider algorithms use standard Kotlin Result. */
internal object HostCloudOperations {
    private const val MAX_UPLOAD=128L*1024*1024
    private const val MAX_DOWNLOAD=512L*1024*1024
    private const val TTL=30L*60*1000
    private class Session(val key:String, val entry:PluginCatalog.Entry,val context:Context) {
        val revoked=AtomicBoolean(false)
        val profiles=CloudProfiles(context,storageScope(entry))
        @Volatile var touched=SystemClock.elapsedRealtime()
        val client=OkHttpClient.Builder().followRedirects(false).followSslRedirects(false)
            .connectTimeout(15,TimeUnit.SECONDS).readTimeout(30,TimeUnit.SECONDS)
            .callTimeout(60,TimeUnit.SECONDS).addInterceptor { chain ->
                if(revoked.get()||!authorized(context,entry))throw IOException("Revoked")
                chain.proceed(chain.request())
            }.build()
        fun discard() { revoked.set(true);client.dispatcher.cancelAll() }
    }
    private val sessions=ConcurrentHashMap<String,Session>()
    private val operationLocks=Array(32){Any()}
    private fun lock(scope:String)=operationLocks[(scope.hashCode() and Int.MAX_VALUE)%operationLocks.size]
    private val executor=Executors.newSingleThreadScheduledExecutor().apply {
        scheduleWithFixedDelay({
            val now=SystemClock.elapsedRealtime()
            sessions.values.forEach { if(now-it.touched>TTL) close(it) }
        },1,1,TimeUnit.MINUTES)
    }
    private fun storageScope(e:PluginCatalog.Entry):String {
        val id=java.security.MessageDigest.getInstance("SHA-256").digest((e.id()+":"+e.epoch()).toByteArray()).joinToString(""){"%02x".format(it)}
        return "cloud_profiles_v1."+e.pkg()+"."+id
    }
    private fun key(e:PluginCatalog.Entry)=e.pkg()+":"+e.id()+":"+e.epoch()+":"+e.version()
    private fun authorized(context:Context,e:PluginCatalog.Entry):Boolean {
        val catalog=PluginCatalog(context)
        return catalog.find(e.pkg())==e&&catalog.enabled(e)
    }
    private fun close(s:Session) {
        s.discard();sessions.remove(s.key,s)
        // Persisted credentials are installation-scoped and inaccessible until re-enabled.
    }
    @JvmStatic fun clearStale(context:Context) {
        context.cacheDir.listFiles()?.filter { it.isDirectory && it.name.startsWith("cloud-operation-") }?.forEach { it.deleteRecursively() }
    }
    @JvmStatic fun removePackage(context:Context,pkg:String) {
        if(!pkg.matches(Regex("[A-Za-z0-9_]+(\\.[A-Za-z0-9_]+)+")))return
        executor.execute {
            // Package broadcasts are hints. Verify absence before deleting credentials.
            try { context.packageManager.getPackageInfo(pkg,0);return@execute }
            catch(_:android.content.pm.PackageManager.NameNotFoundException) {}
            val prefixes=listOf("cloud_profiles_v1."+pkg+".","net_profiles_v1."+pkg+".")
            sessions.values.filter{it.entry.pkg()==pkg}.forEach(::close)
            val dir=File(context.applicationInfo.dataDir,"shared_prefs")
            dir.listFiles()?.filter{prefixes.any{prefix->it.name.startsWith(prefix)&&it.name.removePrefix(prefix).matches(Regex("[0-9a-f]{64}\\.xml"))}}?.forEach {
                val name=it.name.removeSuffix(".xml")
                synchronized(lock(name)) {
                    try { context.packageManager.getPackageInfo(pkg,0);return@execute }
                    catch(_:android.content.pm.PackageManager.NameNotFoundException) {}
                    runCatching {
                        context.deleteSharedPreferences(name)
                        java.security.KeyStore.getInstance("AndroidKeyStore").apply{load(null);deleteEntry(name)}
                    }
                }
            }
        }
    }
    @JvmStatic fun revoke(entry:PluginCatalog.Entry){ sessions[key(entry)]?.let(::close) }
    @JvmStatic fun discardStale(context:Context){ executor.execute { sessions.values.forEach { if(!authorized(context,it.entry))close(it) } } }
    private fun reply(code:String,payload:String="")=HostOperations.Result(code,payload)
    private fun node(n:YFileNode)=JSONObject().put("path",n.ref.path).put("name",n.name).put("directory",n.type==YFileType.Directory).put("size",n.sizeBytes?:-1).put("modified",n.modifiedAtMillis?:-1)
    private fun name(s:String):String { require(s.length in 1..200 && s!="."&&s!=".."&&s.none{it.isISOControl()||it=='/'||it=='\\'}); return s }
    private fun path(s:String):YFileRef { require(s.length<=2048&&s.none{it.isISOControl()});return YFileRef(CloudFileProvider.PROVIDER_ID,s) }
    private fun local(e:PluginCatalog.Entry, p:String):java.nio.file.Path {
        require(e.capabilities().contains("ALL_FILES")&&Environment.isExternalStorageManager())
        return HostFileOperations.resolve(Environment.getExternalStorageDirectory().canonicalFile,p)
    }
    @JvmStatic fun run(context:Context,entry:PluginCatalog.Entry,op:String,input:String):HostOperations.Result=runInternal(context,entry,op,input,null,MAX_DOWNLOAD)
    internal fun transfer(context:Context,entry:PluginCatalog.Entry,op:String,input:String,staging:File,limit:Long):HostOperations.Result{
        require(op=="cloud_download"||op=="cloud_upload")
        return runInternal(context,entry,op,input,staging,limit)
    }
    private fun runInternal(context:Context,entry:PluginCatalog.Entry,op:String,input:String,staging:File?,limit:Long):HostOperations.Result {
        try {
            if(!authorized(context,entry))return reply("PLUGIN_NOT_AUTHORIZED")
            val a=JSONObject(input.ifBlank{"{}"})
            val k=key(entry)
            val session = sessions[k] ?: run {
                if(sessions.size>=16)return reply("SESSION_LIMIT")
                sessions.computeIfAbsent(k){Session(k,entry,context.applicationContext)}
            }
            synchronized(lock(storageScope(entry))) { synchronized(session) {
                if(session.revoked.get()||!authorized(context,entry)){close(session);return reply("PLUGIN_NOT_AUTHORIZED")}
                session.touched=SystemClock.elapsedRealtime()
                val cache=Files.createTempDirectory(context.cacheDir.toPath(),"cloud-operation-").toFile()
                try {
                    val provider=CloudFileProvider(session.profiles,session.client,cache)
                    return runBlocking { withTimeout(180_000) {
                        operation(provider,session,op,a,staging,limit)
                    } }
                } finally { cache.deleteRecursively();session.touched=SystemClock.elapsedRealtime() }
            } }
        } catch(e:Exception) {
            val code=if(e is CloudFailure)e.code else e.javaClass.simpleName
            YCommonAndroid.get().log(5,"Cloud operation "+op+" "+code,null)
            return reply("FAILED",code)
        } catch(e:LinkageError){ return reply("BACKEND_UNAVAILABLE") }
    }
    private suspend fun operation(p:CloudFileProvider,s:Session,op:String,a:JSONObject,staging:File?,limit:Long):HostOperations.Result {
        val ref=path(a.optString("path").ifBlank{p.root().path})
        fun mutableRef(){require(!p.isAccountRoot(ref))}
        fun active(){if(s.revoked.get()||!authorized(s.context,s.entry))throw IOException("Revoked")}
        suspend fun conflict(parent:YFileRef,name:String):Boolean =
            p.list(parent,YFileQuery(showHidden=true,maxResults=2000)).getOrThrow().any{it.name.equals(name,ignoreCase=true)}
        when(op){
            "cloud_add" -> {
                val token=a.getString("token");require(token.length in 1..3000&&token.none{it.isWhitespace()||it.isISOControl()})
                val profile=YFilesCloudProfile(name=name(a.getString("name")),kind=YFilesCloudKind.valueOf(a.getString("kind")),accessToken=token)
                p.test(profile).getOrThrow();p.saveProfile(profile)
                return reply("COMPLETED",profile.id)
            }
            "cloud_forget" -> {p.deleteProfile(a.getString("id"));return reply("COMPLETED")}
            "cloud_list","cloud_search" -> {
                val q=if(op=="cloud_search")a.getString("query").also{require(it.length in 1..128)} else ""
                if(ref!=p.root())p.stat(ref).getOrThrow()
                val nodes=p.list(ref,YFileQuery(text=q,recursive=op=="cloud_search",showHidden=true,maxResults=2000)).getOrThrow()
                val offset=a.optInt("offset",0).coerceIn(0,2000)
                val arr=JSONArray();nodes.drop(offset).take(40).forEach{arr.put(node(it))}
                return reply("COMPLETED",JSONObject().put("items",arr).put("next",if(offset+40<nodes.size) offset+40 else -1).put("parent",p.parent(ref)?.path?:p.root().path).toString())
            }
            "cloud_info" -> return reply("COMPLETED",node(p.stat(ref).getOrThrow()).toString())
            "cloud_mkdir","cloud_create","cloud_upload" -> {
                require(ref!=p.root())
                val name=name(a.getString("name"))
                if(conflict(ref,name))return reply("CONFLICT")
                if(op=="cloud_mkdir")return reply("COMPLETED",node(p.createDirectory(ref,name).getOrThrow()).toString())
                if(op=="cloud_create")return reply("COMPLETED",node(p.createFile(ref,name).getOrThrow()).toString())
                val local=staging?.toPath()?:local(s.entry,a.getString("local"))
                require(Files.isRegularFile(local)&&Files.size(local)<=minOf(MAX_UPLOAD,limit))
                val expected=Files.size(local)
                val created=p.createFile(ref,name).getOrThrow()
                try{
                    p.uploadFrom(created.ref,local.toFile(),expected,::active)
                    active()
                    val uploaded=p.stat(created.ref).getOrThrow()
                    require(uploaded.sizeBytes==expected)
                    return reply("COMPLETED",node(uploaded).toString())
                }catch(e:Exception){return reply("PARTIAL_CREATED",node(created).toString())}
            }
            "cloud_download" -> {
                mutableRef();val source=p.stat(ref).getOrThrow()
                require(source.type==YFileType.File&&(source.sizeBytes?:-1) in 0L..minOf(MAX_DOWNLOAD,limit))
                val target=staging?.toPath()?:local(s.entry,a.getString("local"))
                if(Files.exists(target))return reply("CONFLICT")
                val temp=Files.createTempFile(target.parent,".ysuite-cloud-",".part")
                try {
                    p.downloadTo(ref,temp.toFile(),source.sizeBytes!!,::active)
                    require(Files.size(temp)==source.sizeBytes)
                    active()
                    Files.move(temp,target)
                } finally { Files.deleteIfExists(temp) }
            }
            "cloud_delete" -> {mutableRef();p.delete(ref).getOrThrow()}
            "cloud_rename" -> {mutableRef();val n=name(a.getString("name"));p.stat(ref).getOrThrow();val parent=p.parent(ref)?:return reply("PARENT_UNKNOWN");if(conflict(parent,n))return reply("CONFLICT");return reply("COMPLETED",node(p.rename(ref,n).getOrThrow()).toString())}
            "cloud_copy","cloud_move" -> {
                mutableRef()
                val dest=path(a.getString("destination"));require(dest!=p.root()&&dest!=ref)
                val n=name(a.getString("name"));if(conflict(dest,n))return reply("CONFLICT")
                val result=if(op=="cloud_copy")p.copy(ref,dest,n,false) else p.move(ref,dest,n,false)
                return reply("COMPLETED",node(result.getOrThrow()).toString())
            }
            else -> return reply("UNSUPPORTED")
        }
        return reply("COMPLETED")
    }
}
