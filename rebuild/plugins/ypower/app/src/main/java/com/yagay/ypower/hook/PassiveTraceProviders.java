package com.yagay.ypower.hook;

import android.util.Log;
import com.yagay.ysuite.pluginsdk.HookPlugin;
import com.yagay.hook.SharedHookDispatch;
import io.github.libxposed.api.XposedInterface;
import java.io.File;
import java.lang.reflect.*;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import org.json.JSONObject;

/** Original trace families and rule catalog adapted to Common logical hooks.
 * Observation only: no return-value spoofing, no raw command/path/secret or key material. */
final class PassiveTraceProviders {
    private record Observation(String flag,String type,String rule,String api){}
    private interface Classify {Observation get(XposedInterface.Chain c)throws Exception;}
    private final HookPlugin.Context scope;
    private final Map<String,Long> last=new ConcurrentHashMap<>();
    private final ThreadLocal<Boolean> reentry=new ThreadLocal<>();
    PassiveTraceProviders(HookPlugin.Context c){scope=c;}
    void install(List<SharedHookDispatch.Handle> handles){
        add(handles,File.class,Set.of("exists","canRead","canExecute","list","listFiles"),m->m.getParameterCount()==0,chain->{
            if(!(chain.getThisObject() instanceof File f))return null;
            String rule=DetectionRuleIds.forPath(f.getPath());return DetectionRuleIds.UNKNOWN.equals(rule)?null:new Observation("traceFiles","file",rule,"File."+chain.getExecutable().getName());
        });
        add(handles,System.class,Set.of("getProperty"),m->m.getParameterCount()>0&&m.getParameterTypes()[0]==String.class,this::property);
        optional(handles,"android.os.SystemProperties",Set.of("get","getBoolean","getInt","getLong"),m->m.getParameterCount()>0&&m.getParameterTypes()[0]==String.class,this::property);
        optional(handles,"android.app.ApplicationPackageManager",Set.of("getPackageInfo","getApplicationInfo","getInstalledApplications","getInstalledPackages"),m->m.getParameterCount()>0,chain->{
            String method=chain.getExecutable().getName();boolean enumeration=method.startsWith("getInstalled");
            String rule=enumeration?DetectionRuleIds.PACKAGE_ENUMERATION:chain.getArg(0) instanceof String p?DetectionRuleIds.forPackage(p):DetectionRuleIds.UNKNOWN;
            return DetectionRuleIds.UNKNOWN.equals(rule)?null:new Observation("tracePackages","package",rule,"ApplicationPackageManager."+method);
        });
        add(handles,ProcessBuilder.class,Set.of("start"),m->m.getParameterCount()==0,chain->{
            if(!(chain.getThisObject() instanceof ProcessBuilder p))return null;
            String joined=String.join(" ",p.command());String rule=DetectionRuleIds.forCommand(joined);
            return DetectionRuleIds.UNKNOWN.equals(rule)?null:new Observation("traceCommands","command",rule,"ProcessBuilder.start");
        });
        optional(handles,"android.app.ContextImpl",Set.of("checkPermission","checkSelfPermission"),m->m.getParameterCount()>0&&m.getParameterTypes()[0]==String.class,
            chain->new Observation("tracePermissions","permission",DetectionRuleIds.PERMISSION_QUERY,"ContextImpl."+chain.getExecutable().getName()));
        add(handles,java.security.KeyStore.class,Set.of("getInstance","getCertificateChain"),m->m.getParameterCount()>0,chain->{
            String method=chain.getExecutable().getName();
            return new Observation("traceSecurity","security","getInstance".equals(method)?DetectionRuleIds.KEYSTORE_INSTANCE_QUERY:DetectionRuleIds.KEY_CERT_CHAIN_QUERY,"KeyStore."+method);
        });
        add(handles,Thread.class,Set.of("dispatchUncaughtException"),m->Arrays.equals(m.getParameterTypes(),new Class<?>[]{Throwable.class}),
            chain->new Observation("traceExceptions","exception",DetectionRuleIds.JAVA_UNCAUGHT_EXCEPTION,"Thread.dispatchUncaughtException"));
    }
    private Observation property(XposedInterface.Chain chain){
        if(!(chain.getArg(0) instanceof String key))return null;
        String rule=DetectionRuleIds.forProperty(key);
        return DetectionRuleIds.PROP_GENERIC.equals(rule)?null:new Observation("traceProperties","property",rule,chain.getExecutable().getDeclaringClass().getSimpleName()+"."+chain.getExecutable().getName());
    }
    private void optional(List<SharedHookDispatch.Handle> handles,String name,Set<String> names,java.util.function.Predicate<Method> signature,Classify classify){
        try{add(handles,Class.forName(name,false,scope.targetLoader()),names,signature,classify);}catch(Exception|LinkageError ignored){}
    }
    private void add(List<SharedHookDispatch.Handle> handles,Class<?> type,Set<String> names,java.util.function.Predicate<Method> signature,Classify classify){
        for(Method m:type.getDeclaredMethods())if(names.contains(m.getName())&&signature.test(m)&&!Modifier.isAbstract(m.getModifiers()))try{
            handles.add(scope.hooks().subscribe(m,0,chain->{
                if(Boolean.TRUE.equals(reentry.get()))return chain.proceed();
                Observation observation=null;
                reentry.set(true);
                try{
                    Observation candidate=classify.get(chain);
                    if(candidate!=null&&new JSONObject(scope.configuration().getString("app."+scope.packageName(),"{}")).optBoolean(candidate.flag,false))observation=candidate;
                }catch(Exception|LinkageError ignored){}finally{reentry.remove();}
                if(observation==null)return chain.proceed();
                long start=System.nanoTime();
                Object result;
                try{result=chain.proceed();}catch(Throwable error){record(observation,null,error,start);throw error;}
                record(observation,result,null,start);return result;
            },()->scope.reporter().accept("Optional trace isolated",null)));
        }catch(Exception|LinkageError ignored){}
    }
    private void record(Observation o,Object value,Throwable failure,long start){
        if(Boolean.TRUE.equals(reentry.get()))return;reentry.set(true);
        try{
            long now=android.os.SystemClock.elapsedRealtime();String key=o.rule+":"+o.api;
            Long old=last.putIfAbsent(key,now);if(old!=null&&(now-old<200||!last.replace(key,old,now)))return;
            if(last.size()>256)last.clear();
            boolean matched=false;String result="observed";
            if(failure!=null)result="exception";
            else if("property".equals(o.type)){
                // Only classification and matching outcome, not raw property contents.
                matched=DetectionRuleIds.propertyValueLooksMatched(o.rule,String.valueOf(value));result=matched?"matched":"not matched";
            }else if(value instanceof Boolean b){matched=b;result=String.valueOf(b);}
            else if(value instanceof Integer n&&"permission".equals(o.type)){matched=n==0;result=matched?"granted":"denied";}
            else if(value instanceof Collection<?> rows)result="count="+rows.size();
            else if(value!=null&&value.getClass().isArray())result="count="+Array.getLength(value);
            else if("package".equals(o.type)){matched=value!=null;result=matched?"present":"absent";}
            Log.i("YPowerTrace",new JSONObject().put("ts",System.currentTimeMillis()).put("package",scope.packageName()).put("type",o.type).put("ruleId",o.rule)
                .put("input",o.api).put("result",result).put("matched",matched).put("source",o.api)
                .put("exception",failure==null?"":failure.getClass().getSimpleName()).put("pid",android.os.Process.myPid()).put("tid",android.os.Process.myTid())
                .put("durationNs",Math.max(0,System.nanoTime()-start)).toString());
        }catch(Exception|LinkageError ignored){}finally{reentry.remove();}
    }
}
