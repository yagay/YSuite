package com.yagay.YEntryCleaner.xposed;

import android.appwidget.AppWidgetProviderInfo;
import android.content.ComponentName;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.*;
import com.yagay.hook.SharedHookDispatch;
import com.yagay.ysuite.pluginsdk.HookPlugin;
import com.yagay.YEntryCleaner.domain.ComponentIdentity;
import org.json.JSONObject;
import java.lang.reflect.Method;
import java.util.*;

/** Client-scoped port of the original ComponentDiscoveryFilterModule discovery surfaces.
 * No system_server mutation; never modifies source lists or component state.
 * Direct share is limited to the exact hidden ShortcutManager API in a chooser process. */
final class DiscoverySurfaces {
    private static final Set<String> KINDS=Set.of("TILE","SHORTCUT","WIDGET","DIRECT_SHARE");
    private record Policy(String mode,Set<String> selected,Set<String> kinds){}
    private static Policy policy(HookPlugin.Context c)throws Exception{
        JSONObject j=new JSONObject(c.configuration().getString("app."+c.packageName(),"{}"));
        String mode=j.optString("mode","SHOW_ALL");Set<String> selected=new HashSet<>(),kinds=new HashSet<>();
        for(String line:j.optString("rules").split("\\R")){
            String[] a=line.trim().split("\\|",-1);
            if(a.length!=3||!KINDS.contains(a[0])||!a[1].matches("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+")||!a[2].matches("[A-Za-z_$][A-Za-z0-9_$]*(\\.[A-Za-z_$][A-Za-z0-9_$]*)+"))continue;
            selected.add(String.join("|",a));kinds.add(a[0]);
        }
        return new Policy(mode,selected,kinds);
    }
    private static boolean hide(Policy p,String kind,ComponentName name,String caller){
        if(name==null||name.getPackageName().equals(caller)||!p.kinds.contains(kind))return false;
        boolean selected=p.selected.contains(kind+"|"+name.getPackageName()+"|"+name.getClassName());
        return "HIDE_SELECTED".equals(p.mode)?selected:"SHOW_SELECTED".equals(p.mode)&&!selected;
    }
    private static Object filter(HookPlugin.Context c,Object original,String kind)throws Exception{
        if(!(original instanceof List<?> list)||list.size()>4000||list.isEmpty())return original;
        Policy p=policy(c);if(!p.kinds.contains(kind)||"SHOW_ALL".equals(p.mode))return original;
        List<Object> kept=new ArrayList<>(list.size());
        for(Object value:list){
            ComponentName name=null;
            if(value instanceof ResolveInfo r){
                ComponentInfo info="TILE".equals(kind)?r.serviceInfo:r.activityInfo;
                if(info!=null&&info.applicationInfo!=null&&info.applicationInfo.uid/100000==android.os.Process.myUid()/100000){
                    String klass=info instanceof ActivityInfo a?ComponentIdentity.canonicalClassName(a.packageName,a.name,a.targetActivity):info.name;
                    name=new ComponentName(info.packageName,klass);
                }
            }else if("WIDGET".equals(kind)&&value instanceof AppWidgetProviderInfo w){
                if(android.os.Process.myUserHandle().equals(w.getProfile()))name=w.provider;
            }else if("DIRECT_SHARE".equals(kind)&&value!=null&&Set.of("android.content.pm.ShareShortcutInfo","android.content.pm.ShortcutManager$ShareShortcutInfo").contains(value.getClass().getName())){
                Object target=value.getClass().getMethod("getTargetComponent").invoke(value);
                if(target instanceof ComponentName component)name=component;
            }
            if(!hide(p,kind,name,c.packageName()))kept.add(value);
        }
        return kept.size()==list.size()?original:kept;
    }
    private static String queryKind(Method method,Object arg){
        if(!(arg instanceof Intent outer))return null;
        Intent i=outer.getSelector()==null?outer:outer.getSelector();
        if(outer.getPackage()!=null||outer.getComponent()!=null||i.getPackage()!=null||i.getComponent()!=null)return null;
        String action=i.getAction(),name=method.getName();
        if("android.service.quicksettings.action.QS_TILE".equals(action)&&name.equals("queryIntentServices"))return "TILE";
        if(Intent.ACTION_CREATE_SHORTCUT.equals(action)&&name.equals("queryIntentActivities"))return "SHORTCUT";
        if("android.appwidget.action.APPWIDGET_UPDATE".equals(action)&&name.equals("queryBroadcastReceivers"))return "WIDGET";
        return null;
    }
    static void install(HookPlugin.Context c,List<SharedHookDispatch.Handle> handles){
        try{
            Class<?> pm=Class.forName("android.app.ApplicationPackageManager",false,c.targetLoader());
            for(Method m:pm.getDeclaredMethods()){
                if(!Set.of("queryIntentServices","queryIntentActivities","queryBroadcastReceivers").contains(m.getName())||!List.class.equals(m.getReturnType())||m.getParameterCount()!=2||m.getParameterTypes()[0]!=Intent.class)continue;
                if(m.getParameterTypes()[1]!=int.class&&!m.getParameterTypes()[1].getName().equals("android.content.pm.PackageManager$ResolveInfoFlags"))continue;
                handles.add(c.hooks().subscribe(m,0,chain->{
                    Object original=chain.proceed();
                    try{
                        Object flags=chain.getArg(1);
                        long mask=flags instanceof Number n?n.longValue():((Number)flags.getClass().getMethod("getValue").invoke(flags)).longValue();
                        if((mask&PackageManager.MATCH_DISABLED_COMPONENTS)!=0)return original;
                        String kind=queryKind(m,chain.getArg(0));return kind==null?original:filter(c,original,kind);
                    }catch(Exception|LinkageError e){return original;}
                },()->c.reporter().accept("Component discovery callback isolated",null)));
            }
        }catch(Exception|LinkageError e){c.reporter().accept("Component query discovery unavailable",null);}
        try{
            Class<?> widgets=Class.forName("android.appwidget.AppWidgetManager",false,c.targetLoader());
            for(Method m:widgets.getDeclaredMethods()){
                if(!List.class.equals(m.getReturnType()))continue;
                if(!(m.getName().equals("getInstalledProviders")&&m.getParameterCount()==0)&&
                    !(m.getName().equals("getInstalledProvidersForProfile")&&Arrays.equals(m.getParameterTypes(),new Class<?>[]{android.os.UserHandle.class})))continue;
                handles.add(c.hooks().subscribe(m,0,chain->{
                    Object original=chain.proceed();try{return filter(c,original,"WIDGET");}catch(Exception|LinkageError e){return original;}
                },()->c.reporter().accept("Widget discovery callback isolated",null)));
            }
        }catch(Exception|LinkageError e){c.reporter().accept("Widget discovery unavailable",null);}
        boolean chooser=false;
        for(String cls:List.of("com.android.intentresolver.ChooserListAdapter","com.android.internal.app.ChooserListAdapter"))try{
            Class.forName(cls,false,c.targetLoader());chooser=true;
        }catch(Exception|LinkageError ignored){}
        // The legacy framework chooser class exists in other processes; require the actual resolver package.
        if(!chooser||!c.packageName().equals("com.android.intentresolver"))return;
        try{
            Method m=ShortcutManager.class.getDeclaredMethod("getShareTargets",IntentFilter.class);
            if(!List.class.equals(m.getReturnType()))return;
            handles.add(c.hooks().subscribe(m,0,chain->{
                Object original=chain.proceed();try{return filter(c,original,"DIRECT_SHARE");}catch(Exception|LinkageError e){return original;}
            },()->c.reporter().accept("Direct share discovery callback isolated",null)));
        }catch(Exception|LinkageError e){c.reporter().accept("Direct share signature unavailable",null);}
    }
}
