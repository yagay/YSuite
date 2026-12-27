package com.yagay.YNFC.xposed;

import android.os.SystemClock;
import com.yagay.hook.SharedHookDispatch;
import com.yagay.ysuite.pluginsdk.*;
import org.json.JSONObject;
import java.lang.reflect.Method;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;

/** Read-only adaptation of NfcInjectionModule controller lifecycle hooks.
 * Invalidate proof before disable/initialization. Do not transmit commands,
 * invoke service lifecycle methods or assume a void return is physical RF proof. */
final class ControllerLifecycle implements AutoCloseable {
    private final HookPlugin.Context context;
    private final HookEvents events;
    private final String runtime=UUID.randomUUID().toString().replace("-","");
    private final List<SharedHookDispatch.Handle> handles=new ArrayList<>();
    private final AtomicBoolean closed=new AtomicBoolean();
    private long epoch=1,sequence,initializingEpoch;
    private int nesting;
    private boolean invalid=true,readyObserved;
    ControllerLifecycle(HookPlugin.Context c){context=c;events=new HookEvents(c,"ynfc");}
    synchronized long epoch(){return epoch;}
    synchronized void signal(String generation,String code,long evidenceEpoch){
        if(closed.get()||!generation.matches("[0-9a-f]{32}"))return;
        if(!OwnNciLifecyclePolicy.fresh(evidenceEpoch,epoch))return;
        try{events.send(NfcHookUtils.currentContext(),"hook_status",new JSONObject().put("generation",generation).put("code",code)
            .put("runtime",runtime).put("epoch",epoch).put("sequence",++sequence).toString());}catch(Exception ignored){}
        context.reporter().accept(code,null);
    }
    private String generation(){
        try{return new JSONObject(context.configuration().getString("app."+context.packageName(),"{}")).optString("generation");}catch(Exception e){return "";}
    }
    private synchronized void enter(boolean initialization){
        if(closed.get())return;
        if(initialization){
            if(nesting++>0)return;
            // An initialize edge without a preceding disable still invalidates prior proof.
            epoch++;initializingEpoch=epoch;invalid=true;readyObserved=false;
            signal(generation(),"CONTROLLER_INITIALIZING",epoch);
        }else{
            epoch++;invalid=true;readyObserved=false;
            signal(generation(),"CONTROLLER_INVALIDATED",epoch);
        }
    }
    private synchronized void leave(boolean success){
        if(closed.get()||nesting<=0)return;
        if(--nesting>0)return;
        if(initializingEpoch!=epoch){invalid=true;readyObserved=false;return;}
        if(success){invalid=false;readyObserved=true;signal(generation(),"CONTROLLER_READY_AWAITING_RF",epoch);}
        else{invalid=true;readyObserved=false;signal(generation(),"CONTROLLER_INIT_UNCONFIRMED",epoch);}
    }
    int install(){
        Set<Method> seen=new HashSet<>();
        for(String name:List.of("com.android.nfc.dhimpl.NativeNfcManager","com.android.nfc.dhimpl.NxpNativeNfcManager","com.android.nfc.NfcService")){
            try{
                Class<?> cl=Class.forName(name,false,context.targetLoader());
                for(Method m:cl.getDeclaredMethods()){
                    boolean init=m.getName().equals("initialize")||m.getName().equals("enableInternal");
                    boolean down=m.getName().equals("deinitialize")||m.getName().equals("disableInternal");
                    if((!init&&!down)||m.getParameterCount()!=0||!Set.of(boolean.class,void.class,int.class).contains(m.getReturnType())||!seen.add(m))continue;
                    handles.add(context.hooks().subscribe(m,0,chain->{
                        enter(init);boolean success=false;
                        try{Object value=chain.proceed();success=Boolean.TRUE.equals(value)||m.getReturnType()==int.class&&value instanceof Integer n&&n==0;return value;}
                        finally{if(init)leave(success);}
                    },()->context.reporter().accept("NFC lifecycle observer isolated",null)));
                }
            }catch(Exception|LinkageError ignored){}
        }
        context.reporter().accept("NFC lifecycle observers installed="+handles.size(),null);
        return handles.size();
    }
    @Override public void close()throws Exception{
        closed.set(true);events.close();Exception first=null;
        for(var h:handles)try{h.unhook();}catch(Exception e){if(first==null)first=e;else first.addSuppressed(e);}if(first!=null)throw first;
    }
}
