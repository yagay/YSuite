package com.yagay.YNFC.xposed;

import com.yagay.ysuite.pluginsdk.*;
import com.yagay.YNFC.xposed.discovery.*;
import com.yagay.YNFC.xposed.payload.*;
import java.lang.reflect.Method;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import org.json.JSONObject;

/** Strict original RF payload replacement on an OEM-initiated write only.
 * No direct controller command, raw HAL injection, or automatic NFC restart.
 * Return status is NOT proof of a physically transmitted UID. */
final class RfUidHook implements HookPlugin {
    private record Config(boolean enabled,String uid,String generation){}
    private final ControllerLifecycle lifecycle;
    RfUidHook(ControllerLifecycle lifecycle){this.lifecycle=lifecycle;}
    static Config read(Context c){
        try{
            JSONObject j=new JSONObject(c.configuration().getString("app."+c.packageName(),"{}"));
            String generation=j.optString("generation"),uid=j.optString("uid");
            if(!generation.matches("[0-9a-f]{32}")||!uid.matches("(?i)([0-9a-f]{8}|[0-9a-f]{14}|[0-9a-f]{20})"))return new Config(false,"",generation);
            return new Config(j.optBoolean("uid_enabled",false),uid,generation);
        }catch(Exception e){return new Config(false,"","");}
    }
    @Override public AutoCloseable install(Context c)throws Exception{
        if(!"com.android.nfc".equals(c.packageName()))throw new IllegalArgumentException("NFC target");
        var discovery=new HookDiscoveryEngine();
        // Keep the exact main-branch known writer; broad ranked candidates are diagnostic only.
        HookTarget target=null;
        for(var candidate:discovery.discoverKnownRfCandidates(c.targetLoader())){
            if(candidate.className.startsWith("com.android.nfc.dhimpl.")&&"changeRfParamsByConfig".equals(candidate.methodName)){
                if(target!=null)throw new UnsupportedOperationException("Ambiguous RF writer");
                target=candidate;
            }
        }
        if(target==null){lifecycle.signal(read(c).generation,"RF_WRITER_UNAVAILABLE",lifecycle.epoch());throw new UnsupportedOperationException("Exact RF writer unavailable");}
        Method method=target.resolve(c.targetLoader());
        RfPayloadEngine engine=new RfPayloadEngine();
        Set<String> failed=Collections.synchronizedSet(new HashSet<>());
        Set<String> reported=Collections.synchronizedSet(new HashSet<>());
        AtomicBoolean closed=new AtomicBoolean();
        var handle=c.hooks().subscribe(method,0,chain->{
            if(closed.get())return chain.proceed();
            Object[] args=chain.getArgs().toArray();
            int index=NfcHookUtils.findSingleByteArrayArg(args);
            if(index<0||!(args[index] instanceof byte[] original)||original.length>131072||engine.inspectScore(original)<=0)return chain.proceed();
            Config cfg=read(c);long epoch=lifecycle.epoch();String attempt=cfg.generation+":"+epoch;
            if(!cfg.enabled){
                Object originalResult=chain.proceed();
                emitOnce(reported,cfg,epoch,"RF_ORIGINAL_CALL_RETURNED");
                return originalResult;
            }
            if(failed.contains(attempt))return chain.proceed();
            RewriteResult rewritten=engine.replaceExisting(original,NfcHookUtils.hexToBytes(cfg.uid));
            if(!rewritten.changed){emitOnce(reported,cfg,epoch,"RF_WAITING_STRICT_PAYLOAD");return chain.proceed();}
            // Re-read live desired revision immediately before dispatch; never replay a stale config.
            if(closed.get()||!cfg.equals(read(c))||!OwnNciLifecyclePolicy.fresh(epoch,lifecycle.epoch()))return chain.proceed();
            Object[] updated=args.clone();updated[index]=rewritten.data;
            Object result;
            try{result=chain.proceed(updated);}catch(Throwable failure){rememberFailed(failed,attempt);emitOnce(reported,cfg,epoch,"RF_CALL_FAILED");throw failure;}
            NativeOutcome outcome=NfcHookUtils.interpretNativeResult(method,result);
            if(!outcome.accepted){rememberFailed(failed,attempt);emitOnce(reported,cfg,epoch,"RF_CALL_REJECTED");}
            else emitOnce(reported,cfg,epoch,method.getReturnType()==void.class?"RF_CALL_RETURNED":"RF_NATIVE_ACCEPTED");
            return result;
        },()->c.reporter().accept("NFC RF callback isolated; physical state unconfirmed",null));
        c.reporter().accept("Strict NFC RF hook installed; waits for a natural controller configuration",null);
        return ()->{closed.set(true);handle.unhook();c.reporter().accept("RF hook detached; physical stock UID requires controller reconfiguration and external verification",null);};
    }
    private static void rememberFailed(Set<String> failed,String generation){synchronized(failed){if(failed.size()>128)failed.clear();failed.add(generation);}}
    private void emitOnce(Set<String> seen,Config cfg,long epoch,String code){
        if(!cfg.generation.matches("[0-9a-f]{32}"))return;
        synchronized(seen){if(seen.size()>256)seen.clear();if(!seen.add(cfg.generation+":"+epoch+":"+code))return;}
        lifecycle.signal(cfg.generation,code,epoch);
    }
}
