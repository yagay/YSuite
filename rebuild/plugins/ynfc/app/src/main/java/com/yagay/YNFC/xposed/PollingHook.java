package com.yagay.YNFC.xposed;

import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import com.yagay.ysuite.pluginsdk.HookPlugin;
import com.yagay.hook.SharedHookDispatch;
import java.lang.reflect.Method;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import org.json.JSONObject;

/** Original NFC discovery policy and structurally verified driver registry via Common modern hooks.
 * No UID simulation, no native payload write, no NFC process restart. */
public final class PollingHook implements HookPlugin {
    @Override public AutoCloseable install(Context context)throws Exception{
        if(!"com.android.nfc".equals(context.packageName()))throw new IllegalArgumentException("NFC target");
        ClassLoader loader=context.targetLoader();
        Class<?> service=Class.forName("com.android.nfc.NfcService",false,loader);
        Class<?> parameters=Class.forName("com.android.nfc.NfcDiscoveryParameters",false,loader);
        Method compute=NfcDiscoveryCapabilityRegistry.findCompute(service,parameters);
        var candidates=NfcDiscoveryCapabilityRegistry.findDrivers(loader,List.of(
            "com.android.nfc.dhimpl.NativeNfcManager","com.android.nfc.dhimpl.NxpNativeNfcManager",
            "com.android.nfc.dhimpl.StNativeNfcManager","com.android.nfc.dhimpl.TmsNativeNfcManager",
            "com.android.nfc.dhimpl.BrcmNativeNfcManager"),parameters);
        if(compute==null&&candidates.isEmpty())throw new UnsupportedOperationException("NFC discovery signature");
        AtomicBoolean blocked=new AtomicBoolean(read(context));
        AtomicBoolean everBlocked=new AtomicBoolean(blocked.get());
        List<SharedHookDispatch.Handle> handles=new ArrayList<>();
        Handler main=new Handler(Looper.getMainLooper());
        AtomicBoolean closed=new AtomicBoolean();
        Runnable refresh=()->{
            if(closed.get())return;
            requestRouting(service,context);
        };
        SharedPreferences.OnSharedPreferenceChangeListener listener=(p,key)->{
            if(!("app."+context.packageName()).equals(key)||closed.get())return;
            boolean next=read(context);if(next)everBlocked.set(true);if(blocked.getAndSet(next)!=next){main.removeCallbacks(refresh);main.post(refresh);}
        };
        try{
            if(compute!=null){
                compute.setAccessible(true);
                handles.add(context.hooks().subscribe(compute,0,chain->{
                    Object original=chain.proceed();
                    if(!blocked.get()||original==null)return original;
                    return NfcPollingGuard.withoutPolling(original);
                },()->context.reporter().accept("NFC compute hook isolated",null)));
            }
            for(var candidate:candidates){
                handles.add(context.hooks().subscribe(candidate.method,0,chain->{
                    if(!blocked.get()||chain.getArg(0)==null)return chain.proceed();
                    Object original=chain.getArg(0),updated=NfcPollingGuard.withoutPolling(original);
                    if(updated==original)return chain.proceed();
                    Object[] args=chain.getArgs().toArray();args[0]=updated;return chain.proceed(args);
                },()->context.reporter().accept("NFC driver hook isolated",null)));
            }
            context.configuration().registerOnSharedPreferenceChangeListener(listener);
            // Initial routing refresh is intentionally not forced. The next system discovery transition applies the policy.
            context.reporter().accept("NFC Java discovery hooks installed; physical controller verification required",null);
        }catch(Exception|LinkageError error){
            for(var handle:handles)try{handle.unhook();}catch(Exception ignored){}
            throw error;
        }
        return ()->{
            closed.set(true);main.removeCallbacks(refresh);context.configuration().unregisterOnSharedPreferenceChangeListener(listener);
            blocked.set(false);boolean restore=everBlocked.get();Exception failure=null;
            for(var handle:handles)try{handle.unhook();}catch(Exception e){failure=e;}
            if(restore)main.post(()->requestRouting(service,context));
            if(failure!=null)throw failure;
        };
    }
    private static boolean read(Context context){
        try{return new JSONObject(context.configuration().getString("app."+context.packageName(),"{}")).optBoolean("polling_disabled",false);}
        catch(Exception e){return false;}
    }
    private static void requestRouting(Class<?> service,Context context){
        try{
            var adapter=NfcDiscoveryCapabilityRegistry.resolveRouting(service);
            if(!adapter.available()){context.reporter().accept("NFC live refresh unavailable; next normal routing transition required",null);return;}
            Object instance=adapter.getInstance.invoke(null);
            if(instance!=null&&Boolean.TRUE.equals(adapter.isEnabled.invoke(instance)))adapter.applyRouting.invoke(instance,true);
        }catch(Exception|LinkageError e){context.reporter().accept("NFC live refresh unconfirmed",e);}
    }
}
