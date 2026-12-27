package com.yagay.ysuite.pluginsdk;

import android.content.Context;
import android.net.Uri;
import android.os.Bundle;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;

/** Bounded asynchronous hook-to-host event channel. No payload is written to logs. */
public final class HookEvents implements AutoCloseable {
    private final HookPlugin.Context scope;
    private final String id;
    private final AtomicBoolean closed=new AtomicBoolean();
    private final ThreadPoolExecutor worker=new ThreadPoolExecutor(1,1,10,TimeUnit.SECONDS,new ArrayBlockingQueue<>(32));
    public HookEvents(HookPlugin.Context scope,String id){
        if(!PluginProtocol.validId(id))throw new IllegalArgumentException("plugin ID");
        this.scope=scope;this.id=id;worker.allowCoreThreadTimeOut(true);
    }
    public void send(Context context,String type,String json){
        if(context==null||closed.get()||json.length()>4096)return;
        Context candidate=context.getApplicationContext();final Context app=candidate==null?context:candidate;
        try{worker.execute(()->{
            if(closed.get())return;
            try{
                String token=scope.configuration().getString("event.token."+scope.packageName(),"");
                if(token.length()!=64)return;
                Bundle b=new Bundle();b.putString("plugin",id);b.putString("target",scope.packageName());b.putString("token",token);
                b.putString("type",type);b.putString("payload",json);
                app.getContentResolver().call(Uri.parse("content://"+PluginProtocol.HOST_PACKAGE+".hook.events"),"event",null,b);
            }catch(RuntimeException|LinkageError ignored){}
        });}catch(RejectedExecutionException ignored){}
    }
    @Override public void close(){closed.set(true);worker.shutdownNow();}
}
