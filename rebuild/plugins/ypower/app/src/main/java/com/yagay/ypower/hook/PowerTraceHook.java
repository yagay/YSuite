package com.yagay.ypower.hook;
import android.os.Debug;
import android.util.Log;
import com.yagay.ysuite.pluginsdk.HookPlugin;
import com.yagay.hook.SharedHookDispatch;
import org.json.JSONObject;
import java.util.*;
import java.util.concurrent.atomic.AtomicLong;
/** Port of original debugger trace provider. Passive observation; never changes API results. */
public final class PowerTraceHook implements HookPlugin {
    @Override public AutoCloseable install(Context context)throws Exception{
        List<SharedHookDispatch.Handle> handles=new ArrayList<>();
        try{
            add(context,handles,"isDebuggerConnected",DetectionRuleIds.DEBUG_IS_CONNECTED);
            add(context,handles,"waitingForDebugger",DetectionRuleIds.DEBUG_WAITING);
            new PassiveTraceProviders(context).install(handles);
        }catch(Exception|LinkageError e){for(var handle:handles)try{handle.unhook();}catch(Exception ignored){}throw e;}
        return ()->{Exception failure=null;for(var handle:handles)try{handle.unhook();}catch(Exception e){if(failure==null)failure=e;else failure.addSuppressed(e);}if(failure!=null)throw failure;};
    }
    private void add(Context context,List<SharedHookDispatch.Handle> handles,String method,String rule)throws Exception{
        AtomicLong last=new AtomicLong();
        handles.add(context.hooks().subscribe(Debug.class.getDeclaredMethod(method),0,chain->{
            long start=System.nanoTime();Object value=chain.proceed();
            try{
                var cfg=new JSONObject(context.configuration().getString("app."+context.packageName(),"{}"));
                long now=android.os.SystemClock.elapsedRealtime();long previous=last.get();
                if(cfg.optBoolean("traceDebugger")&&now-previous>=100&&last.compareAndSet(previous,now)){
                    JSONObject record=new JSONObject().put("ts",System.currentTimeMillis()).put("package",context.packageName()).put("type","debugger")
                        .put("ruleId",rule).put("input","Debug."+method).put("result",String.valueOf(value)).put("matched",Boolean.TRUE.equals(value))
                        .put("source","android.os.Debug."+method).put("pid",android.os.Process.myPid()).put("tid",android.os.Process.myTid())
                        .put("durationNs",Math.max(0,System.nanoTime()-start));
                    Log.i("YPowerTrace",record.toString());
                }
            }catch(Exception|LinkageError ignored){}
            return value;
        },()->context.reporter().accept("Debugger trace isolated",null)));
    }
}
