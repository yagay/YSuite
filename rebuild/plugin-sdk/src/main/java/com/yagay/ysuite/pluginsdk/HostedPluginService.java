package com.yagay.ysuite.pluginsdk;

import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.hardware.display.DisplayManager;
import android.os.*;
import android.view.*;
import com.yagay.common.sdk.YCommonAndroid;
import java.util.Objects;
import static com.yagay.ysuite.pluginsdk.PluginProtocol.*;

/** Base service for a native page. Framework surface is remote, not a bitmap or a copied Activity. */
public abstract class HostedPluginService extends Service {
    private final Handler handler = new Handler(Looper.getMainLooper(), this::receive);
    private final Messenger endpoint = new Messenger(handler);
    private final java.util.concurrent.ThreadPoolExecutor events = new java.util.concurrent.ThreadPoolExecutor(1,1,0L,java.util.concurrent.TimeUnit.MILLISECONDS,new java.util.concurrent.ArrayBlockingQueue<>(64));
    private SurfaceControlViewHost viewHost;
    private Messenger client;
    private String session;
    private IBinder.DeathRecipient death;
    private Page page;
    protected interface Page extends AutoCloseable {
        View view();
        default boolean onBack() { return false; }
        default void capabilityResult(String request, String capability, String status) {}
        default void operationResult(String request, String operation, String status) {}
        default void dataResult(String request, String operation, String status, String payload) { operationResult(request, operation, status); }
        @Override default void close() {}
    }
    protected abstract Page createPage(Context windowContext);
    @Override public final IBinder onBind(Intent intent) { return ACTION.equals(intent.getAction()) || EVENT_ACTION.equals(intent.getAction()) ? endpoint.getBinder() : null; }
    @Override public boolean onUnbind(Intent intent) { if(ACTION.equals(intent.getAction()))release(); return false; }
    @Override public void onDestroy() { release(); events.shutdownNow(); super.onDestroy(); }

    private boolean authorized(int uid) {
        try {
            PackageManager pm = getPackageManager();
            return pm.getPackageUid(HOST_PACKAGE, 0) == uid &&
                pm.checkSignatures(getPackageName(), HOST_PACKAGE) == PackageManager.SIGNATURE_MATCH;
        } catch (PackageManager.NameNotFoundException e) { return false; }
    }
    private boolean receive(Message msg) {
        if (!authorized(msg.sendingUid)) return true;
        try {
            Bundle data = msg.getData();
            data.setClassLoader(getClassLoader());
            String id = data.getString(SESSION);
            if (!validSession(id)) return true;
            if (msg.what == CAPTURE_REQUEST) {
                interactiveCapture(id,data,msg.replyTo);return true;
            }
            if (msg.what == DIAGNOSTIC_REQUEST) {
                diagnostic(id,msg.replyTo);return true;
            }
            if (msg.what == SYSTEM_EVENT) {
                deliverEvent(id,data,msg.replyTo);
                return true;
            }
            if (msg.what == OPEN) {
                if (msg.replyTo == null) return true;
                open(id, data, msg.replyTo);
                return true;
            }
            if (!Objects.equals(session, id) || client == null) return true;
            switch (msg.what) {
                case CLOSE: release(); break;
                case BACK:
                    Bundle response = new Bundle(); response.putBoolean(HANDLED, page != null && page.onBack());
                    send(BACK_RESULT, response); break;
                case RESIZE:
                    int w = data.getInt(WIDTH), h = data.getInt(HEIGHT);
                    if (viewHost != null && validSize(w,h)) viewHost.relayout(w,h);
                    break;
                case OPERATION_RESULT:
                    if (page != null) page.dataResult(data.getString(REQUEST),data.getString(OPERATION),data.getString(STATUS),data.getString(PAYLOAD,""));
                    break;
                case CAPABILITY_RESULT:
                    if (page != null) page.capabilityResult(data.getString(REQUEST), data.getString(CAPABILITY), data.getString(STATUS));
                    break;
                default: break;
            }
        } catch (RuntimeException | LinkageError e) {
            log("page failed", e);
            try { send(ERROR, new Bundle()); } catch (Exception ignored) {}
            release();
        }
        return true;
    }
    /** Explicit one-shot host capture; feature decides how to analyze the provided read-only image. */
    protected String onCapture(android.net.Uri uri)throws Exception{throw new UnsupportedOperationException();}
    private void interactiveCapture(String id,Bundle data,Messenger reply){
        if(reply==null)return;
        String value=data.getString(PAYLOAD,"");
        android.net.Uri uri=android.net.Uri.parse(value);
        if(!"content".equals(uri.getScheme())||!(HOST_PACKAGE+".plugin.install").equals(uri.getAuthority()))return;
        try{events.execute(()->{
            Bundle b=new Bundle();b.putString(SESSION,id);
            try{String result=onCapture(uri);b.putString(PAYLOAD,result==null?"":result.substring(0,Math.min(64000,result.length())));b.putString(STATUS,"COMPLETED");}
            catch(Exception|LinkageError e){b.putString(STATUS,"FAILED");log("capture processing failed",null);}
            Message m=Message.obtain(null,CAPTURE_RESULT);m.setData(b);try{reply.send(m);}catch(RemoteException ignored){}
        });}catch(java.util.concurrent.RejectedExecutionException ignored){}
    }
    private void diagnostic(String id,Messenger reply){
        if(reply==null)return;
        try{events.execute(()->{
            Bundle b=new Bundle();b.putString(SESSION,id);
            try{
                var runtime=YCommonAndroid.get();boolean flushed=runtime.flushLogs(1500);
                StringBuilder out=new StringBuilder("localFlushConfirmed="+flushed+"\n");
                com.yagay.common.sdk.diagnostic.YDiagnosticSnapshot.collect(runtime,null).forEach((k,v)->out.append(k).append('=').append(v).append('\n'));
                for(String tail:runtime.collectLogTails().values()){
                    int remaining=64000-out.length();if(remaining<=0)break;
                    out.append('\n').append(tail.substring(Math.max(0,tail.length()-Math.max(0,remaining-1))));
                }
                b.putString(PAYLOAD,out.toString());b.putString(STATUS,"COMPLETED");
            }catch(RuntimeException|LinkageError e){b.putString(STATUS,"FAILED");}
            Message m=Message.obtain(null,DIAGNOSTIC_RESULT);m.setData(b);try{reply.send(m);}catch(RemoteException ignored){}
        });}catch(java.util.concurrent.RejectedExecutionException ignored){}
    }
    /** Background business callback; never runs on the UI thread or requires a page. */
    protected void onSystemEvent(String type, String payload) throws Exception {}
    private void deliverEvent(String id, Bundle data, Messenger reply) {
        String type=data.getString(OPERATION), payload=data.getString(PAYLOAD,"");
        if(reply==null||type==null||!java.util.Set.of("notification_posted","notification_removed","toast_observed","hook_ui","hook_surface","hook_status").contains(type)||payload.length()>16384)return;
        try{
            events.execute(()->{
                String result="COMPLETED";
                try{onSystemEvent(type,payload);}catch(Exception|LinkageError e){result="FAILED";log("background event failed",e);}
                eventReply(id,reply,result);
            });
        }catch(java.util.concurrent.RejectedExecutionException e){eventReply(id,reply,"BUSY");}
    }
    private void eventReply(String id,Messenger reply,String result){
        Bundle b=new Bundle();b.putString(SESSION,id);b.putString(STATUS,result);
        Message m=Message.obtain(null,EVENT_RESULT);m.setData(b);
        try{reply.send(m);}catch(RemoteException ignored){}
    }
    private void open(String id, Bundle data, Messenger reply) {
        release();
        session = id; client = reply;
        int w = data.getInt(WIDTH), h = data.getInt(HEIGHT);
        IBinder token = data.getBinder(TOKEN);
        Display display = getSystemService(DisplayManager.class).getDisplay(data.getInt(DISPLAY, -1));
        if (token == null || display == null || !validSize(w,h)) { send(ERROR,new Bundle()); release(); return; }
        try {
            death = () -> handler.post(this::release);
            client.getBinder().linkToDeath(death,0);
            Context windowContext = createDisplayContext(display).createWindowContext(WindowManager.LayoutParams.TYPE_APPLICATION, null);
            windowContext = new ContextThemeWrapper(windowContext, android.R.style.Theme_Material_Light_NoActionBar);
            windowContext = new com.yagay.common.sdk.locale.YLocaleManager(this).wrap(windowContext);
            page = Objects.requireNonNull(createPage(windowContext));
            viewHost = new SurfaceControlViewHost(windowContext, display, token);
            viewHost.setView(Objects.requireNonNull(page.view()), w,h);
            SurfaceControlViewHost.SurfacePackage surface = viewHost.getSurfacePackage();
            if (surface == null) throw new IllegalStateException("No surface");
            try {
                Bundle result = new Bundle(); result.putParcelable(SURFACE, surface);
                send(READY,result);
            } finally { surface.release(); }
        } catch (RemoteException | RuntimeException | LinkageError e) {
            log("open failed",e); send(ERROR,new Bundle()); release();
        }
    }
    protected final void requestCapability(String request, String capability) {
        if (!validCapability(capability) || request == null || !request.matches("[a-zA-Z0-9_.-]{1,64}")) return;
        Bundle data = new Bundle(); data.putString(REQUEST,request); data.putString(CAPABILITY,capability);
        send(CAPABILITY_REQUEST,data);
    }
    /** Request an explicit, typed host action. No shell commands or unbounded arbitrary intents. */
    protected final void requestForceStop(String request, String packageName) {
        if (request == null || !request.matches("[a-zA-Z0-9_.-]{1,64}") ||
                packageName == null || !packageName.matches("[a-zA-Z][a-zA-Z0-9_]*(\\.[a-zA-Z][a-zA-Z0-9_]*)+")) return;
        Bundle data = new Bundle();data.putString(REQUEST,request);data.putString(OPERATION,"force_stop");data.putString(TARGET,packageName);
        send(OPERATION_REQUEST,data);
    }
    protected final void requestData(String request, String operation, String target) {
        if (request == null || !request.matches("[a-zA-Z0-9_.-]{1,64}") ||
                operation == null || !operation.matches("[a-z_]{1,48}") ||
                target == null || target.length() > 4096) return;
        Bundle data = new Bundle(); data.putString(REQUEST, request); data.putString(OPERATION, operation);
        data.putString(TARGET, target); send(OPERATION_REQUEST,data);
    }
    private void send(int what, Bundle data) {
        if (client == null || session == null) return;
        data.putString(SESSION, session);
        Message msg = Message.obtain(null,what); msg.setData(data);
        try { client.send(msg); } catch (RemoteException e) { handler.post(this::release); }
    }
    private void release() {
        if (client != null && death != null) { try { client.getBinder().unlinkToDeath(death,0); } catch (java.util.NoSuchElementException ignored) {} }
        client = null; session = null; death = null;
        if (page != null) {
            try { page.close(); } catch (Exception | LinkageError e) { log("close failed",e); }
            page = null;
        }
        if (viewHost != null) { viewHost.release(); viewHost = null; }
    }
    private void log(String message, Throwable error) {
        try { YCommonAndroid.get().log(6, "ysuite.plugin " + message, error); }
        catch (IllegalStateException ignored) { android.util.Log.e("YSuitePlugin",message,error); }
    }
}
