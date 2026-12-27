package com.yagay.YEntryCleaner.xposed;

import android.os.Binder;
import com.yagay.ysuite.pluginsdk.HookPlugin;
import com.yagay.ysuite.pluginsdk.PluginProtocol;
import com.yagay.hook.SharedHookDispatch;
import java.lang.reflect.Method;
import java.util.*;
import org.json.JSONObject;

/** Explicit per-caller package visibility; only verified AppsFilter signatures.
 * Never changes component state or grants package visibility, and fails open on unknown structures. */
final class VisibilityHook {
    static AutoCloseable install(HookPlugin.Context c)throws Exception {
        List<SharedHookDispatch.Handle> handles=new ArrayList<>();Set<Method> seen=new HashSet<>();
        try{
            for(String name:List.of("com.android.server.pm.AppsFilterImpl","com.android.server.pm.AppsFilter")){
                Class<?> cl;try{cl=Class.forName(name,false,c.targetLoader());}catch(ClassNotFoundException e){continue;}
                for(Class<?> type=cl;type!=null;type=type.getSuperclass())for(Method m:type.getDeclaredMethods()){
                    if(!m.getName().equals("shouldFilterApplication")||m.getReturnType()!=boolean.class||!seen.add(m))continue;
                    Class<?>[] parameters=m.getParameterTypes();
                    int uid=-1,target=-1,computer=-1,intCount=0;
                    for(int i=0;i<parameters.length;i++){
                        if(parameters[i]==int.class){if(uid<0)uid=i;intCount++;}
                        String n=parameters[i].getName();if(n.contains("PackageState")||n.endsWith("PackageSetting"))target=i;
                        if(n.startsWith("com.android.server.pm.")&&hasPackagesForUid(parameters[i]))computer=i;
                    }
                    if(uid<0||target<=uid||computer<0||intCount!=2)continue;
                    final int u=uid,t=target,cp=computer;
                    handles.add(c.hooks().subscribe(m,0,chain->{
                        boolean hide=shouldHide(c,chain.getArg(u),chain.getArg(t),chain.getArg(cp));
                        return hide?true:chain.proceed();
                    },()->c.reporter().accept("Package visibility isolated",null)));
                }
            }
            if(handles.isEmpty())throw new UnsupportedOperationException("No verified AppsFilter caller lookup signature");
        }catch(Exception|LinkageError e){for(var h:handles)try{h.unhook();}catch(Exception ignored){}throw e;}
        return ()->{Exception first=null;for(var h:handles)try{h.unhook();}catch(Exception e){if(first==null)first=e;else first.addSuppressed(e);}if(first!=null)throw first;};
    }
    private static boolean shouldHide(HookPlugin.Context c,Object callerArg,Object targetArg,Object computerArg){
                        try{
                            JSONObject config=new JSONObject(c.configuration().getString("app.android","{}"));
                            if(!config.optBoolean("visibility",false))return false;
                            int caller=(Integer)callerArg;if(caller<10000||caller%100000<10000)return false;
                            Set<String> allowed=packages(config.optString("callers")),hidden=packages(config.optString("hidden"));
                            if(allowed.isEmpty()||hidden.isEmpty())return false;
                            Object state=targetArg,computerObj=computerArg;if(state==null||computerObj==null)return false;
                            if(!Boolean.FALSE.equals(OrderingAccess.call(state,"isSystem")))return false;
                            Object value=OrderingAccess.call(state,"getPackageName");if(!(value instanceof String pkg)||!hidden.contains(pkg)||protectedPackage(pkg))return false;
                            Set<String> callers=callerPackages(computerObj,caller);
                            if(!callers.isEmpty()&&allowed.containsAll(callers)&&!callers.contains(pkg)&&callers.stream().noneMatch(VisibilityHook::protectedPackage))return true;
                        }catch(Exception|LinkageError ignored){}
        return false;
    }
    private static boolean protectedPackage(String pkg){return pkg.equals(PluginProtocol.HOST_PACKAGE)||pkg.equals("android")||pkg.startsWith("com.android.")||pkg.startsWith("com.google.android.module");}
    private static Set<String> packages(String raw){Set<String> out=new HashSet<>();for(String s:raw.split("[,\\s]+"))if(s.matches("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+")&&out.size()<128&&!protectedPackage(s))out.add(s);return out;}
    private static Method lookup(Class<?> type)throws NoSuchMethodException{
        for(Class<?> c=type;c!=null;c=c.getSuperclass())try{Method m=c.getDeclaredMethod("getPackagesForUid",int.class);m.setAccessible(true);return m;}catch(NoSuchMethodException ignored){}
        return type.getMethod("getPackagesForUid",int.class);
    }
    private static boolean hasPackagesForUid(Class<?> type){try{lookup(type);return true;}catch(Exception e){return false;}}
    private static Set<String> callerPackages(Object computer,int uid)throws Exception{
        long token=Binder.clearCallingIdentity();try{
            Object result=lookup(computer.getClass()).invoke(computer,uid);
            Set<String> out=new HashSet<>();
            if(result instanceof String[] names)Collections.addAll(out,names);
            else if(result instanceof Collection<?> names)for(Object name:names){if(!(name instanceof String s))return Set.of();out.add(s);}
            return out;
        }finally{Binder.restoreCallingIdentity(token);}
    }
}
