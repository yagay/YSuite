package com.yagay.ysuite.dynamic;

import android.app.*;
import android.content.*;
import android.net.Uri;
import android.os.*;
import androidx.core.content.FileProvider;
import com.yagay.hook.CommonRootCommand;
import com.yagay.common.sdk.YCommonAndroid;
import java.io.*;
import java.lang.Process;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import org.json.*;

/** Suite-owned foreground diagnostic capture, independent of plugin UI/process.
 * Only fixed read-only logcat and bounded Perfetto captures are permitted. No automatic restart or
 * background authorization escalation. Raw logs never enter the Common log. */
public final class HostLogCaptureService extends Service {
    private static final long MAX_BYTES=4L*1024*1024;
    private static final long MAX_MS=15*60*1000L;
    private static final int NOTIFICATION_ID=7105;
    private static final String CHANNEL="suite_diagnostic_capture", STOP="suite.capture.STOP";
    private static final Handler MAIN=new Handler(Looper.getMainLooper());
    private static final Object LOCK=new Object();
    private static Capture active;
    private Capture own;
    private final ExecutorService io=Executors.newSingleThreadExecutor();
    private final ScheduledExecutorService guard=Executors.newSingleThreadScheduledExecutor();

    private static final class Capture {
        final Context app;final PluginCatalog.Entry entry;final boolean trace;final long started=SystemClock.elapsedRealtime();
        final AtomicBoolean stopped=new AtomicBoolean();volatile Process process;volatile String reason="STOPPED",phase="STARTING";volatile long bytes;
        final ArrayList<Long> marks=new ArrayList<>();
        Capture(Context c,PluginCatalog.Entry e,boolean trace){app=c.getApplicationContext();entry=e;this.trace=trace;}
        long maxBytes(){return trace?16L*1024*1024:MAX_BYTES;}
        long maxTime(){return trace?60000:MAX_MS;}
        synchronized void stop(String why){if(stopped.get())return;reason=why;stopped.set(true);Process p=process;if(p!=null)p.destroyForcibly();}
    }
    private static boolean authorized(Context c,PluginCatalog.Entry e){
        var catalog=new PluginCatalog(c);var fresh=catalog.find(e.pkg());
        return fresh!=null&&fresh.equals(e)&&catalog.enabled(fresh)&&fresh.capabilities().contains("ROOT")&&fresh.capabilities().contains("NOTIFICATIONS");
    }
    private static String key(PluginCatalog.Entry e){
        try{byte[] digest=MessageDigest.getInstance("SHA-256").digest((e.pkg()+":"+e.id()+":"+e.epoch()+":"+e.version()).getBytes(StandardCharsets.UTF_8));StringBuilder b=new StringBuilder();for(byte part:digest)b.append(String.format(Locale.ROOT,"%02x",part&255));return b.toString();}
        catch(Exception ex){throw new IllegalStateException(ex);}
    }
    private static File file(Context c,PluginCatalog.Entry e){
        File dir=new File(c.getCacheDir(),"plugin-log-capture");if(!dir.isDirectory()&&!dir.mkdirs())throw new IllegalStateException("Capture directory unavailable");
        return new File(dir,key(e)+".log");
    }
    private static android.content.SharedPreferences prefs(Context c){return c.getSharedPreferences("log_capture_status",MODE_PRIVATE);}
    private static void state(Capture r,String status){
        synchronized(LOCK){
            try{prefs(r.app).edit().putString(key(r.entry),new JSONObject().put("state",status).put("mode",r.trace?"perfetto":"logcat").put("bytes",r.bytes).put("marks",new JSONArray(r.marks)).put("at",System.currentTimeMillis()).toString()).commit();}
            catch(Exception ignored){}
        }
    }
    static String start(Context c,PluginCatalog.Entry e){return start(c,e,false);}
    static String start(Context c,PluginCatalog.Entry e,boolean trace){
        synchronized(LOCK){
            if(active!=null)return "BUSY";
            if(!authorized(c,e)||!c.getSystemService(NotificationManager.class).areNotificationsEnabled())return "GRANT_ROOT_AND_NOTIFICATIONS";
            // A previous finished capture is never overwritten without the explicit start confirmation.
            Capture r=new Capture(c,e,trace);active=r;
            try{
                File old=file(c,e);if(old.exists()){
                    Uri uri=FileProvider.getUriForFile(c,c.getPackageName()+".plugin.install",old);
                    c.revokeUriPermission(uri,Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    if(!old.delete())throw new IllegalStateException("Unable to clear previous capture");
                }
                state(r,"STARTING");c.startForegroundService(new Intent(c,HostLogCaptureService.class));return "STARTING";
            }
            catch(RuntimeException ex){state(r,"START_FAILED");active=null;return "START_FAILED";}
        }
    }
    static String stop(Context c,PluginCatalog.Entry e){
        synchronized(LOCK){if(active==null||!active.entry.equals(e))return "NOT_RUNNING";active.stop("STOPPED");return "STOPPING";}
    }
    static void revoke(PluginCatalog.Entry e){synchronized(LOCK){if(active!=null&&active.entry.equals(e))active.stop("REVOKED");}}
    static void discardStale(Context c){
        synchronized(LOCK){if(active!=null&&!authorized(c,active.entry))active.stop("REVOKED");}
    }
    static String mark(PluginCatalog.Entry e){
        synchronized(LOCK){if(active==null||!active.entry.equals(e)||active.stopped.get())return "NOT_RUNNING";if(active.marks.size()>=100)return "MARK_LIMIT";active.marks.add(System.currentTimeMillis());state(active,active.phase);return "COMPLETED";}
    }
    static String status(Context c,PluginCatalog.Entry e){
        synchronized(LOCK){
            if(active!=null&&active.entry.equals(e)){
                try{return new JSONObject().put("state",active.stopped.get()?"STOPPING":active.phase).put("mode",active.trace?"perfetto":"logcat").put("bytes",active.bytes).put("marks",new JSONArray(active.marks)).toString();}catch(Exception ignored){}
            }
            String raw=prefs(c).getString(key(e),"{}");
            try{JSONObject j=new JSONObject(raw);if(Set.of("STARTING","RUNNING").contains(j.optString("state")))j.put("state","INTERRUPTED_PROCESS_EXIT");j.put("available",file(c,e).isFile());return j.toString();}
            catch(Exception ex){return "{}";}
        }
    }
    static Uri completedUri(Context c,PluginCatalog.Entry e){
        synchronized(LOCK){
            if(!authorized(c,e)||active!=null&&active.entry.equals(e))return null;
            JSONObject info;try{info=new JSONObject(prefs(c).getString(key(e),"{}"));}catch(Exception ex){return null;}
            boolean trace="perfetto".equals(info.optString("mode"));if(trace&&!"TRACE_COMPLETED".equals(info.optString("state")))return null;
            File f=file(c,e);if(!f.isFile()||f.length()==0||f.length()>(trace?16L*1024*1024:MAX_BYTES)||System.currentTimeMillis()-f.lastModified()>24L*60*60*1000)return null;
            return FileProvider.getUriForFile(c,c.getPackageName()+".plugin.install",f);
        }
    }
    static String clear(Context c,PluginCatalog.Entry e){
        synchronized(LOCK){if(active!=null&&active.entry.equals(e))return "BUSY";File f=file(c,e);if(f.exists()){c.revokeUriPermission(FileProvider.getUriForFile(c,c.getPackageName()+".plugin.install",f),Intent.FLAG_GRANT_READ_URI_PERMISSION);if(!f.delete())return "FAILED";}prefs(c).edit().remove(key(e)).apply();return "COMPLETED";}
    }
    // Only one capture per exact plugin generation, stale files inaccessible; remove after 24 hours.
    static void prune(Context c){
        File dir=new File(c.getCacheDir(),"plugin-log-capture");
        File[] files=dir.listFiles();if(files==null)return;long cutoff=System.currentTimeMillis()-24L*60*60*1000;
        for(File f:files)if(f.isFile()&&f.lastModified()<cutoff)f.delete();
    }

    @Override public IBinder onBind(Intent i){return null;}
    @Override public int onStartCommand(Intent intent,int flags,int startId){
        if(intent!=null&&STOP.equals(intent.getAction())){synchronized(LOCK){if(active!=null)active.stop("STOPPED");else stopSelf();}return START_NOT_STICKY;}
        synchronized(LOCK){
            if(own!=null)return START_NOT_STICKY;
            own=active;if(own==null){stopSelf();return START_NOT_STICKY;}
        }
        final Capture r=own;
        try{
            NotificationManager nm=getSystemService(NotificationManager.class);
            nm.createNotificationChannel(new NotificationChannel(CHANNEL,"Suite diagnostic capture",NotificationManager.IMPORTANCE_LOW));
            PendingIntent stop=PendingIntent.getService(this,0,new Intent(this,HostLogCaptureService.class).setAction(STOP),PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
            Notification n=new Notification.Builder(this,CHANNEL).setSmallIcon(android.R.drawable.ic_menu_info_details)
                .setContentTitle("YSuite diagnostic capture").setContentText(r.entry.label()+(r.trace?" · Perfetto · 15 second trace":" · device logs · max 15 minutes")).setOngoing(true)
                .addAction(new Notification.Action.Builder(android.graphics.drawable.Icon.createWithResource(this,android.R.drawable.ic_menu_close_clear_cancel),"Stop",stop).build()).build();
            if(Build.VERSION.SDK_INT>=34)startForeground(NOTIFICATION_ID,n,android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
            else startForeground(NOTIFICATION_ID,n);
            guard.scheduleWithFixedDelay(()->{
                try{if(SystemClock.elapsedRealtime()-r.started>=r.maxTime())r.stop("TIME_LIMIT");
                    else if(!authorized(r.app,r.entry)||!r.app.getSystemService(NotificationManager.class).areNotificationsEnabled())r.stop("REVOKED");}
                catch(RuntimeException ex){r.stop("AUTHORIZATION_CHECK_FAILED");}
            },0,3,TimeUnit.SECONDS);
            io.execute(()->capture(r));
        }catch(RuntimeException error){r.stop("START_FAILED");complete(r);}
        return START_NOT_STICKY;
    }
    private void capture(Capture r){
        Process p=null;
        try{
            if(!CommonRootCommand.authorized()){r.stop("ROOT_DENIED");return;}
            if(r.stopped.get())return;
            if(!authorized(r.app,r.entry)){r.stop("REVOKED");return;}
            r.phase="RUNNING";state(r,"RUNNING");
            // Common provides bounded synchronous commands, not live process streams.
            // Fixed command with an independent device-side timeout prevents orphaned unbounded logcat.
            // Perfetto's stream is binary, never mix stderr with trace bytes. Fixed categories match main.
            String command=r.trace?"exec timeout 45 perfetto -o - -t 15s sched freq idle am wm gfx view binder_driver 2>/dev/null":"exec timeout 900 logcat -v epoch -T 1";
            p=new ProcessBuilder("su","-c",command).redirectErrorStream(!r.trace).start();
            if(r.trace) p.getErrorStream().close();
            r.process=p;p.getOutputStream().close();if(r.stopped.get())p.destroyForcibly();
            try(InputStream in=p.getInputStream();FileOutputStream out=new FileOutputStream(file(r.app,r.entry))){
                byte[] buf=new byte[8192];
                while(!r.stopped.get()){
                    int n=in.read(buf);if(n<0)break;
                    if(r.trace&&r.bytes==0&&n>0&&buf[0]!=0x0a){r.stop("INVALID_TRACE_HEADER");break;}
                    int count=(int)Math.min(n,r.maxBytes()-r.bytes);
                    if(count>0){out.write(buf,0,count);r.bytes+=count;}
                    if(r.bytes>=r.maxBytes()){r.stop("SIZE_LIMIT");break;}
                }
                out.getFD().sync();
            }
            if(!r.stopped.get()){boolean exited=p.waitFor(2,TimeUnit.SECONDS);r.stop(exited&&p.exitValue()==0&&r.bytes>0?(r.trace?"TRACE_COMPLETED":"STREAM_ENDED"):"STREAM_FAILED");}
        }catch(Exception|LinkageError ex){r.stop("STREAM_FAILED");}
        finally{if(p!=null)p.destroyForcibly();if(r.trace&&!"TRACE_COMPLETED".equals(r.reason))try{file(r.app,r.entry).delete();}catch(RuntimeException ignored){}r.process=null;MAIN.post(()->complete(r));}
    }
    private void complete(Capture r){
        guard.shutdownNow();
        synchronized(LOCK){if(active==r){state(r,r.reason);active=null;}}
        try{YCommonAndroid.get().log(4,"Background diagnostic capture ended: "+r.reason,null);}catch(Exception ignored){}
        stopForeground(STOP_FOREGROUND_REMOVE);stopSelf();
    }
    @Override public void onDestroy(){
        if(own!=null)own.stop("SERVICE_DESTROYED");
        guard.shutdownNow();List<Runnable> pending=io.shutdownNow();
        if(own!=null&&!pending.isEmpty()){synchronized(LOCK){if(active==own){state(own,own.reason);active=null;}}}
        super.onDestroy();
    }
}
