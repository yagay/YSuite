package com.yagay.ydiag.data
import android.content.Context
import com.yagay.ydiag.service.LogParser
import com.yagay.ydiag.diagnostics.IssueDetector
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/** Store imported or Suite-captured diagnostic snapshots through the original session format. */
object SnapshotSession {
    private val io=ThreadPoolExecutor(1,1,0,TimeUnit.MILLISECONDS,ArrayBlockingQueue(4))
    fun interface Callback { fun result(ok:Boolean,text:String) }
    @JvmStatic fun save(context:Context,raw:String,cb:Callback){
        val app=context.applicationContext
        submit(cb){
            require(raw.length<=2_000_000)
            val store=SessionStore(app)
            var issues=0
            store.start(emptySet(),setOf("snapshot"),false,false,4L*1024*1024).use{writer->
                raw.lineSequence().take(50000).forEach{line->
                    writer.appendRaw(line)
                    val parsed=LogParser.parse(line)
                    val event=LogParser.event(parsed,null,null)
                    writer.appendTimeline(event)
                    IssueDetector.detect(app,line,parsed.timestamp,event.id)?.let{writer.appendIssue(it.issue);issues++}
                }
                "Saved session "+writer.directory.name+" · "+issues+" issues"
            }
        }
    }
    /** Import a completed, host-owned streaming capture via one temporary read grant. */
    @JvmStatic fun importCapture(context:Context,payload:String,cb:Callback){
        val app=context.applicationContext
        submit(cb){
            val result=org.json.JSONObject(payload);val uri=android.net.Uri.parse(result.getString("uri"))
            require(uri.scheme=="content"&&uri.authority==com.yagay.ysuite.pluginsdk.PluginProtocol.HOST_PACKAGE+".plugin.install")
            val trace=result.optString("mode")=="perfetto"
            if(trace)require(result.optString("state")=="TRACE_COMPLETED")
            val limit=if(trace)16*1024*1024 else 4*1024*1024
            val buffer=java.io.ByteArrayOutputStream()
            app.contentResolver.openInputStream(uri)?.use{input->
                val b=ByteArray(8192)
                while(true){val n=input.read(b);if(n<0)break;require(buffer.size()+n<=limit);buffer.write(b,0,n)}
            }?:error("Capture unavailable")
            require(buffer.size()>0)
            if(trace){
                return@submit SessionStore(app).start(emptySet(),setOf("perfetto","background_capture"),true,false,16L*1024*1024).use{writer->
                    java.io.File(writer.directory,"trace.perfetto-trace").writeBytes(buffer.toByteArray())
                    writer.appendProcessSnapshot("Completed 15-second host Perfetto trace; open trace file with Perfetto viewer.")
                    val marks=result.optJSONArray("marks")
                    if(marks!=null)for(i in 0 until minOf(100,marks.length())){val at=marks.optLong(i);if(at>0L)writer.markProblem(at)}
                    "Saved trace session "+writer.directory.name
                }
            }
            var issues=0;var lines=0
            SessionStore(app).start(emptySet(),setOf("root_stream","background_capture"),true,false,4L*1024*1024).use{writer->
                writer.appendProcessSnapshot("Host capture terminal status: "+result.optString("state","UNKNOWN"))
                val marks=result.optJSONArray("marks")
                if(marks!=null)for(i in 0 until minOf(100,marks.length())){val at=marks.optLong(i);if(at>0L)writer.markProblem(at)}
                buffer.toString("UTF-8").lineSequence().take(50000).forEach{line->
                    writer.appendRaw(line);lines++;val parsed=LogParser.parse(line);val event=LogParser.event(parsed,null,null)
                    writer.appendTimeline(event);IssueDetector.detect(app,line,parsed.timestamp,event.id)?.let{writer.appendIssue(it.issue);issues++}
                }
                if(lines>=50000)writer.appendProcessSnapshot("Import reached 50000-line bound; additional lines may be omitted")
                "Saved session "+writer.directory.name+" · "+issues+" issues"
            }
        }
    }
    @JvmStatic fun list(context:Context,cb:Callback){
        val app=context.applicationContext
        submit(cb){SessionStore(app).listSessions().take(100).joinToString("\n"){it.second.id+" · "+it.second.startedAt}}
    }
    private fun submit(cb:Callback,block:()->String){
        try{io.execute{try{cb.result(true,block())}catch(e:Exception){cb.result(false,e.javaClass.simpleName)}}}
        catch(e:java.util.concurrent.RejectedExecutionException){cb.result(false,"BUSY")}
    }
}
