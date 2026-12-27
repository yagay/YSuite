package com.yagay.ysuite.dynamic;

import android.content.*;
import android.net.Uri;
import android.os.*;
import com.yagay.common.sdk.YCommonAndroid;
import com.yagay.common.sdk.diagnostic.YDiagnosticSnapshot;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;
import java.util.zip.*;
import static com.yagay.ysuite.pluginsdk.PluginProtocol.*;

/** User-triggered redacted Common diagnostics, including plugin-process reports or explicit failure. */
final class HostDiagnostics {
    private static final Handler MAIN=new Handler(Looper.getMainLooper());
    static void export(Context context,Uri destination)throws Exception{
        var runtime=YCommonAndroid.get();
        boolean flushed=runtime.flushLogs(3000);
        OutputStream raw=context.getContentResolver().openOutputStream(destination,"wt");
        if(raw==null)throw new IOException("destination unavailable");
        try(ZipOutputStream zip=new ZipOutputStream(raw)){
            StringBuilder status=new StringBuilder("host.localFlushConfirmed="+flushed+"\nLSPosed.connected="+HookBroker.connected()+"\n");
            YDiagnosticSnapshot.collect(runtime,null).forEach((k,v)->status.append(k).append('=').append(v).append('\n'));
            PluginCatalog catalog=new PluginCatalog(context);int count=0;
            for(var entry:catalog.scan()){
                if(count++>=64){status.append("plugins.truncated=true\n");break;}
                status.append(entry.id()).append(".enabled=").append(catalog.enabled(entry)).append('\n');
                status.append(entry.id()).append(".backgroundEvents=").append(catalog.eventEnabled(entry)).append('\n');
                if(!catalog.enabled(entry))continue;
                write(zip,"plugins/"+entry.id()+".txt",collect(context,entry));
            }
            StringBuilder discovery=new StringBuilder();
            catalog.scanReport().forEach((pkg,reason)->discovery.append(pkg).append('=').append(reason).append('\n'));
            write(zip,"plugin-discovery.txt",discovery.length()==0?"NO_PLUGIN_SERVICES_FOUND":discovery.toString());
            write(zip,"status.txt",status.toString());int i=0;
            for(String tail:runtime.collectLogTails().values())write(zip,"host/process-"+(++i)+".txt",tail);
        }
    }
    private static String collect(Context context,PluginCatalog.Entry entry){
        CompletableFuture<String> result=new CompletableFuture<>();String token=UUID.randomUUID().toString().replace("-","");
        ServiceConnection connection=new ServiceConnection(){
            final Messenger reply=new Messenger(new Handler(Looper.getMainLooper(),m->{
                if(m.what==DIAGNOSTIC_RESULT&&m.sendingUid==entry.uid()&&token.equals(m.getData().getString(SESSION))){
                    String report=m.getData().getString(PAYLOAD,"");
                    result.complete("COMPLETED".equals(m.getData().getString(STATUS))&&report.length()<=64000?report:"UNAVAILABLE");
                }return true;
            }));
            public void onServiceConnected(ComponentName name,IBinder binder){
                if(result.isDone()||!entry.service().equals(name))return;
                try{
                    Bundle b=new Bundle();b.putString(SESSION,token);Message m=Message.obtain(null,DIAGNOSTIC_REQUEST);
                    m.setData(b);m.replyTo=reply;new Messenger(binder).send(m);
                }catch(RemoteException e){result.complete("DISCONNECTED");}
            }
            public void onServiceDisconnected(ComponentName name){result.complete("DISCONNECTED");}
            public void onBindingDied(ComponentName name){result.complete("BINDING_DIED");}
            public void onNullBinding(ComponentName name){result.complete("NULL_BINDING");}
        };
        boolean bound=false;
        try{
            bound=context.bindService(new Intent(EVENT_ACTION).setComponent(entry.service()),connection,Context.BIND_AUTO_CREATE);
            if(!bound)return "BIND_FAILED";
            return result.get(4,TimeUnit.SECONDS);
        }catch(InterruptedException e){Thread.currentThread().interrupt();return "INTERRUPTED";}
        catch(Exception e){return "UNAVAILABLE_OR_TIMEOUT";}
        finally{result.complete("CLOSED");if(bound)try{context.unbindService(connection);}catch(IllegalArgumentException ignored){}}
    }
    private static void write(ZipOutputStream zip,String name,String value)throws IOException{
        zip.putNextEntry(new ZipEntry(name));zip.write(value.getBytes(StandardCharsets.UTF_8));zip.closeEntry();
    }
}
