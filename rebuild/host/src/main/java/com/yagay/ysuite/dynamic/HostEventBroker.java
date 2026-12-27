package com.yagay.ysuite.dynamic;

import android.content.*;
import android.os.*;
import com.yagay.common.sdk.YCommonAndroid;
import java.util.*;
import java.util.concurrent.*;
import static com.yagay.ysuite.pluginsdk.PluginProtocol.*;

/** Bounded, opt-in event delivery across process boundaries. Encrypted bounded journal survives host process death; acknowledgement deletes the record. */
final class HostEventBroker {
    private static final Handler MAIN=new Handler(Looper.getMainLooper());
    private static final ThreadPoolExecutor SCAN=new ThreadPoolExecutor(1,1,0,TimeUnit.MILLISECONDS,new ArrayBlockingQueue<>(64));
    private static final Map<String,Integer> FAILURES=new HashMap<>();
    private static final Map<String,Delivery> ACTIVE=new HashMap<>();
    private static final Map<String,ArrayDeque<Event>> PENDING=new HashMap<>();
    private record Event(String id,String type,String payload){}
    private static final Set<String> KNOWN=new HashSet<>();
    static void recover(Context context,Runnable complete){
        Context app=context.getApplicationContext();
        try{SCAN.execute(()->{
            try{
                var catalog=new PluginCatalog(app);Map<String,PluginCatalog.Entry> installed=new HashMap<>();
                for(var entry:catalog.scan())if(catalog.eventEnabled(entry))installed.put(entry.pkg(),entry);
                for(var item:HostEventJournal.read(app)){
                    var e=installed.get(item.pkg());
                    if(e==null||!item.matches(e)||!e.events().contains(item.type())){HostEventJournal.remove(app,item.id());continue;}
                    MAIN.post(()->enqueue(app,e,new Event(item.id(),item.type(),item.payload())));
                }
            }catch(Exception e){log("Encrypted event recovery failed");}
            finally{if(complete!=null)MAIN.post(complete);}
        });}catch(RejectedExecutionException e){if(complete!=null)MAIN.post(complete);}
    }
    static void revoke(Context context,PluginCatalog.Entry entry){
        Context app=context.getApplicationContext();
        MAIN.post(()->{
            var queued=PENDING.remove(entry.pkg());if(queued!=null)for(Event e:queued)KNOWN.remove(e.id());
            Delivery d=ACTIVE.get(entry.pkg());if(d!=null)d.finish("REVOKED");
        });
        try{SCAN.execute(()->{try{HostEventJournal.purge(app,entry);}catch(Exception e){log("Encrypted event purge failed");}});}
        catch(RejectedExecutionException e){log("Event purge deferred; authorization will be checked on recovery");}
    }
    static void publish(Context context,String type,String payload){
        Context app=context.getApplicationContext();
        if(payload.length()>16000)return;
        try{SCAN.execute(()->{
            var catalog=new PluginCatalog(app);
            for(var entry:catalog.scan())if(entry.events().contains(type)&&catalog.eventEnabled(entry)){
                try{
                    var item=HostEventJournal.append(app,entry,type,payload);
                    MAIN.post(()->enqueue(app,entry,new Event(item.id(),item.type(),item.payload())));
                }catch(Exception e){log("Encrypted event journal unavailable or full: "+entry.id());}
            }
        });}catch(RejectedExecutionException e){log("Background event queue full");}
    }
    static boolean publishTo(Context context,PluginCatalog.Entry entry,String type,String payload){
        Context app=context.getApplicationContext();
        if(payload.length()>16000)return false;
        try{SCAN.execute(()->{
            try{
                var catalog=new PluginCatalog(app);var fresh=catalog.find(entry.pkg());
                if(fresh==null||!fresh.equals(entry)||!catalog.eventEnabled(fresh)||!fresh.events().contains(type))return;
                var item=HostEventJournal.append(app,entry,type,payload);
                MAIN.post(()->enqueue(app,entry,new Event(item.id(),item.type(),item.payload())));
            }catch(Exception e){log("Hook event journal unavailable or full: "+entry.id());}
        });return true;}catch(RejectedExecutionException e){return false;}
    }
    private static void enqueue(Context context,PluginCatalog.Entry entry,Event event){
        if(!KNOWN.add(event.id()))return;
        var q=PENDING.computeIfAbsent(entry.pkg(),p->new ArrayDeque<>());
        if(q.size()>=64){KNOWN.remove(event.id());log("Background event delivery deferred: "+entry.id());return;}
        q.addLast(event);next(context,entry);
    }
    private static void next(Context context,PluginCatalog.Entry entry){
        String pkg=entry.pkg();
        if(ACTIVE.containsKey(pkg))return;
        var q=PENDING.get(pkg);if(q==null||q.isEmpty()){PENDING.remove(pkg);return;}
        // Re-check authorization immediately before bind, including disable/update.
        try{
            PluginCatalog catalog=new PluginCatalog(context);
            var fresh=catalog.find(pkg);
            if(fresh==null||!fresh.equals(entry)||!catalog.eventEnabled(fresh)){revoke(context,entry);return;}
        }catch(RuntimeException e){for(Event pending:q)KNOWN.remove(pending.id());PENDING.remove(pkg);return;}
        Event event=q.removeFirst();Delivery d=new Delivery(context,entry,event);ACTIVE.put(pkg,d);d.start();
    }
    private static final class Delivery implements ServiceConnection {
        final Context context;final PluginCatalog.Entry entry;final Event event;
        final String token=UUID.randomUUID().toString().replace("-","");
        boolean bound,done;
        final Runnable timeout=()->finish("TIMEOUT");
        final Messenger callback;
        Delivery(Context c,PluginCatalog.Entry e,Event v){context=c;entry=e;event=v;callback=new Messenger(new Handler(Looper.getMainLooper(),m->{
            if(m.what==EVENT_RESULT&&m.sendingUid==entry.uid()&&token.equals(m.getData().getString(SESSION)))finish(m.getData().getString(STATUS,"FAILED"));
            return true;
        }));}
        void start(){
            MAIN.postDelayed(timeout,10000);
            try{bound=context.bindService(new Intent(EVENT_ACTION).setComponent(entry.service()),this,Context.BIND_AUTO_CREATE);
                if(!bound)finish("BIND_FAILED");}catch(RuntimeException e){finish("BIND_FAILED");}
        }
        public void onServiceConnected(ComponentName name,IBinder service){
            if(done||!name.equals(entry.service()))return;
            try{
                var catalog=new PluginCatalog(context);var fresh=catalog.find(entry.pkg());
                if(fresh==null||!fresh.equals(entry)||!catalog.eventEnabled(fresh)){finish("REVOKED");return;}
                Bundle b=new Bundle();b.putString(SESSION,token);b.putString(OPERATION,event.type());b.putString(PAYLOAD,event.payload());
                Message m=Message.obtain(null,SYSTEM_EVENT);m.setData(b);m.replyTo=callback;new Messenger(service).send(m);
            }catch(RemoteException|RuntimeException e){finish("SEND_FAILED");}
        }
        public void onServiceDisconnected(ComponentName n){finish("DISCONNECTED");}
        public void onNullBinding(ComponentName n){finish("NULL_BINDING");}
        public void onBindingDied(ComponentName n){finish("BINDING_DIED");}
        void finish(String result){
            if(done)return;done=true;MAIN.removeCallbacks(timeout);
            if(bound)try{context.unbindService(this);}catch(IllegalArgumentException ignored){}
            ACTIVE.remove(entry.pkg());
            if("COMPLETED".equals(result)){
                // Retain the in-memory ID until the encrypted record is removed.
                try{HostEventJournal.remove(context,event.id());}
                catch(Exception e){log("Event acknowledgement journal removal failed");}
                KNOWN.remove(event.id());FAILURES.remove(entry.pkg());
                MAIN.post(()->next(context,entry));return;
            }
            KNOWN.remove(event.id());
            var queued=PENDING.remove(entry.pkg());if(queued!=null)for(Event pending:queued)KNOWN.remove(pending.id());
            if("REVOKED".equals(result))return;
            log("Background delivery incomplete; journal retained: "+entry.id());
            if(FAILURES.merge(entry.pkg(),1,Integer::sum)>=3){
                new PluginCatalog(context).setEventEnabled(entry,false);FAILURES.remove(entry.pkg());
                log("Background delivery disabled after repeated failure: "+entry.id());
            }
        }
    }
    private static void log(String message){YCommonAndroid.get().log(5,message,null);}
}
