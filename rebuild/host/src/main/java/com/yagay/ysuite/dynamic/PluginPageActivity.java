package com.yagay.ysuite.dynamic;

import android.app.*;
import android.content.*;
import android.os.*;
import android.provider.Settings;
import android.net.Uri;
import android.view.*;
import android.widget.*;
import com.yagay.common.sdk.YCommonAndroid;
import com.yagay.common.sdk.window.YWindowInsets;
import com.yagay.common.services.YAndroidPrivilegeAdapters;
import com.yagay.hook.CommonRootCommand;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.ExecutorService;
import static com.yagay.ysuite.pluginsdk.PluginProtocol.*;

public final class PluginPageActivity extends Activity implements SurfaceHolder.Callback {
    private final Handler handler=new Handler(Looper.getMainLooper(),this::receive);
    private final Messenger callback=new Messenger(handler);
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private final java.util.concurrent.ScheduledExecutorService watchWorker=Executors.newSingleThreadScheduledExecutor();
    private java.util.concurrent.ScheduledFuture<?> watchFuture;
    private long watchGeneration;
    private String documentOperation="select_document",documentParameter="";
    private PluginCatalog catalog;
    private PluginCatalog.Entry entry;
    private LinearLayout root;
    private SurfaceView surface;
    private TextView status;
    private Messenger remote;
    private String session;
    private boolean bound, active, ready, opened, pendingBack, permissionPrompt;
    private SurfaceControlViewHost.SurfacePackage currentSurface;
    private android.nfc.NfcAdapter nfcReader;
    private long nfcGeneration;
    private String documentRequest;
    private Uri selectedDocument;
    private final java.util.Set<Uri> documentGrants=new java.util.HashSet<>();
    private final Runnable timeout=()->fail("Plugin did not respond");
    private final Runnable backTimeout=()->{if(pendingBack){pendingBack=false;finish();}};
    private final ServiceConnection connection=new ServiceConnection(){
        @Override public void onServiceConnected(ComponentName name,IBinder binder){
            if(!active||!entry.service().equals(name))return;
            remote=new Messenger(binder);maybeOpen();
        }
        @Override public void onServiceDisconnected(ComponentName name){if(active)fail("Plugin process disconnected");}
        @Override public void onBindingDied(ComponentName name){if(active)fail("Plugin changed or stopped");}
        @Override public void onNullBinding(ComponentName name){if(active)fail("Plugin refused connection");}
    };
    @Override protected void onCreate(Bundle state){
        super.onCreate(state);catalog=new PluginCatalog(this);entry=catalog.find(getIntent().getStringExtra("pkg"));
        if(entry==null||!catalog.enabled(entry)){finish();return;}
        root=new LinearLayout(this);root.setOrientation(LinearLayout.VERTICAL);
        YWindowInsets.install(getWindow(),root);
        Button back=new Button(this);back.setText("‹ "+entry.label());back.setOnClickListener(v->onBackPressed());root.addView(back);
        status=new TextView(this);status.setText("Connecting plugin…");root.addView(status);
        surface=new SurfaceView(this);surface.getHolder().addCallback(this);
        root.addView(surface,new LinearLayout.LayoutParams(-1,0,1));setContentView(root);
    }
    @Override protected void onStart(){
        super.onStart();if(entry==null)return;
        PluginCatalog.Entry fresh=catalog.find(entry.pkg());
        if(fresh==null||!fresh.equals(entry)||!catalog.enabled(fresh)){finish();return;}
        active=true;session=UUID.randomUUID().toString().replace("-","");
        handler.postDelayed(timeout,8000);
        try{bound=bindService(new Intent(ACTION).setComponent(entry.service()),connection,BIND_AUTO_CREATE);if(!bound)fail("Plugin bind failed");}
        catch(SecurityException e){fail("Plugin authorization failed");}
    }
    private void maybeOpen(){
        if(!active||opened||remote==null||surface==null||!surface.getHolder().getSurface().isValid()||
                !validSize(surface.getWidth(),surface.getHeight())||surface.getHostToken()==null||surface.getDisplay()==null)return;
        opened=true;Bundle data=new Bundle();data.putBinder(TOKEN,surface.getHostToken());data.putInt(DISPLAY,surface.getDisplay().getDisplayId());
        data.putInt(WIDTH,surface.getWidth());data.putInt(HEIGHT,surface.getHeight());send(OPEN,data);
    }
    private boolean receive(Message msg){
        if(!active||entry==null||msg.sendingUid!=entry.uid())return true;
        Bundle data=msg.getData();data.setClassLoader(getClassLoader());
        if(!java.util.Objects.equals(session,data.getString(SESSION)))return true;
        try{
            switch(msg.what){
                case READY:
                    if(!opened||ready)return true;
                    SurfaceControlViewHost.SurfacePackage p=data.getParcelable(SURFACE);
                    if(p==null){fail("Invalid native page");return true;}
                    currentSurface=p;surface.setChildSurfacePackage(p);ready=true;HostRollback.ready(getApplicationContext(),entry);handler.removeCallbacks(timeout);status.setVisibility(View.GONE);deliverDocument();
                    break;
                case ERROR:fail("Plugin page error");break;
                case BACK_RESULT:
                    if(pendingBack){pendingBack=false;handler.removeCallbacks(backTimeout);if(!data.getBoolean(HANDLED))finish();}
                    break;
                case OPERATION_REQUEST:
                    if(ready)handleOperation(data.getString(REQUEST),data.getString(OPERATION),data.getString(TARGET));break;
                case CAPABILITY_REQUEST:
                    if(ready)handleCapability(data.getString(REQUEST),data.getString(CAPABILITY));break;
                default:break;
            }
        }catch(RuntimeException|LinkageError e){YCommonAndroid.get().log(6,"plugin message failed",e);fail("Plugin runtime error");}
        return true;
    }
    private void send(int what,Bundle data){
        if(remote==null||session==null)return;
        data.putString(SESSION,session);Message msg=Message.obtain(null,what);msg.setData(data);msg.replyTo=callback;
        try{remote.send(msg);}catch(RemoteException e){handler.post(()->{if(active)fail("Plugin disconnected");});}
    }
    @Override public void surfaceCreated(SurfaceHolder holder){maybeOpen();}
    @Override public void surfaceChanged(SurfaceHolder holder,int format,int width,int height){
        maybeOpen();if(ready&&validSize(width,height)){Bundle b=new Bundle();b.putInt(WIDTH,width);b.putInt(HEIGHT,height);send(RESIZE,b);}
    }
    @Override public void surfaceDestroyed(SurfaceHolder holder){
        if(active&&opened&&documentRequest==null){disconnect();finish();}
    }
    private void releaseSurface(){if(currentSurface!=null){currentSurface.release();currentSurface=null;}}
    private void fail(String message){
        if(!active)return;YCommonAndroid.get().log(5,"plugin page unavailable: "+entry.id(),null);
        boolean openingFailure=opened&&!ready;catalog.setEnabled(entry,false);disconnect();if(openingFailure)HostRollback.failed(getApplicationContext(),entry);
        new AlertDialog.Builder(this).setMessage(message+". Plugin disabled.").setPositiveButton("OK",(d,w)->finish()).setOnCancelListener(d->finish()).show();
    }
    private void disconnect(){
        stopNfcReader();stopWatch();
        for(Uri grant:documentGrants)try{revokeUriPermission(entry.pkg(),grant,Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_WRITE_URI_PERMISSION);}catch(RuntimeException ignored){}
        documentGrants.clear();
        if(remote!=null)send(CLOSE,new Bundle());active=false;opened=false;ready=false;pendingBack=false;
        handler.removeCallbacks(timeout);handler.removeCallbacks(backTimeout);remote=null;session=null;releaseSurface();
        if(bound){bound=false;try{unbindService(connection);}catch(IllegalArgumentException ignored){}}
    }
    @Override protected void onStop(){disconnect();super.onStop();}
    @Override protected void onDestroy(){worker.shutdownNow();watchWorker.shutdownNow();if(root!=null)YWindowInsets.unbind(root);super.onDestroy();}
    @Override public void onBackPressed(){
        if(!ready||pendingBack){finish();return;}pendingBack=true;send(BACK,new Bundle());handler.postDelayed(backTimeout,700);
    }
    private void replyCapability(String request,String capability,String value,String origin){
        if(!active||!java.util.Objects.equals(session,origin))return;Bundle b=new Bundle();
        b.putString(REQUEST,request);b.putString(CAPABILITY,capability);b.putString(STATUS,value);send(CAPABILITY_RESULT,b);
    }
    private void handleCapability(String request,String capability){
        if(request==null||!request.matches("[a-zA-Z0-9_.-]{1,64}")||!validCapability(capability)||!entry.capabilities().contains(capability))return;
        String origin=session;
        if(permissionPrompt){replyCapability(request,capability,"BUSY",origin);return;}
        permissionPrompt=true;
        new AlertDialog.Builder(this).setTitle(entry.label()).setMessage("Check or request "+capability+" through YSuite?")
            .setNegativeButton("Deny",(d,w)->{permissionPrompt=false;replyCapability(request,capability,"DENIED",origin);})
            .setOnCancelListener(d->{permissionPrompt=false;replyCapability(request,capability,"DENIED",origin);})
            .setPositiveButton("Continue",(d,w)->{
                permissionPrompt=false;
                if("ROOT".equals(capability)){
                    worker.execute(()->{boolean ok=CommonRootCommand.authorized();runOnUiThread(()->replyCapability(request,capability,ok?"AVAILABLE":"UNAVAILABLE",origin));});
                    return;
                }
                if("SHIZUKU".equals(capability)){
                    boolean sent=HostShizuku.request(841);
                    replyCapability(request,capability,sent?(HostShizuku.state()==com.yagay.common.services.PrivilegeCoordinator.State.AVAILABLE?"AVAILABLE":"PERMISSION_REQUESTED"):"UNAVAILABLE",origin);
                    return;
                }
                String current=capabilityStatus(capability);
                replyCapability(request,capability,current,origin);
                if(!"AVAILABLE".equals(current))openSettings(capability);
            }).show();
    }
    private String capabilityStatus(String c){
        return switch(c){
            case "ACCESSIBILITY" -> YAndroidPrivilegeAdapters.ownAccessibilityEnabled(this)?"AVAILABLE":"DENIED";
            case "NOTIFICATION_LISTENER" -> getSystemService(NotificationManager.class).isNotificationListenerAccessGranted(new ComponentName(this,HostNotificationListener.class))?"AVAILABLE":"DENIED";
            case "OVERLAY" -> Settings.canDrawOverlays(this)?"AVAILABLE":"DENIED";
            case "NOTIFICATIONS" -> getSystemService(NotificationManager.class).areNotificationsEnabled()?"AVAILABLE":"DENIED";
            case "ALL_FILES" -> android.os.Environment.isExternalStorageManager()?"AVAILABLE":"DENIED";
            case "NFC" -> getPackageManager().hasSystemFeature("android.hardware.nfc")?"AVAILABLE":"UNAVAILABLE";
            case "SHIZUKU" -> YAndroidPrivilegeAdapters.shizuku(getClassLoader()).name();
            case "LSPOSED" -> HookBroker.connected()?"AVAILABLE":"UNAVAILABLE";
            default -> "UNAVAILABLE";
        };
    }
    private void operationReply(String request,String operation,String result,String origin){
        if(!active||!java.util.Objects.equals(session,origin))return;
        Bundle b=new Bundle();b.putString(REQUEST,request);b.putString(OPERATION,operation);b.putString(STATUS,result);
        send(OPERATION_RESULT,b);
    }
    private void handleOperation(String request,String operation,String target){
        if(request==null||!request.matches("[a-zA-Z0-9_.-]{1,64}")||operation==null||target==null||target.length()>4096)return;
        if(java.util.Set.of("log_capture_start","perfetto_capture_start","log_capture_stop","log_capture_mark","log_capture_status","log_capture_import","log_capture_clear").contains(operation)){
            backgroundLogOperation(request,operation,target);return;
        }
        if("stop_screen_capture".equals(operation)){
            if(entry.capabilities().contains("ACCESSIBILITY")&&entry.capabilities().contains("OVERLAY"))HostCaptureOverlay.stop(this,entry);
            operationReply(request,operation,"COMPLETED",session);return;
        }
        if("start_screen_capture".equals(operation)){
            String origin=session;
            final boolean persistent="persistent".equals(target);final boolean repeat="repeat".equals(target)||persistent;if(!target.isEmpty()&&!repeat){operationReply(request,operation,"INVALID_REQUEST",origin);return;}
            if(!entry.capabilities().contains("ACCESSIBILITY")||!entry.capabilities().contains("OVERLAY"))return;
            if(permissionPrompt){operationReply(request,operation,"BUSY",origin);return;}
            permissionPrompt=true;
            new AlertDialog.Builder(this).setTitle(entry.label()).setMessage((persistent?"Remember this floating button after an unexpected Suite process restart? Only the button is restored, never a screenshot. ":repeat?"Keep the draggable floating button until you close it? It will stay active while Suite and its permissions remain available. ":"Show a floating capture button for one session? ")+"Only an explicit tap captures a screen. Protected windows are not bypassed. Long-press the button to close.")
                .setNegativeButton("Cancel",(d,w)->{permissionPrompt=false;operationReply(request,operation,"DENIED",origin);})
                .setOnCancelListener(d->permissionPrompt=false)
                .setPositiveButton("Continue",(d,w)->{permissionPrompt=false;boolean ok=HostCaptureOverlay.start(this,entry,repeat,persistent);operationReply(request,operation,ok?"OVERLAY_READY":"GRANT_ACCESSIBILITY_AND_OVERLAY",origin);}).show();
            return;
        }
        if("select_document".equals(operation)){selectDocument(request,target);return;}
        if("net_profile_key_import".equals(operation)){selectNetworkKey(request,target);return;}
        if("export_document".equals(operation)){exportDocument(request,target);return;}
        if("export_text".equals(operation)){exportText(request,target);return;}
        if("watch_start".equals(operation)){startWatch(request,target);return;}
        if("watch_stop".equals(operation)){stopWatch();operationReply(request,operation,"COMPLETED",session);return;}
        if("read_nfc_tag".equals(operation)){readNfcTag(request,operation);return;}
        if(!"force_stop".equals(operation)){handleDataOperation(request,operation,target);return;}
        if(request==null||!request.matches("[a-zA-Z0-9_.-]{1,64}")||!"force_stop".equals(operation)||
                !entry.capabilities().contains("ROOT")||!CommonRootCommand.validPackage(target)||
                target.equals(getPackageName())||target.equals(entry.pkg())||target.equals("android")||target.equals("com.android.systemui"))return;
        String origin=session;
        if(permissionPrompt){operationReply(request,operation,"BUSY",origin);return;}
        android.content.pm.ApplicationInfo info;
        try{info=getPackageManager().getApplicationInfo(target,0);}
        catch(android.content.pm.PackageManager.NameNotFoundException e){operationReply(request,operation,"PACKAGE_NOT_VISIBLE",origin);return;}
        if((info.flags&android.content.pm.ApplicationInfo.FLAG_SYSTEM)!=0){operationReply(request,operation,"SYSTEM_PACKAGE_DENIED",origin);return;}
        permissionPrompt=true;
        new AlertDialog.Builder(this).setTitle(entry.label())
            .setMessage("Force stop "+info.loadLabel(getPackageManager())+" ("+target+") through Root?")
            .setNegativeButton("Deny",(d,w)->{permissionPrompt=false;operationReply(request,operation,"DENIED",origin);})
            .setOnCancelListener(d->{permissionPrompt=false;operationReply(request,operation,"DENIED",origin);})
            .setPositiveButton("Force stop",(d,w)->{
                permissionPrompt=false;
                worker.execute(()->{
                    var coordinator=new com.yagay.common.services.PrivilegeCoordinator();
                    int user=android.os.Process.myUid()/100000;
                    String result;
                    try(AutoCloseable lease=coordinator.registerOwned(com.yagay.common.services.PrivilegeCoordinator.rootStop(java.util.Set.of(target),()->user))){
                        var r=coordinator.execute(new com.yagay.common.services.PrivilegeCoordinator.Request(operation,target,user,true),
                            java.util.List.of(com.yagay.common.services.PrivilegeCoordinator.Mode.ROOT));
                        result=r.completed()?"COMPLETED":r.code();
                    }catch(Exception e){result="FAILED";}
                    String status=result;runOnUiThread(()->operationReply(request,operation,status,origin));
                });
            }).show();
    }
    private void backgroundLogOperation(String request,String operation,String target){
        String origin=session;
        if(!target.isEmpty()||!entry.capabilities().contains("ROOT")||!entry.capabilities().contains("NOTIFICATIONS")){
            operationReply(request,operation,"DENIED",origin);return;
        }
        Runnable action=()->{
            if(!active||!java.util.Objects.equals(origin,session))return;
            var fresh=catalog.find(entry.pkg());if(fresh==null||!fresh.equals(entry)||!catalog.enabled(fresh))return;
            try{
                String result="COMPLETED";String payload="";
                switch(operation){
                    case "log_capture_start" -> result=HostLogCaptureService.start(this,entry);
                    case "perfetto_capture_start" -> result=HostLogCaptureService.start(this,entry,true);
                    case "log_capture_stop" -> result=HostLogCaptureService.stop(this,entry);
                    case "log_capture_mark" -> result=HostLogCaptureService.mark(entry);
                    case "log_capture_status" -> payload=HostLogCaptureService.status(this,entry);
                    case "log_capture_clear" -> result=HostLogCaptureService.clear(this,entry);
                    case "log_capture_import" -> {
                        Uri uri=HostLogCaptureService.completedUri(this,entry);
                        if(uri==null){operationReply(request,operation,"NO_FINISHED_CAPTURE",origin);return;}
                        grantUriPermission(entry.pkg(),uri,Intent.FLAG_GRANT_READ_URI_PERMISSION);documentGrants.add(uri);
                        payload=new org.json.JSONObject(HostLogCaptureService.status(this,entry)).put("uri",uri.toString()).toString();
                    }
                }
                Bundle b=new Bundle();b.putString(REQUEST,request);b.putString(OPERATION,operation);b.putString(STATUS,result);b.putString(PAYLOAD,payload);send(OPERATION_RESULT,b);
            }catch(Exception e){operationReply(request,operation,"FAILED",origin);}
        };
        if(java.util.Set.of("log_capture_start","perfetto_capture_start","log_capture_import","log_capture_clear").contains(operation)){
            if(permissionPrompt){operationReply(request,operation,"BUSY",origin);return;}permissionPrompt=true;
            String explanation=switch(operation){
                case "log_capture_start" -> "Capture all device logcat entries through Root, even when this page is closed? Logs may contain private information. A visible notification provides Stop. Capture ends after 15 minutes or 4 MiB, and replaces this plugin's previous host capture. No automatic restart.";
                case "perfetto_capture_start" -> "Record a 15-second Perfetto system trace through Root? This can contain process and system activity. The prior host capture is replaced. Stop is available in the notification; incomplete traces cannot be imported.";
                case "log_capture_import" -> "Grant this signed plugin read-only access to its completed device log or trace capture? It may contain private information.";
                default -> "Delete this plugin's host-side captured log? Imported diagnostic sessions are not deleted.";
            };
            new AlertDialog.Builder(this).setTitle(entry.label()).setMessage(explanation)
                .setPositiveButton("Continue",(d,w)->{permissionPrompt=false;action.run();})
                .setNegativeButton("Cancel",(d,w)->{permissionPrompt=false;operationReply(request,operation,"DENIED",origin);})
                .setOnCancelListener(d->permissionPrompt=false).show();
        }else action.run();
    }
    private void selectNetworkKey(String request,String profile){
        if(!entry.capabilities().contains("NETWORK")||!profile.matches("[0-9a-fA-F-]{36}")){operationReply(request,"net_profile_key_import","DENIED",session);return;}
        if(documentRequest!=null||permissionPrompt){operationReply(request,"net_profile_key_import","BUSY",session);return;}
        String origin=session;permissionPrompt=true;
        new AlertDialog.Builder(this).setTitle(entry.label()).setMessage("Import a private SSH key for "+HostNetworkOperations.profileSummary(this,entry,profile)+"? The chosen file is encrypted in Suite; its bytes are not sent to the plugin. Unencrypted keys will briefly exist in private host cache during authentication.")
            .setNegativeButton("Cancel",(d,w)->{permissionPrompt=false;operationReply(request,"net_profile_key_import","DENIED",origin);})
            .setOnCancelListener(d->permissionPrompt=false)
            .setPositiveButton("Select file",(d,w)->{
                permissionPrompt=false;if(!active||!java.util.Objects.equals(origin,session))return;
                documentRequest=request;documentOperation="net_profile_key_import";documentParameter=profile;selectedDocument=null;
                try{startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                    .setType("*/*").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION),901);}
                catch(ActivityNotFoundException e){documentRequest=null;documentParameter="";operationReply(request,"net_profile_key_import","UNAVAILABLE",session);}
            }).show();
    }
    private void selectDocument(String request,String mime){
        if(documentRequest!=null||permissionPrompt){operationReply(request,"select_document","BUSY",session);return;}
        if(!java.util.Set.of("image/*","application/octet-stream","application/json","application/zip","application/pdf","text/*","*/*").contains(mime)){operationReply(request,"select_document","INVALID_MIME",session);return;}
        documentRequest=request;documentOperation="select_document";documentParameter="";selectedDocument=null;
        try{startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
            .setType(mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION),901);}
        catch(ActivityNotFoundException e){documentRequest=null;operationReply(request,"select_document","UNAVAILABLE",session);}
    }
    private void exportDocument(String request,String target){
        if(documentRequest!=null||permissionPrompt){operationReply(request,"export_document","BUSY",session);return;}
        if(!target.matches("[A-Za-z0-9_.-]{1,100}\\.zip")||target.contains("..")){operationReply(request,"export_document","INVALID_NAME",session);return;}
        documentRequest=request;documentOperation="export_document";documentParameter="";selectedDocument=null;
        try{startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
            .setType("application/zip").putExtra(Intent.EXTRA_TITLE,target).addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION),901);}
        catch(ActivityNotFoundException e){documentRequest=null;operationReply(request,"export_document","UNAVAILABLE",session);}
    }
    private void exportText(String request,String target){
        if(documentRequest!=null||permissionPrompt){operationReply(request,"export_text","BUSY",session);return;}
        if(!target.matches("[A-Za-z0-9_.-]{1,100}\\.txt")||target.contains("..")){operationReply(request,"export_text","INVALID_NAME",session);return;}
        documentRequest=request;documentOperation="export_text";documentParameter="";selectedDocument=null;
        try{startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
            .setType("text/plain").putExtra(Intent.EXTRA_TITLE,target).addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION),901);}
        catch(ActivityNotFoundException e){documentRequest=null;operationReply(request,"export_text","UNAVAILABLE",session);}
    }
    private void stopWatch(){
        watchGeneration++;
        if(watchFuture!=null){watchFuture.cancel(true);watchFuture=null;}
    }
    private void startWatch(String request,String target){
        if(!entry.capabilities().contains("ROOT")){operationReply(request,"watch_start","DENIED",session);return;}
        if(permissionPrompt||watchFuture!=null){operationReply(request,"watch_start","BUSY",session);return;}
        final String kind,argument; final int interval;
        try{
            var a=new org.json.JSONObject(target);kind=a.getString("kind");argument=a.optString("argument");interval=a.optInt("interval",3);
            if(!java.util.Set.of("read_logcat","process_ticks","process_ticks_all","system_metrics","gpu_metrics","uid_network").contains(kind)||interval<2||interval>10||
                ("process_ticks".equals(kind)?!argument.matches("[1-9][0-9]{0,8}(,[1-9][0-9]{0,8}){0,31}"):!argument.isEmpty()))throw new IllegalArgumentException();
        }catch(Exception e){operationReply(request,"watch_start","INVALID_REQUEST",session);return;}
        final String origin=session;permissionPrompt=true;
        new AlertDialog.Builder(this).setTitle(entry.label()).setMessage("Allow repeated "+kind+" read-only Root sampling every "+interval+" seconds for up to 10 minutes while this page is open? "+argument+
            ("read_logcat".equals(kind)?"\nLogs may contain private information. Busy log buffers may lose entries.":""))
            .setNegativeButton("Deny",(d,w)->{permissionPrompt=false;operationReply(request,"watch_start","DENIED",origin);})
            .setOnCancelListener(d->{permissionPrompt=false;operationReply(request,"watch_start","DENIED",origin);})
            .setPositiveButton("Start",(d,w)->{
                permissionPrompt=false;if(!active||!java.util.Objects.equals(origin,session))return;
                final long generation=++watchGeneration;final long started=SystemClock.elapsedRealtime();
                watchFuture=watchWorker.scheduleWithFixedDelay(()->{
                    if(Thread.currentThread().isInterrupted())return;
                    PluginCatalog freshCatalog=new PluginCatalog(getApplicationContext());var fresh=freshCatalog.find(entry.pkg());
                    if(fresh==null||!fresh.equals(entry)||!freshCatalog.enabled(fresh)||SystemClock.elapsedRealtime()-started>=600000){
                        handler.post(()->{if(generation==watchGeneration){stopWatch();operationReply(request,"watch_start","ENDED",origin);}});return;
                    }
                    HostOperations.Result result=HostOperations.run(getApplicationContext(),entry,kind,argument);
                    final long elapsed=SystemClock.elapsedRealtime();
                    handler.post(()->{
                        if(generation!=watchGeneration||!active||!java.util.Objects.equals(origin,session))return;
                        if(!"COMPLETED".equals(result.status())){stopWatch();operationReply(request,"watch_start",result.status(),origin);return;}
                        try{Bundle response=new Bundle();response.putString(REQUEST,request);response.putString(OPERATION,"watch_start");response.putString(STATUS,"SAMPLE");
                            response.putString(PAYLOAD,new org.json.JSONObject().put("kind",kind).put("elapsed",elapsed).put("data",result.payload()).toString());send(OPERATION_RESULT,response);}
                        catch(Exception e){stopWatch();operationReply(request,"watch_start","FAILED",origin);}
                    });
                },0,interval,java.util.concurrent.TimeUnit.SECONDS);
            }).show();
    }
    @Override protected void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);
        if(request!=901||documentRequest==null)return;
        selectedDocument=result==RESULT_OK&&data!=null?data.getData():null;documentReturned=true;deliverDocument();
    }
    private boolean documentReturned;
    private void deliverDocument(){
        if(!active||!ready||documentRequest==null||!documentReturned)return;
        String request=documentRequest,operation=documentOperation,parameter=documentParameter;Uri uri=selectedDocument;documentRequest=null;documentParameter="";selectedDocument=null;documentReturned=false;
        if(uri==null||!"content".equals(uri.getScheme())){operationReply(request,operation,"CANCELLED",session);return;}
        try{
            var fresh=catalog.find(entry.pkg());if(fresh==null||!fresh.equals(entry)||!catalog.enabled(fresh))return;
            if("net_profile_key_import".equals(operation)){
                String origin=session;
                worker.execute(()->{HostOperations.Result result=HostNetworkOperations.importKey(this,entry,parameter,uri);handler.post(()->operationReply(request,operation,result.status(),origin));});
                return;
            }
            grantUriPermission(entry.pkg(),uri,("export_document".equals(operation)||"export_text".equals(operation))?Intent.FLAG_GRANT_WRITE_URI_PERMISSION:Intent.FLAG_GRANT_READ_URI_PERMISSION);documentGrants.add(uri);
            Bundle b=new Bundle();b.putString(REQUEST,request);b.putString(OPERATION,operation);
            b.putString(STATUS,"COMPLETED");b.putString(PAYLOAD,uri.toString());send(OPERATION_RESULT,b);
        }catch(RuntimeException e){operationReply(request,operation,"GRANT_FAILED",session);}
    }
    private void stopNfcReader(){
        nfcGeneration++;
        if(nfcReader!=null){try{nfcReader.disableReaderMode(this);}catch(RuntimeException ignored){}nfcReader=null;}
    }
    private void readNfcTag(String request,String operation){
        String origin=session;
        if(!entry.capabilities().contains("NFC"))return;
        if(permissionPrompt){operationReply(request,operation,"BUSY",origin);return;}
        permissionPrompt=true;
        new AlertDialog.Builder(this).setTitle(entry.label()).setMessage("Read the UID and publicly exposed technology metadata of the next nearby NFC tag? No tag data is written.")
            .setNegativeButton("Cancel",(d,w)->{permissionPrompt=false;operationReply(request,operation,"DENIED",origin);})
            .setOnCancelListener(d->{permissionPrompt=false;operationReply(request,operation,"DENIED",origin);})
            .setPositiveButton("Read",(d,w)->{
                permissionPrompt=false;
                stopNfcReader();
                var adapter=android.nfc.NfcAdapter.getDefaultAdapter(this);
                if(adapter==null||!adapter.isEnabled()){operationReply(request,operation,"NFC_UNAVAILABLE",origin);return;}
                nfcReader=adapter;long generation=nfcGeneration;
                try{
                    adapter.enableReaderMode(this,tag->{
                        try{
                            org.json.JSONObject out=new org.json.JSONObject().put("uid",hex(tag.getId()));
                            var a=android.nfc.tech.NfcA.get(tag);
                            if(a!=null){out.put("sak",String.format(java.util.Locale.ROOT,"%02X",a.getSak()&255));out.put("atqa",hex(a.getAtqa()));}
                            out.put("technologies",new org.json.JSONArray(java.util.Arrays.asList(tag.getTechList())));
                            String payload=out.toString();
                            runOnUiThread(()->{
                                if(!active||!java.util.Objects.equals(session,origin)||nfcReader!=adapter||nfcGeneration!=generation)return;
                                stopNfcReader();Bundle b=new Bundle();b.putString(REQUEST,request);b.putString(OPERATION,operation);
                                b.putString(STATUS,"COMPLETED");b.putString(PAYLOAD,payload);send(OPERATION_RESULT,b);
                            });
                        }catch(Exception e){runOnUiThread(()->{if(nfcReader!=adapter||nfcGeneration!=generation)return;stopNfcReader();operationReply(request,operation,"READ_FAILED",origin);});}
                    },android.nfc.NfcAdapter.FLAG_READER_NFC_A|android.nfc.NfcAdapter.FLAG_READER_NFC_B|
                        android.nfc.NfcAdapter.FLAG_READER_NFC_F|android.nfc.NfcAdapter.FLAG_READER_NFC_V|
                        android.nfc.NfcAdapter.FLAG_READER_SKIP_NDEF_CHECK,null);
                    handler.postDelayed(()->{if(nfcReader==adapter&&nfcGeneration==generation&&java.util.Objects.equals(session,origin)){stopNfcReader();operationReply(request,operation,"TIMEOUT",origin);}},30000);
                }catch(RuntimeException error){stopNfcReader();operationReply(request,operation,"UNAVAILABLE",origin);}
            }).show();
    }
    private static String hex(byte[] bytes){
        if(bytes==null)return "";StringBuilder out=new StringBuilder();
        for(byte b:bytes)out.append(String.format(java.util.Locale.ROOT,"%02X",b&255));return out.toString();
    }
    private String hookRequestPrompt(String target){
        try{String p=new org.json.JSONObject(target).getString("target");
            if(p.length()>255)return "Invalid target";
            return "Publish settings and request LSPosed scope for "+p+"?"+(new org.json.JSONObject(target).getJSONObject("config").optBoolean("observeDialogMessages",false)?"\nCapture standard dialog messages from this selected app? They may include private information; editable dialogs and protected windows are excluded.":"")+(new org.json.JSONObject(target).optBoolean("allowSystem")?"\nSystem application hooks may affect device services. System-server hooks can require reboot or recovery if incompatible. Enable only if you accept this risk.":"");
        }catch(org.json.JSONException e){return "Invalid target";}
    }
    private String assetPrompt(String target){
        try{
            var args=new org.json.JSONObject(target);var domains=args.getJSONArray("domains");var files=args.getJSONArray("items");
            long total=0;for(int i=0;i<files.length()&&i<8;i++)total+=files.getJSONObject(i).optLong("max");
            return "Download "+files.length()+" HTTPS asset files (up to "+(total/1048576)+" MiB) from these approved domains and their subdomains?\n"+domains.toString();
        }catch(Exception e){return "Invalid asset request";}
    }
    private String networkPrompt(String operation,String target){
        try{
            var json=new org.json.JSONObject(target.isBlank()?"{}":target);
            if("net_profile_list".equals(operation))return "List saved network server profiles? Passwords remain in the host.";
            if("net_profile_key_remove".equals(operation))return "Remove stored SSH private key for "+HostNetworkOperations.profileSummary(this,entry,json.getString("id"))+"?";
            if("net_profile_delete".equals(operation))return "Delete this server profile? "+HostNetworkOperations.profileSummary(this,entry,json.getString("id"));
            if("net_connect".equals(operation)&&json.has("profile"))return "Connect to saved server "+HostNetworkOperations.profileSummary(this,entry,json.getString("profile"))+"? FTP is not encrypted.";
            if("net_connect".equals(operation)||"net_profile_save".equals(operation)){
                String protocol=json.getString("protocol"),host=json.getString("host");
                return ("net_profile_save".equals(operation)?"Save an encrypted server profile for ":"Connect ")+protocol+" to "+host+":"+json.optInt("port")+"? Credentials will not be logged."+
                    ("FTP".equals(protocol)?"\nFTP credentials and file data are not encrypted. Use FTPS or SFTP where possible.":"");
            }
            if("net_trust".equals(operation))return "Trust this SFTP host key only after independently verifying its fingerprint?\n"+json.getString("fingerprint");
            String path=json.optString("path"),local=json.optString("local"),destination=json.optString("destination");
            return "Allow "+operation+" for "+path+(destination.isBlank()?"":" → "+destination)+(local.isBlank()?"":" ↔ "+local)+
                ("net_delete".equals(operation)?"\nRemote directories may be recursively deleted; this may be irreversible.":"");
        }catch(Exception e){return "Invalid network request";}
    }
    private String transferPrompt(String target){
        try{
            org.json.JSONObject data=new org.json.JSONObject(target);java.net.URI url=java.net.URI.create(data.getString("url"));
            StringBuilder out=new StringBuilder("Schedule a verified HTTPS download from ").append(url.getHost()).append(url.getPath());
            org.json.JSONArray mirrors=data.optJSONArray("mirrors");if(mirrors!=null)for(int i=0;i<mirrors.length();i++){java.net.URI m=java.net.URI.create(mirrors.getString(i));out.append("\nMirror: ").append(m.getHost()).append(m.getPath());}
            out.append("\nWi-Fi only: ").append(data.optBoolean("wifiOnly")).append(" · unmetered only: ").append(data.optBoolean("unmetered")).append(" · charging: ").append(data.optBoolean("charging")).append(" · automatic retry: ").append(data.optBoolean("autoRetry",true)).append(" (max ").append(data.optInt("maxRetries",2)).append(")");
            if(data.optBoolean("fallback"))out.append("\nAllow single-stream fallback (restart from zero after interruption).");
            if(!data.optString("authorization").isEmpty())out.append("\nAuthorization will be encrypted in Suite and sent only to the primary HTTPS server.");
            if(!data.optString("sha256").isEmpty())out.append("\nExpected SHA-256: ").append(data.optString("sha256"));
            return out.toString();
        }catch(Exception e){return "Invalid download request";}
    }
    private String providerCopyPrompt(String target){
        try{
            var items=new org.json.JSONObject(target).getJSONArray("items");if(items.length()<1||items.length()>4)return "Invalid provider copy";
            StringBuilder b=new StringBuilder("Copy selected files between the connected network server and cloud accounts, or between cloud accounts? Maximum 128 MiB total; source files will not be deleted. Destination conflicts or incomplete copies are reported individually.");
            for(int i=0;i<items.length();i++){var a=items.getJSONObject(i);b.append("\n").append(a.getString("direction")).append(": ").append("cloud_to_cloud".equals(a.getString("direction"))?a.getString("source"):a.getString("net")).append(" ↔ ").append(a.getString("cloud")).append(" ").append(a.optString("name"));}
            return b.toString();
        }catch(Exception e){return "Invalid provider copy";}
    }
    private String cloudPrompt(String operation,String target){
        try{
            var data=new org.json.JSONObject(target);
            if("cloud_add".equals(operation))return "Connect cloud account "+data.getString("name")+" ("+data.getString("kind")+")? The access token is encrypted in YSuite and never displayed or logged.";
            StringBuilder prompt=new StringBuilder("Allow cloud operation: ").append(operation);
            for(String field:new String[]{"path","name","destination","local","query","id"}){
                String value=data.optString(field);
                if(!value.isBlank())prompt.append("\n").append(field).append(": ").append(value);
            }
            if("cloud_delete".equals(operation))prompt.append("\nThis may be irreversible.");
            return prompt.toString();
        }catch(Exception e){return "Invalid cloud request";}
    }
    private void handleDataOperation(String request,String operation,String target){
        String capability=HostOperations.capability(operation);
        if(capability==null||!entry.capabilities().contains(capability))return;
        String origin=session;
        if(permissionPrompt){operationReply(request,operation,"BUSY",origin);return;}
        permissionPrompt=true;
        String prompt=switch(operation){
            case "read_logcat" -> "Read recent device logs (may contain private information)?";
            case "process_ticks_all" -> "Read compact CPU counters for up to 512 processes?";
            case "process_ticks" -> "Read selected PID CPU counters through Root?";
            case "gpu_metrics" -> "Read available GPU counters through Root?";
            case "list_processes","process_page" -> "Read device process names through Root?";
            case "uid_network" -> "Read per-UID network counters and associated installed package names through Root?";
            case "shizuku_processes" -> "Read process names through Shizuku?";
            case "shizuku_force_stop" -> "Force-stop selected application through Shizuku?\n"+target;
            case "system_metrics" -> "Read aggregate CPU, memory and network counters through Root?";
            case "power_state" -> "Read actual Doze and standby bucket state for this package?\n"+target;
            case "doze_allow" -> "Add this app to the device idle allowlist?\n"+target;
            case "doze_remove" -> "Remove this app from the device idle allowlist?\n"+target;
            case "standby_active" -> "Set this app’s current standby bucket to active?\n"+target;
            case "media_mirror_audio_start" -> "Mirror actual reported media or, when absent, a verified active media-audio UID through Root? No fallback playback commands or duration.\n"+target;
            case "media_mirror_start" -> "Mirror the selected application’s reported media session through Suite? No fake playback state will be generated.\n"+target;
            case "media_mirror_stop" -> "Stop this plugin’s media mirror?";
            case "media_mirror_status" -> "Check this plugin’s media mirror?";
            case "media_sessions" -> "Read active media-session metadata?";
            case "media_play","media_pause","media_next","media_previous" -> "Send "+operation+" to "+target+"?";
            case "query_share" -> "List matching public Android intent entries?\n"+target;
            case "disable_component" -> "Disable this selected app component?\n"+target;
            case "enable_component" -> "Enable this selected app component?\n"+target;
            case "component_ledger" -> "List component state changes previously managed by this plugin?";
            case "component_restore" -> "Restore this component to the recorded prior state?\n"+target;
            case "component_reapply" -> "Reapply this component’s recorded desired state?\n"+target;
            case "list_files" -> "List shared storage directory: "+target;
            case "mkdir" -> "Create folder?\n"+target;
            case "copy_file" -> "Copy file? Existing destination will not be overwritten.\n"+target;
            case "copy_tree" -> "Copy this directory and its files? No overwrite.\n"+target;
            case "zip_create" -> "Create ZIP archive? No overwrite.\n"+target;
            case "zip_extract" -> "Extract ZIP to a new directory? No overwrite.\n"+target;
            case "move_file" -> "Move / rename file? Existing destination will not be overwritten.\n"+target;
            case "delete_file" -> "Permanently delete selected file or empty folder?\n"+target;
            case "list_notifications" -> "Read current notification titles and text?";
            case "apply_hook_config" -> hookRequestPrompt(target);
            case "hook_config_status" -> "Read this plugin’s configuration delivery status for "+target+"?";
            case "asset_fetch" -> assetPrompt(target);
            case "provider_copy" -> providerCopyPrompt(target);
            case "cloud_add","cloud_forget","cloud_delete","cloud_list","cloud_search","cloud_info","cloud_mkdir","cloud_create","cloud_upload","cloud_download","cloud_rename","cloud_copy","cloud_move" -> cloudPrompt(operation,target);
            case "net_profile_save","net_profile_list","net_profile_delete","net_profile_key_remove","net_connect","net_trust","net_disconnect","net_list","net_info","net_size","net_search","net_checksum","net_mkdir","net_rename","net_copy","net_move","net_delete","net_download","net_upload" -> networkPrompt(operation,target);
            case "enqueue_download" -> "Download this URL through YSuite?\n"+target;
            case "range_enqueue" -> transferPrompt(target);
            case "range_list" -> "Read this plugin’s segmented transfers?";
            case "range_pause","range_resume","range_remove" -> "Apply "+operation+" to "+target+"?";
            case "cancel_download" -> "Cancel and remove download "+target+"?";
            case "retry_download" -> "Retry failed download "+target+"?";
            default -> "List this plugin’s downloads?";
        };
        new AlertDialog.Builder(this).setTitle(entry.label()).setMessage(prompt)
            .setNegativeButton("Deny",(d,w)->{permissionPrompt=false;operationReply(request,operation,"DENIED",origin);})
            .setOnCancelListener(d->{permissionPrompt=false;operationReply(request,operation,"DENIED",origin);})
            .setPositiveButton("Continue",(d,w)->{
                permissionPrompt=false;
                worker.execute(()->{
                    var fresh=new PluginCatalog(getApplicationContext()).find(entry.pkg());
                    HostOperations.Result result=fresh==null||!fresh.equals(entry)||!catalog.enabled(fresh)?new HostOperations.Result("PLUGIN_NOT_AUTHORIZED",""):"apply_hook_config".equals(operation)?HookBroker.apply(entry,target):HostOperations.run(getApplicationContext(),entry,operation,target);
                    runOnUiThread(()->{
                        if(!active||!java.util.Objects.equals(session,origin)){
                            if("asset_fetch".equals(operation)&&"COMPLETED".equals(result.status()))HostAssetBundle.discard(getApplicationContext(),result.payload());
                            return;
                        }
                        if("asset_fetch".equals(operation)&&"COMPLETED".equals(result.status()))try{
                            var assets=new org.json.JSONArray(result.payload());for(int i=0;i<assets.length();i++)documentGrants.add(Uri.parse(assets.getJSONObject(i).getString("uri")));
                        }catch(Exception e){HostAssetBundle.discard(getApplicationContext(),result.payload());}
                        Bundle data=new Bundle();data.putString(REQUEST,request);data.putString(OPERATION,operation);
                        data.putString(STATUS,result.status());
                        String payload=result.payload();data.putString(PAYLOAD,payload.length()>131072?"":payload);
                        send(OPERATION_RESULT,data);
                    });
                });
            }).show();
    }
    private void openSettings(String c){
        Intent i=switch(c){
            case "ACCESSIBILITY" -> new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS);
            case "NOTIFICATION_LISTENER" -> new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS);
            case "OVERLAY" -> new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,Uri.parse("package:"+getPackageName()));
            case "ALL_FILES" -> new Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,Uri.parse("package:"+getPackageName()));
            case "NOTIFICATIONS" -> new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE,getPackageName());
            default -> null;
        };if(i!=null)try{startActivity(i);}catch(ActivityNotFoundException ignored){}
    }
}
