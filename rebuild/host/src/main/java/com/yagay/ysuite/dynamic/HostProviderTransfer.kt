package com.yagay.ysuite.dynamic

import android.content.Context
import java.io.File
import java.nio.file.Files
import java.util.concurrent.atomic.AtomicBoolean
import org.json.JSONArray
import org.json.JSONObject

/** Explicit cross-provider file copy. An internal staging File is never supplied
 * by the plugin or accessible through the public operation protocol.
 * Sequential batch, no source deletion, bounded private cache. */
internal object HostProviderTransfer {
    private const val MAX_TOTAL=128L*1024*1024
    private val busy=AtomicBoolean(false)
    @JvmStatic fun clearStale(context:Context){
        context.cacheDir.listFiles()?.filter{it.isDirectory&&it.name.startsWith("suite-cross-copy-")}?.forEach{it.deleteRecursively()}
    }
    private fun allowed(context:Context,e:PluginCatalog.Entry):Boolean{
        val catalog=PluginCatalog(context)
        return e.capabilities().contains("NETWORK")&&catalog.find(e.pkg())==e&&catalog.enabled(e)
    }
    @JvmStatic fun run(context:Context,e:PluginCatalog.Entry,input:String):HostOperations.Result{
        if(!busy.compareAndSet(false,true))return HostOperations.Result("BUSY","")
        try{
            if(!allowed(context,e))return HostOperations.Result("PLUGIN_NOT_AUTHORIZED","")
            val items=JSONObject(input).getJSONArray("items");require(items.length() in 1..4)
            // Validate all structural fields before any provider action.
            val plan=(0 until items.length()).map{index->
                val item=items.getJSONObject(index)
                val direction=item.getString("direction");require(direction in setOf("net_to_cloud","cloud_to_net","cloud_to_cloud"))
                val net=if(direction=="cloud_to_cloud")item.getString("source") else item.getString("net");val cloud=item.getString("cloud");val name=item.optString("name")
                require(net.isNotBlank()&&cloud.isNotBlank()&&net.length<=(if(direction=="cloud_to_cloud")2048 else 1024)&&cloud.length<=2048&&name.length<=200)
                require(listOf(net,cloud,name).all{v->v.none{it.isISOControl()}})
                if(direction!="cloud_to_net")require(name.isNotBlank()&&name!="."&&name!=".."&&!name.contains('/')&&!name.contains('\\'))
                Triple(direction,JSONObject().put("path",net),JSONObject().put("path",cloud).put("name",name))
            }
            val results=JSONArray();var total=0L;var completed=0
            for((index,item) in plan.withIndex()){
                if(!allowed(context,e)){
                    results.put(JSONObject().put("index",index).put("status","PLUGIN_NOT_AUTHORIZED"));continue
                }
                val dir=Files.createTempDirectory(context.cacheDir.toPath(),"suite-cross-copy-").toFile()
                try{
                    val staged=File(dir,"data");val remaining=MAX_TOTAL-total
                    if(remaining<=0){results.put(JSONObject().put("index",index).put("status","BATCH_SIZE_LIMIT"));continue}
                    val (direction,net,cloud)=item
                    val downloaded=if(direction=="net_to_cloud")HostNetworkOperations.transfer(context,e,"net_download",net.toString(),staged,remaining)
                        else HostCloudOperations.transfer(context,e,"cloud_download",(if(direction=="cloud_to_cloud")net else cloud).toString(),staged,remaining)
                    if(downloaded.status()!="COMPLETED"||!staged.isFile||staged.length()>remaining){
                        results.put(JSONObject().put("index",index).put("status",if(downloaded.status()=="COMPLETED")"SOURCE_SIZE_INVALID" else "SOURCE_"+downloaded.status()));continue
                    }
                    val size=staged.length();total+=size
                    if(!allowed(context,e)){results.put(JSONObject().put("index",index).put("status","PLUGIN_NOT_AUTHORIZED"));continue}
                    val uploaded=if(direction!="cloud_to_net")HostCloudOperations.transfer(context,e,"cloud_upload",cloud.toString(),staged,size)
                        else HostNetworkOperations.transfer(context,e,"net_upload",net.toString(),staged,size)
                    if(uploaded.status()=="COMPLETED")completed++
                    results.put(JSONObject().put("index",index).put("status",uploaded.status()).put("bytes",size))
                }catch(ex:Exception){results.put(JSONObject().put("index",index).put("status","FAILED").put("detail",ex.javaClass.simpleName))}
                finally{dir.deleteRecursively()}
            }
            return HostOperations.Result(if(completed==plan.size)"COMPLETED" else "PARTIAL",JSONObject().put("items",results).put("completed",completed).put("stagedBytes",total).toString())
        }catch(ex:Exception){return HostOperations.Result("FAILED",ex.javaClass.simpleName)}
        finally{busy.set(false)}
    }
}
