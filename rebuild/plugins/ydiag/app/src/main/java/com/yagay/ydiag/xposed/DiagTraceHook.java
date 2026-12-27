package com.yagay.ydiag.xposed;
import android.app.Activity;
import android.content.*;
import android.os.Bundle;
import android.util.Log;
import android.webkit.WebView;
import com.yagay.ysuite.pluginsdk.HookPlugin;
import com.yagay.hook.SharedHookDispatch;
import io.github.libxposed.api.XposedInterface;
import java.lang.reflect.Executable;
import java.net.URL;
import java.io.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicLong;
import org.json.JSONObject;
/** Original YDiag runtime observations, adapted to scoped Common handles and redacted fields. */
public final class DiagTraceHook implements HookPlugin {
    @Override public AutoCloseable install(Context c)throws Exception{
        List<SharedHookDispatch.Handle> handles=new ArrayList<>();
        try{
            add(c,handles,Activity.class.getDeclaredMethod("onCreate",Bundle.class),"lifecycle","ACTIVITY_CREATE");
            add(c,handles,Activity.class.getDeclaredMethod("onResume"),"lifecycle","ACTIVITY_RESUME");
            add(c,handles,Activity.class.getDeclaredMethod("onPause"),"lifecycle","ACTIVITY_PAUSE");
            add(c,handles,ContextWrapper.class.getDeclaredMethod("startActivity",Intent.class),"intent","START_ACTIVITY");
            add(c,handles,WebView.class.getDeclaredMethod("loadUrl",String.class),"webview","WEBVIEW_LOAD_URL");
            add(c,handles,URL.class.getDeclaredMethod("openConnection"),"network","URL_OPEN_CONNECTION");
            add(c,handles,FileInputStream.class.getDeclaredConstructor(File.class),"file_io","FILE_READ");
            add(c,handles,FileOutputStream.class.getDeclaredConstructor(File.class),"file_io","FILE_WRITE");
            add(c,handles,FileOutputStream.class.getDeclaredConstructor(File.class,boolean.class),"file_io","FILE_WRITE");
        }catch(Exception|LinkageError e){for(var h:handles)try{h.unhook();}catch(Exception ignored){}throw e;}
        return ()->{for(var h:handles)h.unhook();};
    }
    private void add(Context c,List<SharedHookDispatch.Handle> handles,Executable method,String option,String label){
        AtomicLong count=new AtomicLong(),last=new AtomicLong();
        handles.add(c.hooks().subscribe(method,0,chain->{
            try{
                // Rate limit before decoding preferences; avoid reading user data or raw paths.
                long now=android.os.SystemClock.elapsedRealtime(),prev=last.get();
                if(now-prev>=100&&last.compareAndSet(prev,now)){
                    var config=new JSONObject(c.configuration().getString("app."+c.packageName(),"{}"));
                    if(config.optBoolean(option)||config.optBoolean("method_trace")){
                        String detail="";
                        if("lifecycle".equals(option)&&chain.getThisObject()!=null)detail=chain.getThisObject().getClass().getName();
                        if("intent".equals(option)&&chain.getArg(0) instanceof Intent intent)detail="action="+intent.getAction();
                        if("network".equals(option)&&chain.getThisObject() instanceof URL url)detail="protocol="+url.getProtocol();
                        if("webview".equals(option)&&chain.getArg(0) instanceof String raw)detail="scheme="+android.net.Uri.parse(raw).getScheme();
                        Log.i("YDiag.Hook","package="+c.packageName()+" "+label+" "+detail);
                    }
                    if(config.optBoolean("hook_health")){
                        long n=count.incrementAndGet();if(n==1||n%100==0)Log.i("YDiag.Hook","HOOK_HIT package="+c.packageName()+" id="+label+" count="+n);
                    }
                }
            }catch(Exception|LinkageError ignored){}
            return chain.proceed();
        },()->c.reporter().accept("Diagnostic hook isolated: "+label,null)));
    }
}
