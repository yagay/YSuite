package com.yagay.ysuite.dynamic

import android.content.Context
import android.os.Environment
import android.os.SystemClock
import com.explorer.fileexplorer.core.data.DiagnosticLog
import com.explorer.fileexplorer.core.model.*
import com.explorer.fileexplorer.core.network.*
import com.explorer.fileexplorer.core.network.ftp.FtpFileRepository
import com.explorer.fileexplorer.core.network.sftp.*
import com.explorer.fileexplorer.core.network.smb.SmbFileRepository
import com.explorer.fileexplorer.core.network.webdav.WebDavFileRepository
import com.yagay.common.sdk.YCommonAndroid
import com.yagay.ysuite.dynamic.network.*
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import org.json.JSONArray
import org.json.JSONObject

/** Generic host-owned remote filesystem. No plugin implementation or fixed plugin IDs. */
internal object HostNetworkOperations {
    private const val MAX_BYTES=512L*1024*1024
    private const val TTL=15L*60*1000
    private class Session(val repository: NetworkFileRepository,val protocol: Protocol,val root:String){
        val revoked=AtomicBoolean()
        @Volatile var touched=SystemClock.elapsedRealtime()
    }
    private data class Challenge(val id:String,val key:SftpHostKeyChallenge,val time:Long)
    private val sessions=ConcurrentHashMap<String,Session>()
    private val challenges=ConcurrentHashMap<String,Challenge>()
    private val connecting=ConcurrentHashMap.newKeySet<String>()
    private val cleaner=Executors.newSingleThreadScheduledExecutor().apply{
        scheduleWithFixedDelay({
            val now=SystemClock.elapsedRealtime()
            sessions.forEach { (owner,s)->if(now-s.touched>TTL) close(owner,s) }
            challenges.entries.removeIf{ now-it.value.time>120_000 }
        },1,1,TimeUnit.MINUTES)
    }

    private fun owner(e:PluginCatalog.Entry)=e.pkg()+":"+e.id()+":"+e.epoch()+":"+e.version()
    private fun reply(status:String,payload:String="")=HostOperations.Result(status,payload)
    private fun close(owner:String,s:Session){
        s.revoked.set(true);sessions.remove(owner,s)
        synchronized(s){runCatching{runBlocking{withTimeout(30_000){s.repository.disconnect()}}}}
    }
    @JvmStatic fun revoke(entry:PluginCatalog.Entry){
        val key=owner(entry);challenges.remove(key)
        sessions[key]?.let { s->s.revoked.set(true);cleaner.execute{close(key,s)} }
    }
    @JvmStatic fun discardStale(context:Context){
        cleaner.execute{
            val catalog=PluginCatalog(context)
            val current=catalog.scan().filter{catalog.enabled(it)}.map(::owner).toSet()
            sessions.forEach{(key,s)->if(key !in current)close(key,s)}
            challenges.keys.removeIf{it !in current}
        }
    }

    private fun relative(raw:String):String {
        require(raw.length<=1024&&!raw.contains('\\')&&!raw.contains(':')&&!raw.contains('%')&&!raw.contains('?')&&!raw.contains('#'))
        require(raw.none{it.isISOControl()})
        val trimmed=raw.trim('/')
        if(trimmed.isEmpty())return ""
        require(trimmed.split('/').all{it.isNotBlank()&&it!="."&&it!=".."})
        return trimmed
    }
    private fun itemName(name:String):String {
        require(name.isNotBlank()&&!name.contains('/')&&relative(name)==name)
        return name
    }
    private fun remote(s:Session,raw:String):String{
        val p=relative(raw)
        return if(s.protocol==Protocol.WEBDAV)p else ("/"+listOf(s.root,p).filter{it.isNotEmpty()}.joinToString("/"))
    }
    private fun fileJson(item:FileItem,path:String)=JSONObject().put("name",item.name).put("path",path)
        .put("directory",item.isDirectory).put("size",item.size).put("modified",item.lastModified).put("symlink",item.isSymlink)
    private fun join(base:String,name:String)=listOf(base,itemName(name)).filter{it.isNotEmpty()}.joinToString("/")
    private fun valid(context:Context,entry:PluginCatalog.Entry):Boolean{
        val catalog=PluginCatalog(context)
        return catalog.find(entry.pkg())==entry&&catalog.enabled(entry)
    }

    private val profileLock=Any()
    private fun profileStore(context:Context,entry:PluginCatalog.Entry):YFilesNetworkStore{
        val id=java.security.MessageDigest.getInstance("SHA-256").digest((entry.id()+":"+entry.epoch()).toByteArray()).joinToString(""){"%02x".format(it)}
        return YFilesNetworkStore(context,"net_profiles_v1."+entry.pkg()+"."+id)
    }
    private fun publicProfile(p:YFilesNetworkProfile)=JSONObject().put("id",p.id).put("name",p.name).put("protocol",if(p.protocol==YFilesNetworkProtocol.WebDAV)"WEBDAV" else p.protocol.name)
        .put("host",p.host).put("port",p.port).put("root",p.remotePath).put("share",p.shareName).put("hasPrivateKey",p.privateKeyPem.isNotEmpty())
    @JvmStatic fun profileSummary(context:Context,entry:PluginCatalog.Entry,id:String):String{
        return synchronized(profileLock){if(!valid(context,entry))return@synchronized "Unavailable";val p=profileStore(context,entry).profile(id)?:return@synchronized "Unavailable";"${p.name}: ${p.protocol} ${p.host}:${p.port}"}
    }
    @JvmStatic fun clearStale(context:Context){
        context.cacheDir.listFiles()?.filter{it.isFile&&it.name.startsWith("suite-sshkey-")&&it.name.endsWith(".tmp")}?.forEach{it.delete()}
    }
    /** User-selected SAF document is read by the host only. Never return key bytes to a plugin. */
    @JvmStatic fun importKey(context:Context,entry:PluginCatalog.Entry,id:String,uri:android.net.Uri):HostOperations.Result{
        try{
            require(entry.capabilities().contains("NETWORK")&&valid(context,entry)&&uri.scheme=="content")
            val bytes=context.contentResolver.openInputStream(uri)?.use{input->
                val out=java.io.ByteArrayOutputStream();val buffer=ByteArray(4096)
                while(true){val n=input.read(buffer);if(n<0)break;require(out.size()+n<=65536);out.write(buffer,0,n)}
                out.toByteArray()
            }?:return reply("KEY_UNAVAILABLE")
            try{
                require(bytes.size in 1..65536)
                val pem=bytes.toString(Charsets.UTF_8).trim()
                require(pem.startsWith("-----BEGIN ")&&pem.contains("PRIVATE KEY-----")&&pem.contains("-----END ")&&!pem.contains('\u0000'))
                synchronized(profileLock){
                    if(!valid(context,entry))return reply("PLUGIN_NOT_AUTHORIZED")
                    val store=profileStore(context,entry);val profile=store.profile(id)?:return reply("PROFILE_NOT_FOUND")
                    if(profile.protocol!=YFilesNetworkProtocol.SFTP)return reply("NOT_SFTP")
                    store.save(profile.copy(privateKeyPem=pem+"\n"))
                }
                return reply("COMPLETED")
            }finally{bytes.fill(0)}
        }catch(e:Exception){return reply("FAILED",e.javaClass.simpleName)}
    }
    @JvmStatic fun run(context:Context,entry:PluginCatalog.Entry,op:String,input:String):HostOperations.Result=runInternal(context,entry,op,input,null,MAX_BYTES)
    internal fun transfer(context:Context,entry:PluginCatalog.Entry,op:String,input:String,staging:File,limit:Long):HostOperations.Result{
        require(op=="net_download"||op=="net_upload")
        return runInternal(context,entry,op,input,staging,limit)
    }
    private fun runInternal(context:Context,entry:PluginCatalog.Entry,op:String,input:String,staging:File?,limit:Long):HostOperations.Result{
        val key=owner(entry)
        try{
            var args=JSONObject(input.ifBlank{"{}"})
            var privateKeyPem=""
            if(!valid(context,entry))return reply("PLUGIN_NOT_AUTHORIZED")
            if(op.startsWith("net_profile_")) synchronized(profileLock){
                val store=profileStore(context,entry)
                when(op){
                    "net_profile_list"->return reply("COMPLETED",JSONArray(store.profiles().map(::publicProfile)).toString())
                    "net_profile_delete"->{store.delete(args.getString("id"));return reply("COMPLETED")}
                    "net_profile_key_remove"->{
                        val p=store.profile(args.getString("id"))?:return reply("PROFILE_NOT_FOUND")
                        store.save(p.copy(privateKeyPem=""));return reply("COMPLETED")
                    }
                    "net_profile_save"->{
                        val protocol=Protocol.valueOf(args.getString("protocol"))
                        val host=args.getString("host"); require(host.length in 1..253&&host.matches(Regex("[A-Za-z0-9.:-]+"))&&!host.contains(".."))
                        val port=args.optInt("port",protocol.defaultPort);require(port in 1..65535)
                        val name=args.getString("name");require(name.isNotBlank()&&name.length<=100&&name.none{it.isISOControl()})
                        val root=relative(args.optString("root"));val share=args.optString("share");if(protocol==Protocol.SMB)itemName(share)
                        val user=args.optString("username");val password=args.optString("password");require(user.length<=256&&password.length<=1024&&user.none{it.isISOControl()})
                        val p=YFilesNetworkProfile(name=name,protocol=if(protocol==Protocol.WEBDAV)YFilesNetworkProtocol.WebDAV else YFilesNetworkProtocol.valueOf(protocol.name),host=host,port=port,username=user,password=password,shareName=share,remotePath=root)
                        store.save(p);return reply("COMPLETED",p.id)
                    }
                    else->return reply("UNSUPPORTED")
                }
            }
            if(op=="net_connect"&&args.has("profile")){
                val p=synchronized(profileLock){profileStore(context,entry).profile(args.getString("profile"))}?:return reply("PROFILE_NOT_FOUND")
                privateKeyPem=p.privateKeyPem
                args=publicProfile(p).put("username",p.username).put("password",p.password)
            }
            if(op=="net_trust"){
                val pending=challenges[key]?:return reply("NO_HOST_KEY_CHALLENGE")
                if(pending.id!=args.optString("challenge")||pending.key.fingerprintSha256!=args.optString("fingerprint")||
                    SystemClock.elapsedRealtime()-pending.time>120_000||pending.key.isChangedKey||!valid(context,entry))return reply("HOST_KEY_REJECTED")
                SftpKnownHostsStore(context).trust(pending.key);challenges.remove(key,pending)
                return reply("HOST_KEY_TRUSTED_RECONNECT")
            }
            if(op=="net_connect"){
                if(!connecting.add(key))return reply("BUSY")
                try{
                    if(sessions.size>=16&&!sessions.containsKey(key))return reply("CONNECTION_LIMIT")
                    sessions[key]?.let{close(key,it)}
                    val protocol=Protocol.valueOf(args.getString("protocol"))
                    val host=args.getString("host")
                    require(host.length in 1..253&&host.matches(Regex("[A-Za-z0-9.:-]+"))&&!host.contains(".."))
                    val port=args.optInt("port",protocol.defaultPort);require(port in 1..65535)
                    val root=relative(args.optString("root"))
                    val username=args.optString("username");val password=args.optString("password")
                    require(username.length<=256&&password.length<=1024&&username.none{it.isISOControl()})
                    val share=args.optString("share")
                    if(protocol==Protocol.SMB)itemName(share)
                    val repository=when(protocol){
                        Protocol.FTP,Protocol.FTPS->FtpFileRepository()
                        Protocol.SFTP->SftpFileRepository(SftpKnownHostsStore(context),DiagnosticLog())
                        Protocol.SMB->SmbFileRepository()
                        Protocol.WEBDAV->WebDavFileRepository()
                    }
                    val temporaryKey=if(protocol==Protocol.SFTP&&privateKeyPem.isNotEmpty())File.createTempFile("suite-sshkey-",".tmp",context.cacheDir)else null
                    val failure=try{
                        if(temporaryKey!=null){temporaryKey.writeText(privateKeyPem);privateKeyPem=""}
                        val connection=NetworkConnection(name="remote",protocol=protocol,host=host,port=port,username=username,password=password,
                        shareName=share,remotePath=if(protocol==Protocol.WEBDAV)"/"+root else "/",privateKeyPath=temporaryKey?.absolutePath?:"",useTls=protocol==Protocol.WEBDAV||protocol==Protocol.FTPS)
                        runBlocking{withTimeout(60_000){repository.connect(connection)}}.exceptionOrNull()
                    }finally{temporaryKey?.delete()}
                    if(failure!=null){
                        val challenge=failure.sftpHostKeyChallengeOrNull()
                        if(challenge!=null){
                            val pending=Challenge(UUID.randomUUID().toString(),challenge,SystemClock.elapsedRealtime());challenges[key]=pending
                            return reply(if(challenge.isChangedKey)"HOST_KEY_CHANGED" else "HOST_KEY_UNKNOWN",
                                JSONObject().put("challenge",pending.id).put("fingerprint",challenge.fingerprintSha256)
                                    .put("host",challenge.hostname).put("port",challenge.port).toString())
                        }
                        throw failure
                    }
                    val s=Session(repository,protocol,root)
                    if(!valid(context,entry)){close(key,s);return reply("PLUGIN_NOT_AUTHORIZED")}
                    sessions[key]=s;if(!valid(context,entry)){close(key,s);return reply("PLUGIN_NOT_AUTHORIZED")};challenges.remove(key);return reply("COMPLETED")
                }finally{connecting.remove(key)}
            }
            val s=sessions[key]?:return reply("NOT_CONNECTED")
            if(op=="net_disconnect"){close(key,s);return reply("COMPLETED")}
            synchronized(s){
                if(s.revoked.get()||!valid(context,entry))return reply("PLUGIN_NOT_AUTHORIZED")
                s.touched=SystemClock.elapsedRealtime()
                try{return runBlocking{withTimeout(180_000){operate(s,entry,op,args,staging,limit)}}}
                finally{s.touched=SystemClock.elapsedRealtime()}
            }
        }catch(e:Exception){
            // Never export credentials, raw endpoints, or exception bodies to logs.
            val kind=if(e is RepositoryException)e.error.kind.name else e.javaClass.simpleName
            YCommonAndroid.get().log(5,"Remote filesystem: "+op+" "+kind,null)
            return reply("FAILED",kind)
        }catch(e:LinkageError){
            YCommonAndroid.get().log(5,"Remote filesystem backend unavailable",null);return reply("BACKEND_UNAVAILABLE")
        }
    }

    private suspend fun operate(s:Session,entry:PluginCatalog.Entry,op:String,a:JSONObject,staging:File?,limit:Long):HostOperations.Result{
        val repo=s.repository
        val path=relative(a.optString("path"))
        val target=remote(s,path)
        fun check(){if(s.revoked.get())throw IOException("Revoked")}
        fun requireFilePath(){require(path.isNotEmpty())}
        fun local(relative:String):java.nio.file.Path{
            require(entry.capabilities().contains("ALL_FILES")&&Environment.isExternalStorageManager())
            return HostFileOperations.resolve(Environment.getExternalStorageDirectory().canonicalFile,relative)
        }
        fun progress(done:Long,total:Long){check();if(done>limit||total>limit)throw IOException("Transfer limit")}
        check()
        when(op){
            "net_list"->{
                val files=repo.listFiles(target).first()
                val offset=a.optInt("offset",0).coerceAtLeast(0)
                val arr=JSONArray()
                for(item in files.drop(offset).take(150)){
                    try{arr.put(fileJson(item,join(path,item.name)))}catch(_:IllegalArgumentException){}
                }
                return reply("COMPLETED",JSONObject().put("items",arr).put("next",if(offset.toLong()+150<files.size)offset+150 else -1).toString())
            }
            "net_info"->{val item=repo.getFileInfo(target)?:return reply("NOT_FOUND");return reply("COMPLETED",fileJson(item,path).toString())}
            "net_size"->{return reply("COMPLETED",repo.calculateSize(listOf(target)).toString())}
            "net_checksum"->{requireFilePath();return reply("COMPLETED",repo.getChecksum(target,"SHA-256"))}
            "net_search"->{
                val q=a.getString("query");require(q.length in 1..128)
                val items=repo.search(target,q,false,false).take(150).toList()
                val results=JSONArray()
                val base=if(s.protocol==Protocol.WEBDAV)"" else s.root
                for(item in items){
                    try{
                        val absolute=relative(item.path)
                        val localPath=if(base.isEmpty())absolute else {
                            if(!absolute.startsWith(base+"/"))continue
                            absolute.removePrefix(base+"/")
                        }
                        if(path.isNotEmpty()&&!localPath.startsWith(path+"/"))continue
                        if(localPath.isEmpty())continue
                        results.put(fileJson(item,localPath))
                    }catch(_:IllegalArgumentException){}
                }
                return reply("COMPLETED",results.toString())
            }
            "net_mkdir"->{requireFilePath();repo.createDirectory(target).getOrThrow()}
            "net_delete"->{requireFilePath();repo.deleteFiles(listOf(target)){check()}.getOrThrow()}
            "net_rename"->{
                requireFilePath();val name=itemName(a.getString("name"))
                val dest=remote(s,join(path.substringBeforeLast('/',""),name))
                if(repo.exists(dest))return reply("CONFLICT")
                repo.rename(target,name).getOrThrow()
            }
            "net_copy","net_move"->{
                requireFilePath();val dest=remote(s,relative(a.getString("destination")))
                require(dest!=target&&!dest.startsWith(target.trimEnd('/')+"/"))
                val count=if(op=="net_copy")repo.copyFiles(listOf(target),dest,ConflictResolution.SKIP,null){_,_,_->check()}.getOrThrow()
                    else repo.moveFiles(listOf(target),dest,ConflictResolution.SKIP,null){_,_,_->check()}.getOrThrow()
                return reply(if(count>0)"COMPLETED" else "SKIPPED",count.toString())
            }
            "net_download"->{
                requireFilePath();val dest=staging?.toPath()?:local(a.getString("local"))
                if(Files.exists(dest))return reply("CONFLICT")
                val info=repo.getFileInfo(target)?:return reply("NOT_FOUND")
                require(!info.isDirectory&&!info.isSymlink&&info.size in 0..limit)
                val tmp=Files.createTempFile(dest.parent,".ysuite-net-",".part")
                try{repo.download(target,tmp.toString(),::progress).getOrThrow();check()
                    if(Files.size(tmp)!=info.size)throw IOException("Size mismatch")
                    Files.move(tmp,dest)
                }finally{Files.deleteIfExists(tmp)}
            }
            "net_upload"->{
                requireFilePath();val source=staging?.toPath()?:local(a.getString("local"))
                require(Files.isRegularFile(source)&&Files.size(source)<=limit)
                if(repo.exists(target))return reply("CONFLICT")
                val parent=path.substringBeforeLast('/',"")
                val tempName=".ysuite-"+UUID.randomUUID().toString().replace("-","")+".part"
                val temp=remote(s,join(parent,tempName))
                try{
                    repo.upload(source.toString(),temp,::progress).getOrThrow();check()
                    if(repo.getFileInfo(temp)?.size!=Files.size(source))throw IOException("Size mismatch")
                    if(repo.exists(target))return reply("CONFLICT")
                    repo.rename(temp,path.substringAfterLast('/')).getOrThrow()
                }finally{runCatching{if(repo.exists(temp))repo.deleteFiles(listOf(temp))}}
            }
            else->return reply("UNSUPPORTED")
        }
        return reply("COMPLETED")
    }
}
