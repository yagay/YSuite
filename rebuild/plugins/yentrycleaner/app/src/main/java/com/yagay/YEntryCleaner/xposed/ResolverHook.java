package com.yagay.YEntryCleaner.xposed;
import android.content.Intent;
import android.content.pm.*;
import com.yagay.YEntryCleaner.domain.*;
import com.yagay.ysuite.pluginsdk.HookPlugin;
import com.yagay.hook.SharedHookDispatch;
import java.lang.reflect.Method;
import java.util.*;
import org.json.JSONObject;

/** Client resolver layer of the main branch query policy. No global package visibility mutation. */
public final class ResolverHook implements HookPlugin {
    private static final Set<String> KINDS=Set.of("SHARE","SHARE_MULTIPLE","OPEN","BROWSER","PROCESS_TEXT","DEEP_LINK");
    private record Rules(String mode,Set<String> selected,Set<String> kinds){}
    private static Rules read(Context c)throws Exception{
        var json=new JSONObject(c.configuration().getString("app."+c.packageName(),"{}"));
        String mode=json.optString("mode","SHOW_ALL");
        if(!Set.of("SHOW_ALL","HIDE_SELECTED","SHOW_SELECTED").contains(mode))mode="SHOW_ALL";
        Set<String> rules=new HashSet<>(),kinds=new HashSet<>();
        for(String line:json.optString("rules").split("\\R")){
            String[] f=line.trim().split("\\|",-1);
            if(f.length!=3||!KINDS.contains(f[0])||!f[1].matches("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+")||!f[2].matches("[A-Za-z_$][A-Za-z0-9_$]*(\\.[A-Za-z_$][A-Za-z0-9_$]*)+"))continue;
            rules.add(f[0]+"|"+f[1]+"|"+f[2]);kinds.add(f[0]);
        }
        return new Rules(mode,Set.copyOf(rules),Set.copyOf(kinds));
    }
    static String webKind(ResolveInfo info){
        try{var f=ResolveInfo.class.getDeclaredField("handleAllWebDataURI");f.setAccessible(true);if(f.getBoolean(info))return "BROWSER";}catch(Exception ignored){}
        var filter=info.filter;if(filter==null)return null;
        if(filter.countDataAuthorities()>0)return "DEEP_LINK";
        for(int i=0;i<filter.countDataSchemes();i++)if(Set.of("http","https").contains(filter.getDataScheme(i)))return "BROWSER";
        return "DEEP_LINK";
    }
    @Override public AutoCloseable install(Context c)throws Exception{
        if("android".equals(c.packageName()))return VisibilityHook.install(c);
        Class<?> pm=Class.forName("android.app.ApplicationPackageManager",false,c.targetLoader());
        List<SharedHookDispatch.Handle> handles=new ArrayList<>();
        ThreadLocal<Boolean> querying=new ThreadLocal<>();
        try{
            for(Method method:pm.getDeclaredMethods()){
                if(!method.getName().equals("queryIntentActivities")||!List.class.isAssignableFrom(method.getReturnType())||method.getParameterCount()==0||method.getParameterTypes()[0]!=Intent.class)continue;
                handles.add(c.hooks().subscribe(method,0,chain->{
                    if(Boolean.TRUE.equals(querying.get()))return chain.proceed();
                    querying.set(true);
                    try{
                        Object original=chain.proceed();
                        try{
                            if(!(original instanceof List<?> list)||list.isEmpty()||!(chain.getArg(0) instanceof Intent outer))return original;
                            Intent intent=outer.getSelector()==null?outer:outer.getSelector();
                            if(outer.getComponent()!=null||outer.getPackage()!=null||intent.getComponent()!=null||intent.getPackage()!=null)return original;
                            // Do not alter component-management/catalog queries requesting disabled entries.
                            if(chain.getArgs().size()>1){
                                Object flags=chain.getArg(1);
                                long mask=flags instanceof Number n?n.longValue():flags!=null&&flags.getClass().getName().equals("android.content.pm.PackageManager$ResolveInfoFlags")?((Number)flags.getClass().getMethod("getValue").invoke(flags)).longValue():-1;
                                if(mask<0||(mask&PackageManager.MATCH_DISABLED_COMPONENTS)!=0)return original;
                            }
                            String kind=IntentClassification.classify(intent.getAction(),intent.getScheme(),intent.getType());
                            if(kind==null)return original;
                            Rules r=read(c);if(r.mode.equals("SHOW_ALL"))return original;
                            List<Object> filtered=new ArrayList<>(list.size());
                            for(Object item:list){
                                if(!(item instanceof ResolveInfo info)||info.activityInfo==null){filtered.add(item);continue;}
                                ActivityInfo a=info.activityInfo;
                                // Always protect the calling package; never mutate original ResolveInfo.
                                if(c.packageName().equals(a.packageName)||a.applicationInfo!=null&&a.applicationInfo.uid==android.os.Process.myUid()){filtered.add(item);continue;}
                                String effective=kind;
                                if("BROWSER".equals(kind)){effective=webKind(info);if(effective==null){filtered.add(item);continue;}}
                                if(!r.kinds.contains(effective)){filtered.add(item);continue;}
                                String id=effective+"|"+a.packageName+"|"+ComponentIdentity.canonicalClassName(a.packageName,a.name,a.targetActivity);
                                boolean selected=r.selected.contains(id);
                                if(r.mode.equals("HIDE_SELECTED")?!selected:selected)filtered.add(item);
                            }
                            if(FilterPolicy.restoreEmpty(kind,list.size(),filtered.size())||filtered.size()==list.size())return original;
                            return filtered;
                        }catch(Exception|LinkageError e){c.reporter().accept("Resolver filter skipped",e);return original;}
                    }finally{querying.remove();}
                },()->c.reporter().accept("Resolver hook isolated",null)));
            }
            FinalOrdering.install(c,handles);
            DiscoverySurfaces.install(c,handles);
            if(handles.isEmpty())throw new UnsupportedOperationException("No verified query or ordering signatures");
        }catch(Exception|LinkageError e){for(var h:handles)try{h.unhook();}catch(Exception ignored){}throw e;}
        c.reporter().accept("Client resolver query hooks installed; OEM chooser path requires verification",null);
        return ()->{Exception failure=null;for(var h:handles)try{h.unhook();}catch(Exception e){if(failure==null)failure=e;else failure.addSuppressed(e);}if(failure!=null)throw failure;};
    }
}
