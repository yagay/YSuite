package com.yagay.ysuite.dynamic;

import android.accessibilityservice.AccessibilityService;
import android.content.*;
import android.graphics.Bitmap;
import android.graphics.PixelFormat;
import android.net.Uri;
import android.os.*;
import android.provider.Settings;
import android.view.*;
import android.widget.*;
import androidx.core.content.FileProvider;
import java.io.*;
import java.util.UUID;
import java.util.concurrent.*;
import static com.yagay.ysuite.pluginsdk.PluginProtocol.*;

/** Host-owned interactive capture overlay. Every screenshot requires a fresh user tap; no background capture. */
final class HostCaptureOverlay {
    private static final Handler MAIN=new Handler(Looper.getMainLooper());
    private static final ExecutorService IO=Executors.newSingleThreadExecutor();
    private static HostCaptureOverlay active;
    private final Context context;private final PluginCatalog.Entry entry;private final WindowManager windows;
    private String token=UUID.randomUUID().toString().replace("-","");
    private View window;private boolean closed,bound;private final boolean repeat,persistent;private int offsetX=0,offsetY=80;private Uri grant;private File file;
    private final Runnable expiry=()->finish("Capture expired");
    private final Runnable authorizationPoll=new Runnable(){public void run(){
        if(closed)return;
        if(!authorized()||!Settings.canDrawOverlays(context)||HostAccessibility.current()==null){finish("Capture authorization revoked");return;}
        MAIN.postDelayed(this,3000);
    }};
    private final ServiceConnection connection;
    private final Messenger callback;
    private HostCaptureOverlay(Context c,PluginCatalog.Entry e,boolean repeat,boolean persistent){
        context=c.getApplicationContext();entry=e;this.repeat=repeat;this.persistent=persistent;windows=context.getSystemService(WindowManager.class);
        callback=new Messenger(new Handler(Looper.getMainLooper(),m->{
            if(!closed&&m.what==CAPTURE_RESULT&&m.sendingUid==entry.uid()&&token.equals(m.getData().getString(SESSION))){
                Bundle b=m.getData();String result=b.getString(PAYLOAD,"");
                cleanupDelivery();
                if("COMPLETED".equals(b.getString(STATUS))&&result.length()<=64000)showResult(result);
                else recover("Recognition failed");
            }return true;
        }));
        connection=new ServiceConnection(){
            public void onServiceConnected(ComponentName name,IBinder binder){
                if(closed||grant==null||!name.equals(entry.service())||!authorized()){finish("Capture authorization expired");return;}
                Bundle b=new Bundle();b.putString(SESSION,token);b.putString(PAYLOAD,grant.toString());
                Message m=Message.obtain(null,CAPTURE_REQUEST);m.setData(b);m.replyTo=callback;
                try{new Messenger(binder).send(m);}catch(RemoteException e){finish("Plugin disconnected");}
            }
            public void onServiceDisconnected(ComponentName name){finish("Plugin disconnected");}
            public void onBindingDied(ComponentName name){finish("Plugin updated");}
            public void onNullBinding(ComponentName name){finish("Plugin unavailable");}
        };
    }
    static boolean start(Context context,PluginCatalog.Entry entry){return start(context,entry,false);}
    static boolean start(Context context,PluginCatalog.Entry entry,boolean repeat){return start(context,entry,repeat,false);}
    static boolean start(Context context,PluginCatalog.Entry entry,boolean repeat,boolean persistent){
        if(!Settings.canDrawOverlays(context)||HostAccessibility.current()==null)return false;
        if(active!=null)active.finish("");
        var capture=new HostCaptureOverlay(context,entry,repeat,persistent);
        if(!capture.authorized())return false;
        active=capture;capture.showButton();if(persistent&&!capture.closed)capture.remember();if(!capture.closed)MAIN.postDelayed(capture.authorizationPoll,3000);return !capture.closed;
    }
    static void revoke(PluginCatalog.Entry entry){MAIN.post(()->{if(active!=null&&active.entry.equals(entry))active.finish("Plugin disabled");});}
    static android.content.SharedPreferences restorePrefs(Context c){return c.getSharedPreferences("capture_overlay_restore",Context.MODE_PRIVATE);}
    private void remember(){restorePrefs(context).edit().putString("pkg",entry.pkg()).putLong("epoch",entry.epoch()).putLong("version",entry.version()).putInt("x",offsetX).putInt("y",offsetY).apply();}
    static void restore(Context context){MAIN.post(()->{
        if(active!=null||HostAccessibility.current()==null)return;
        var prefs=restorePrefs(context);String pkg=prefs.getString("pkg","");if(pkg.isEmpty())return;
        var catalog=new PluginCatalog(context);var e=catalog.find(pkg);
        if(e==null||e.epoch()!=prefs.getLong("epoch",-1)||e.version()!=prefs.getLong("version",-1)||!catalog.enabled(e)||!Settings.canDrawOverlays(context)){prefs.edit().clear().apply();return;}
        int x=prefs.getInt("x",0),y=prefs.getInt("y",80);
        if(start(context,e,true,true)&&active!=null){var capture=active;var dm=context.getResources().getDisplayMetrics();capture.offsetX=Math.max(0,Math.min(x,dm.widthPixels/2));capture.offsetY=Math.max(0,Math.min(y,dm.heightPixels/2));capture.showButton();if(!capture.closed)capture.remember();}
    });}
    static void accessibilityLost(){MAIN.post(()->{if(active!=null&&HostAccessibility.current()==null)active.finish("Accessibility disconnected");});}
    static boolean stop(Context context,PluginCatalog.Entry entry){var prefs=restorePrefs(context);if(entry.pkg().equals(prefs.getString("pkg",""))&&entry.epoch()==prefs.getLong("epoch",-1))prefs.edit().clear().apply();if(active==null||!active.entry.equals(entry))return false;active.finish("");return true;}
    static void clearStale(Context context){
        File dir=new File(context.getCacheDir(),"plugin-capture");File[] list=dir.listFiles();
        if(list!=null)for(File f:list)if(f.isFile())f.delete();
    }
    private boolean authorized(){
        PluginCatalog catalog=new PluginCatalog(context);var current=catalog.find(entry.pkg());
        return current!=null&&current.equals(entry)&&catalog.enabled(current)&&current.capabilities().contains("ACCESSIBILITY")&&current.capabilities().contains("OVERLAY");
    }
    private void showButton(){
        Button button=new Button(context);button.setText("OCR · "+entry.label());button.setOnClickListener(v->capture());
        button.setOnLongClickListener(v->{finish("");return true;});
        button.setOnTouchListener(new View.OnTouchListener(){
            float x,y;int initialX,initialY;boolean dragging;
            public boolean onTouch(View v,android.view.MotionEvent ev){
                switch(ev.getActionMasked()){
                    case MotionEvent.ACTION_DOWN -> {x=ev.getRawX();y=ev.getRawY();initialX=offsetX;initialY=offsetY;dragging=false;}
                    case MotionEvent.ACTION_MOVE -> {
                        float dx=ev.getRawX()-x,dy=ev.getRawY()-y;
                        if(!dragging&&Math.hypot(dx,dy)>ViewConfiguration.get(context).getScaledTouchSlop()){dragging=true;v.cancelLongPress();v.setPressed(false);}
                        if(dragging&&window==button&&button.getLayoutParams() instanceof WindowManager.LayoutParams lp){
                            var dm=context.getResources().getDisplayMetrics();
                            offsetX=Math.max(0,Math.min(Math.max(0,dm.widthPixels-button.getWidth()),initialX-(int)dx));
                            offsetY=Math.max(0,Math.min(Math.max(0,dm.heightPixels-button.getHeight()),initialY+(int)dy));
                            lp.x=offsetX;lp.y=offsetY;try{windows.updateViewLayout(button,lp);}catch(RuntimeException e){finish("Overlay unavailable");}
                            return true;
                        }
                    }
                    case MotionEvent.ACTION_UP,MotionEvent.ACTION_CANCEL -> {if(dragging){dragging=false;if(persistent)remember();return true;}}
                }return false;
            }
        });
        show(button,false);MAIN.removeCallbacks(expiry);if(!repeat)MAIN.postDelayed(expiry,5*60*1000L);
    }
    private void show(View view,boolean focus){
        removeWindow();window=view;
        var lp=new WindowManager.LayoutParams(focus?Math.min(720,context.getResources().getDisplayMetrics().widthPixels-32):WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            focus?0:WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,PixelFormat.TRANSLUCENT);
        lp.gravity=Gravity.TOP|Gravity.END;lp.x=focus?0:offsetX;lp.y=focus?80:offsetY;
        try{windows.addView(view,lp);}catch(RuntimeException e){finish("Overlay unavailable");}
    }
    private void capture(){
        if(closed||!authorized()){finish("Plugin disabled");return;}
        token=UUID.randomUUID().toString().replace("-","");removeWindow();MAIN.removeCallbacks(expiry);MAIN.postDelayed(expiry,120000);
        MAIN.postDelayed(()->{
            if(closed)return;var service=HostAccessibility.current();if(service==null){finish("Accessibility disconnected");return;}
            try{
                service.takeScreenshot(android.view.Display.DEFAULT_DISPLAY,IO,new AccessibilityService.TakeScreenshotCallback(){
                    @Override public void onSuccess(AccessibilityService.ScreenshotResult shot){
                        android.hardware.HardwareBuffer buffer=shot.getHardwareBuffer();File saved=null;
                        try{
                            Bitmap hardware=Bitmap.wrapHardwareBuffer(buffer,shot.getColorSpace());
                            if(hardware==null)throw new IOException("capture unavailable");
                            Bitmap image=hardware.copy(Bitmap.Config.ARGB_8888,false);hardware.recycle();
                            if(image==null)throw new IOException("capture unavailable");
                            File dir=new File(context.getCacheDir(),"plugin-capture");if(!dir.isDirectory()&&!dir.mkdirs())throw new IOException("cache");
                            saved=File.createTempFile("shot-",".png",dir);
                            try(FileOutputStream out=new FileOutputStream(saved)){if(!image.compress(Bitmap.CompressFormat.PNG,100,out))throw new IOException("encode");}
                            finally{image.recycle();}
                            File completed=saved;MAIN.post(()->deliver(completed));saved=null;
                        }catch(Exception|LinkageError e){MAIN.post(()->recover("Capture failed"));}
                        finally{buffer.close();if(saved!=null)saved.delete();}
                    }
                    @Override public void onFailure(int error){MAIN.post(()->recover("Screenshot unavailable: "+error));}
                });
            }catch(RuntimeException e){recover("Screenshot unavailable");}
        },350);
    }
    private void deliver(File image){
        if(closed||!authorized()){image.delete();finish("");return;}
        file=image;
        try{
            grant=FileProvider.getUriForFile(context,context.getPackageName()+".plugin.install",file);
            context.grantUriPermission(entry.pkg(),grant,Intent.FLAG_GRANT_READ_URI_PERMISSION);
            bound=context.bindService(new Intent(EVENT_ACTION).setComponent(entry.service()),connection,Context.BIND_AUTO_CREATE);
            if(!bound)finish("Plugin unavailable");
        }catch(RuntimeException e){finish("Capture delivery failed");}
    }
    private void showResult(String text){
        MAIN.removeCallbacks(expiry);
        if(closed||!authorized()){finish("");return;}
        LinearLayout content=new LinearLayout(context);content.setOrientation(LinearLayout.VERTICAL);content.setPadding(18,18,18,18);
        content.setBackgroundColor(android.graphics.Color.WHITE);
        TextView result=new TextView(context);result.setTextColor(android.graphics.Color.BLACK);result.setTextIsSelectable(true);result.setText(text.isBlank()?"No text recognized":text);
        ScrollView scroll=new ScrollView(context);scroll.addView(result);content.addView(scroll,new LinearLayout.LayoutParams(-1,Math.min(700,context.getResources().getDisplayMetrics().heightPixels/2)));
        Button close=new Button(context);close.setText(repeat?"Return to floating button":"Close");close.setOnClickListener(v->{if(repeat)recover("");else finish("");});content.addView(close);
        if(repeat){Button stop=new Button(context);stop.setText("Stop floating capture");stop.setOnClickListener(v->finish(""));content.addView(stop);}
        show(content,true);MAIN.postDelayed(expiry,5*60*1000L);
    }
    private void recover(String reason){
        if(closed)return;
        if(!repeat||!authorized()){finish(reason);return;}
        cleanupDelivery();removeWindow();MAIN.removeCallbacks(expiry);
        if(!reason.isEmpty())Toast.makeText(context,reason,Toast.LENGTH_SHORT).show();
        showButton();
    }
    private void cleanupDelivery(){
        if(bound){bound=false;try{context.unbindService(connection);}catch(IllegalArgumentException ignored){}}
        if(grant!=null){try{context.revokeUriPermission(entry.pkg(),grant,Intent.FLAG_GRANT_READ_URI_PERMISSION);}catch(RuntimeException ignored){}grant=null;}
        if(file!=null){file.delete();file=null;}
    }
    private void removeWindow(){if(window!=null){try{windows.removeViewImmediate(window);}catch(RuntimeException ignored){}window=null;}}
    private void finish(String reason){
        if(closed)return;closed=true;if(persistent)restorePrefs(context).edit().clear().apply();MAIN.removeCallbacks(expiry);MAIN.removeCallbacks(authorizationPoll);cleanupDelivery();removeWindow();if(active==this)active=null;
        if(!reason.isEmpty())Toast.makeText(context,reason,Toast.LENGTH_SHORT).show();
    }
}
