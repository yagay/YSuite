package com.yagay.ydiag.data

import android.content.Context
import android.net.Uri
import com.yagay.ydiag.service.LogParser
import com.yagay.ydiag.diagnostics.IssueDetector
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import com.yagay.ydiag.model.Issue
import org.json.JSONObject
import org.json.JSONArray

/** Incremental bounded snapshots in the original session format; gaps are explicit. */
class LiveCapture(context:Context, private val target:String) {
    private val app=context.applicationContext
    private val io=ThreadPoolExecutor(1,1,0,TimeUnit.MILLISECONDS,ArrayBlockingQueue(16))
    private var writer:SessionWriter?=null
    private var previous=emptyList<String>()
    private var bytes=0L
    private var issues=0
    private var dropped=0
    private var closed=false
    private var limited=false
    @Synchronized fun sample(raw:String,callback:SnapshotSession.Callback) {
        if(closed)return
        try { io.execute {
            try {
                val w=writer?:SessionStore(app).start(setOf(target).filter(String::isNotBlank).toSet(),setOf("root_snapshot_poll","gaps_possible"),true,false,4L*1024*1024).also{writer=it}
                val now=raw.lineSequence().take(500).toList()
                val overlap=(minOf(previous.size,now.size) downTo 1).firstOrNull{previous.takeLast(it)==now.take(it)}?:0
                if(previous.isNotEmpty()&&overlap==0)w.appendProcessSnapshot("Snapshot overlap missing; intervening log entries may have been lost")
                for(line in now.drop(overlap)){
                    if(bytes+line.length*4L>4L*1024*1024){limited=true;break}
                    bytes+=line.length*4L
                    w.appendRaw(line);val parsed=LogParser.parse(line);val event=LogParser.event(parsed,null,null);w.appendTimeline(event)
                    IssueDetector.detect(app,line,parsed.timestamp,event.id)?.let{w.appendIssue(it.issue);issues++}
                }
                previous=now;w.flush()
                callback.result(true,"Session "+w.directory.name+" · "+issues+" issues · "+bytes+" bytes"+if(limited)" · LIMIT_REACHED" else "")
            }catch(e:Exception){callback.result(false,e.javaClass.simpleName)}
        } }catch(e:java.util.concurrent.RejectedExecutionException){dropped++;callback.result(false,"CAPTURE_QUEUE_FULL")}
    }
    @Synchronized fun mark(){
        if(!closed)try{val now=System.currentTimeMillis();io.execute{writer?.markProblem(now)}}catch(_:java.util.concurrent.RejectedExecutionException){dropped++}
    }
    @Synchronized fun finish(){
        if(closed)return
        closed=true
        val count=dropped
        val task=Runnable {
            writer?.let{w->runCatching{w.appendProcessSnapshot("Capture stopped; dropped snapshot requests=$count; size limit=$limited")};w.close()}
            writer=null
        }
        try{io.execute(task)}catch(_:java.util.concurrent.RejectedExecutionException){io.queue.clear();io.execute(task)}
        io.shutdown()
    }
}

/** Original diagnostic summary structure, bounded ZIP, explicit host-selected destination. */
object SessionArchive {
    private val io=ThreadPoolExecutor(1,1,0,TimeUnit.MILLISECONDS,ArrayBlockingQueue(2))
    @JvmStatic fun exportLatest(context:Context,uri:Uri,callback:SnapshotSession.Callback){
        val app=context.applicationContext
        try{io.execute {
            try{
                val (dir,meta)=SessionStore(app).listSessions().firstOrNull{it.second.endedAt!=null}?:error("No finished session")
                val files=dir.listFiles().orEmpty().filter{it.isFile&&it.canonicalFile.parentFile==dir.canonicalFile}.sortedBy{it.name}
                require(files.size<=32&&files.sumOf{it.length()}<=32L*1024*1024)
                val issues=File(dir,"issues.jsonl").takeIf{it.isFile}?.useLines{lines->lines.take(10000).mapNotNull{runCatching{Json.decodeFromString<Issue>(it)}.getOrNull()}.toList()}.orEmpty()
                val summary=JSONObject().put("formatVersion",1).put("app","YDiag").put("sessionStart",meta.startedAt).put("sessionEnd",meta.endedAt)
                    .put("targetPackages",JSONArray(meta.targetPackages)).put("problemMarks",JSONArray(meta.problemMarks)).put("rootAvailable",meta.rootAvailable)
                    .put("lsposedConnected",meta.lsposedConnected).put("enabledDiagnostics",JSONArray(meta.enabledOptions)).put("issueCount",issues.size)
                    .put("fatalOrErrorCount",issues.count{it.severity=="FATAL"||it.severity=="ERROR"}).put("warningCount",issues.count{it.severity=="WARNING"})
                val manifest=JSONArray()
                val output=app.contentResolver.openOutputStream(uri,"wt")?:error("Destination unavailable")
                ZipOutputStream(output).use{zip->
                    fun add(name:String,bytes:ByteArray){zip.putNextEntry(ZipEntry(name));zip.write(bytes);zip.closeEntry();manifest.put(JSONObject().put("path",name).put("bytes",bytes.size))}
                    for(file in files){zip.putNextEntry(ZipEntry(file.name));file.inputStream().use{it.copyTo(zip)};zip.closeEntry();manifest.put(JSONObject().put("path",file.name).put("bytes",file.length()))}
                    add("summary.json",summary.toString(2).toByteArray());add("issues.json",Json.encodeToString(issues).toByteArray())
                    add("diagnosis.txt",issues.take(50).joinToString("\n"){"[${it.severity}] ${it.category}: ${it.title}"}.toByteArray())
                    add("README-AI.txt","Review summary.json, diagnosis.txt, issues.json, timeline.jsonl, process-snapshots.txt and raw logcat files. Snapshot gaps may exist; problem marks are user-defined.".toByteArray())
                    add("manifest.json",JSONObject().put("formatVersion",1).put("files",manifest).toString(2).toByteArray())
                }
                callback.result(true,"Exported "+meta.id)
            }catch(e:Exception){callback.result(false,"Export failed: "+e.javaClass.simpleName)}
        }}catch(_:java.util.concurrent.RejectedExecutionException){callback.result(false,"BUSY")}
    }
}
