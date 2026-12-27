package com.yagay.YMiniGuard;
import android.os.SystemClock;
import com.yagay.ysuite.pluginsdk.HookPlugin;
import com.yagay.hook.SharedHookDispatch;
import java.lang.reflect.*;
import java.util.*;
import org.json.JSONObject;

/** Narrow original OPlus remote-playback STOP decision, only for a live armed task.
 * Optional, separately confirmed exact-signature PAUSE decision; no global visibility or kill suppression. */
public final class PlaybackStopHook implements HookPlugin {
    private record Armed(String pkg,int uid,long time){}
    @Override public AutoCloseable install(Context c)throws Exception{
        if(!"android".equals(c.packageName()))throw new IllegalArgumentException("system_server only");
        ClassLoader cl=c.targetLoader();
        Class<?> activity=Class.forName("com.android.server.wm.ActivityRecord",false,cl);
        Class<?> fragment=Class.forName("com.android.server.wm.TaskFragment",false,cl);
        Class<?> ext=null;try{ext=Class.forName("com.android.server.wm.ActivityTaskSupervisorExtImpl",false,cl);}catch(ClassNotFoundException ignored){}
        Map<Object,Armed> armed=Collections.synchronizedMap(new WeakHashMap<>());
        List<SharedHookDispatch.Handle> handles=new ArrayList<>();
        try{
            int decisions=0,transitions=0,resets=0;
            for(Method m:ext==null?new Method[0]:ext.getDeclaredMethods()){
                if(!m.getName().equals("skipStopActivityWhenRemotePlaying")||m.getReturnType()!=boolean.class||
                    !Arrays.equals(m.getParameterTypes(),new Class<?>[]{activity}))continue;
                handles.add(c.hooks().subscribe(m,0,chain->{
                    try{
                        Object record=chain.getArg(0),task=invoke(record,"getTask");
                        String pkg=packageName(record);Boolean finishing=finishing(record);
                        Armed entry=task==null?null:armed.get(task);
                        if(Boolean.FALSE.equals(finishing)&&entry!=null&&entry.pkg.equals(pkg)&&selected(c,pkg)&&SystemClock.elapsedRealtime()-entry.time<30*60*1000L){
                            c.reporter().accept("OPlus remote playback stop decision overridden for armed task",null);return true;
                        }
                        if(task!=null&&Boolean.TRUE.equals(finishing))armed.remove(task);
                    }catch(Exception|LinkageError ignored){}
                    return chain.proceed();
                },()->c.reporter().accept("Playback STOP decision isolated",null)));decisions++;
            }
            // Only exact OPlus/AOSP transition shapes; do not infer booleans for unknown overloads.
            for(Method m:fragment.getDeclaredMethods()){
                Class<?>[] p=m.getParameterTypes();
                if(!m.getName().equals("startPausing")||m.getReturnType()!=boolean.class||
                    !(Arrays.equals(p,new Class<?>[]{boolean.class,activity,String.class})||
                      Arrays.equals(p,new Class<?>[]{boolean.class,boolean.class,activity,String.class})||
                      Arrays.equals(p,new Class<?>[]{boolean.class,boolean.class,activity,activity,String.class})))continue;
                boolean two=p.length>=4;int candidateIndex=p.length-2,reasonIndex=p.length-1;
                handles.add(c.hooks().subscribe(m,0,chain->{
                    Object task=null;Armed prior=null;boolean added=false;
                    try{
                        Object receiver=chain.getThisObject(),record=field(receiver,"mResumedActivity");
                        task=invoke(record,"getTask");String pkg=packageName(record);
                        String next=packageName(chain.getArg(candidateIndex));String reason=(String)chain.getArg(reasonIndex);
                        boolean sleeping=Boolean.TRUE.equals(chain.getArg(two?1:0));
                        boolean leaving=two?Boolean.TRUE.equals(chain.getArg(0)):Boolean.TRUE.equals(fieldOrNull(fieldOrNull(receiver,"mTaskSupervisor"),"mUserLeaving"));
                        if(task!=null&&Boolean.FALSE.equals(finishing(record))&&selected(c,pkg)){
                            boolean same=pkg.equals(next);
                            boolean transition=!same&&(sleeping||leaving||(next!=null&&!next.equals(pkg))||BackgroundPlaybackPolicy.shouldArmHiddenBackground(true,false,false,next,reason)||BackgroundPlaybackPolicy.isBackgroundTransition(reason));
                            if(transition){
                                synchronized(armed){if(armed.size()>128)armed.clear();prior=armed.put(task,new Armed(pkg,activityUid(record),SystemClock.elapsedRealtime()));added=true;}
                                // Explicit opt-in; never suppress navigation to a known activity, secondary display, or finishing.
                                Object display=invoke(record,"getDisplayId");
                                if(display instanceof Integer id&&id==0&&next==null){
                                    JSONObject cfg=new JSONObject(c.configuration().getString("app.android","{}"));
                                    boolean lock=sleeping&&cfg.optBoolean("preserveLockPause",false)&&LockScreenPolicy.preservePlaybackOnLock(sleeping,false);
                                    boolean hide=!sleeping&&leaving&&cfg.optBoolean("preserveBackgroundPause",false)&&BackgroundPlaybackPolicy.isVisibilityHide(reason);
                                    if(lock||hide){c.reporter().accept(lock?"Opt-in primary-display lock PAUSE suppression":"Opt-in background PAUSE suppression",null);return false;}
                                }
                            }
                        }
                    }catch(Exception|LinkageError ignored){}
                    try{return chain.proceed();}
                    catch(Throwable error){if(added&&task!=null){if(prior==null)armed.remove(task);else armed.put(task,prior);}throw error;}
                },()->c.reporter().accept("Playback transition observer isolated",null)));transitions++;
            }
            for(Method m:activity.getDeclaredMethods()){
                if(!m.getName().equals("setState")||m.getReturnType()!=void.class||m.getParameterCount()!=2||!m.getParameterTypes()[0].isEnum()||m.getParameterTypes()[1]!=String.class)continue;
                handles.add(c.hooks().subscribe(m,0,chain->{
                    Object result=chain.proceed();
                    try{Object state=chain.getArg(0);if(state instanceof Enum<?> e&&Set.of("RESUMED","DESTROYED","STOPPED").contains(e.name())){
                        Object record=chain.getThisObject(),task=invoke(record,"getTask");
                        if(task!=null){
                            Armed previous=armed.get(task);String reason=(String)chain.getArg(1);
                            if(previous!=null&&previous.pkg.equals(packageName(record))&&
                                ("DESTROYED".equals(e.name())||Boolean.TRUE.equals(finishing(record))||
                                 !BackgroundPlaybackPolicy.shouldRetainArmedProtection(true,reason)))armed.remove(task);
                        }
                    }}catch(Exception|LinkageError ignored){}
                    return result;
                },()->c.reporter().accept("Playback state observer isolated",null)));resets++;
            }
            // Original removed-task service protection, narrowed to an exact signature and
            // one currently armed package/user. No generic SIGKILL or explicit force-stop interception.
            try{
                Class<?> local=Class.forName("com.android.server.am.ActivityManagerService$LocalService",false,cl);
                Method cleanup=local.getDeclaredMethod("cleanUpServices",int.class,android.content.ComponentName.class,android.content.Intent.class);
                if(cleanup.getReturnType()==void.class)handles.add(c.hooks().subscribe(cleanup,0,chain->{
                    try{
                        JSONObject config=new JSONObject(c.configuration().getString("app.android","{}"));
                        int user=(Integer)chain.getArg(0);Object target=chain.getArg(1);
                        if(config.optBoolean("preserveTaskServices",false)&&target instanceof android.content.ComponentName component&&selected(c,component.getPackageName())){
                            boolean eligible=false;
                            synchronized(armed){
                                for(Armed a:armed.values())if(a.uid>=10000&&a.uid/100000==user&&a.pkg.equals(component.getPackageName())&&SystemClock.elapsedRealtime()-a.time<30*60*1000L){eligible=true;break;}
                            }
                            if(eligible){c.reporter().accept("Opt-in armed task service cleanup protection",null);return null;}
                        }
                    }catch(Exception|LinkageError ignored){}
                    return chain.proceed();
                },()->c.reporter().accept("Removed-task protection isolated",null)));
            }catch(Exception|LinkageError ignored){c.reporter().accept("Exact removed-task service cleanup signature unavailable",null);}
            if(transitions==0||resets==0)throw new UnsupportedOperationException("Verified transition/reset signatures unavailable");
            if(decisions==0)c.reporter().accept("Vendor STOP decision unavailable; only separately enabled PAUSE path can apply",null);
        }catch(Exception|LinkageError e){for(var h:handles)try{h.unhook();}catch(Exception ignored){}armed.clear();throw e;}
        c.reporter().accept("Vendor transition hooks installed; STOP and optional PAUSE behavior require physical verification",null);
        return ()->{armed.clear();Exception failure=null;for(var h:handles)try{h.unhook();}catch(Exception e){if(failure==null)failure=e;else failure.addSuppressed(e);}if(failure!=null)throw failure;};
    }
    private static boolean selected(Context c,String pkg){
        if(pkg==null||Set.of("android","com.android.systemui",com.yagay.ysuite.pluginsdk.PluginProtocol.HOST_PACKAGE).contains(pkg))return false;
        try{JSONObject data=new JSONObject(c.configuration().getString("app.android","{}"));return data.optBoolean("enabled",false)&&Arrays.asList(data.optString("packages").split(",")).contains(pkg);}
        catch(Exception e){return false;}
    }
    private static String packageName(Object record)throws Exception{if(record==null)return null;Object value=field(record,"packageName");return value instanceof String s?s:null;}
    private static int activityUid(Object record){
        try{Object info=field(record,"info");return info instanceof android.content.pm.ActivityInfo a&&a.applicationInfo!=null?a.applicationInfo.uid:-1;}
        catch(Exception e){return -1;}
    }
    private static Boolean finishing(Object record)throws Exception{Object value=field(record,"finishing");return value instanceof Boolean b?b:null;}
    private static Object fieldOrNull(Object obj,String name){try{return field(obj,name);}catch(Exception e){return null;}}
    private static Object field(Object obj,String name)throws Exception{
        if(obj==null)return null;
        for(Class<?> c=obj.getClass();c!=null;c=c.getSuperclass())try{Field f=c.getDeclaredField(name);f.setAccessible(true);return f.get(obj);}catch(NoSuchFieldException ignored){}
        throw new NoSuchFieldException(name);
    }
    private static Object invoke(Object obj,String name)throws Exception{
        if(obj==null)return null;
        for(Class<?> c=obj.getClass();c!=null;c=c.getSuperclass())try{Method m=c.getDeclaredMethod(name);m.setAccessible(true);return m.invoke(obj);}catch(NoSuchMethodException ignored){}
        throw new NoSuchMethodException(name);
    }
}
