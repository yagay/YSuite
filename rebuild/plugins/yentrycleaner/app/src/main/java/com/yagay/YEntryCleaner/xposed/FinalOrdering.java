package com.yagay.YEntryCleaner.xposed;

import android.content.Intent;
import android.content.pm.ResolveInfo;
import android.os.Looper;
import com.yagay.YEntryCleaner.domain.IntentClassification;
import com.yagay.hook.SharedHookDispatch;
import com.yagay.ysuite.pluginsdk.HookPlugin;
import java.lang.reflect.Method;
import java.util.*;
import org.json.JSONObject;

/** Original resolver ranked and alphabetic boundaries; stable subgroup ordering and caller targets preserved. */
final class FinalOrdering {
    static int install(HookPlugin.Context c,List<SharedHookDispatch.Handle> hooks){
        int count=0;Set<Method> seen=new HashSet<>();
        for(String name:List.of("com.android.internal.app.ResolverListAdapter","com.android.internal.app.ChooserListAdapter","com.android.intentresolver.ResolverListAdapter","com.android.intentresolver.ChooserListAdapter")){
            try{
                Class<?> cl=Class.forName(name,false,c.targetLoader());
                for(Method m:cl.getDeclaredMethods()){
                    if(!m.getName().equals("processSortedList")||!Arrays.equals(m.getParameterTypes(),new Class<?>[]{List.class,boolean.class})||!seen.add(m))continue;
                    hooks.add(c.hooks().subscribe(m,0,chain->{
                        List<?> ordered=null;Object[] args=null;
                        try{if(chain.getArg(0) instanceof List<?> list){ordered=order(c,chain.getThisObject(),list,false,Set.of());if(ordered!=list){args=chain.getArgs().toArray();args[0]=ordered;}}}
                        catch(Exception|LinkageError ignored){}
                        return args==null?chain.proceed():chain.proceed(args);
                    },()->c.reporter().accept("Resolver ranked hook isolated",null)));count++;
                }
            }catch(Exception|LinkageError ignored){}
        }
        boolean hasChooser=false;
        for(String name:List.of("com.android.internal.app.ChooserListAdapter","com.android.intentresolver.ChooserListAdapter"))try{Class.forName(name,false,c.targetLoader());hasChooser=true;}catch(Exception|LinkageError ignored){}
        if(hasChooser)try{
            Method m=Class.forName("android.widget.BaseAdapter",false,c.targetLoader()).getDeclaredMethod("notifyDataSetChanged");
            hooks.add(c.hooks().subscribe(m,0,chain->{
                try{
                    Object adapter=chain.getThisObject();
                    if(adapter!=null&&OrderingAccess.isChooser(adapter)&&Looper.myLooper()==Looper.getMainLooper()){
                        Object raw=OrderingAccess.field(adapter,"mSortedList"),callers=OrderingAccess.field(adapter,"mCallerTargets");
                        if(raw!=null&&raw.getClass()==ArrayList.class&&callers instanceof List<?> fixed){
                            Set<String> packages=new HashSet<>();
                            for(Object target:fixed){ResolveInfo info=(ResolveInfo)OrderingAccess.call(target,"getResolveInfo");packages.add(info.activityInfo.packageName);}
                            @SuppressWarnings("unchecked") ArrayList<Object> list=(ArrayList<Object>)raw;
                            List<?> ordered=order(c,adapter,list,true,packages);
                            if(ordered!=list)for(int i=0;i<list.size();i++)list.set(i,ordered.get(i));
                        }
                    }
                }catch(Exception|LinkageError ignored){}
                return chain.proceed();
            },()->c.reporter().accept("Resolver alphabetic hook isolated",null)));count++;
        }catch(Exception|LinkageError ignored){}
        return count;
    }
    private static List<?> order(HookPlugin.Context c,Object adapter,List<?> list,boolean alpha,Set<String> fixed)throws Exception{
        if(adapter==null||list.size()<2||list.size()>1000)return list;
        JSONObject config=new JSONObject(c.configuration().getString("app."+c.packageName(),"{}"));
        if("SHOW_ALL".equals(config.optString("mode","SHOW_ALL")))return list;
        Intent outer=(Intent)OrderingAccess.targetIntent(adapter),intent=outer.getSelector()==null?outer:outer.getSelector();
        if(outer.getComponent()!=null||outer.getPackage()!=null||intent.getComponent()!=null||intent.getPackage()!=null)return list;
        String kind=IntentClassification.classify(intent.getAction(),intent.getScheme(),intent.getType());
        if(kind==null)return list;
        Map<String,Map<String,Integer>> orders=new HashMap<>();
        for(String line:config.optString("priority").split("\\R")){
            String[] a=line.split("\\|",2);if(a.length!=2||!a[1].matches("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+"))continue;
            var ranks=orders.computeIfAbsent(a[0],k->new LinkedHashMap<>());ranks.putIfAbsent(a[1],ranks.size());
        }
        if(orders.isEmpty())return list;
        ArrayList<Object> result=new ArrayList<>(list);
        Map<String,List<Integer>> positions=new HashMap<>();Map<Integer,String> names=new HashMap<>();
        for(int i=0;i<list.size();i++){
            Object item=list.get(i);
            ResolveInfo info=item instanceof ResolveInfo r?r:alpha?(ResolveInfo)OrderingAccess.call(item,"getResolveInfo"):(ResolveInfo)item.getClass().getMethod("getResolveInfoAt",int.class).invoke(item,0);
            if(info==null||info.activityInfo==null)return list;
            String pkg=info.activityInfo.packageName;
            if(fixed.contains(pkg))continue;
            String effective="BROWSER".equals(kind)?ResolverHook.webKind(info):kind;
            if(effective==null||!orders.containsKey(effective))continue;
            positions.computeIfAbsent(effective,k->new ArrayList<>()).add(i);names.put(i,pkg);
        }
        for(var e:positions.entrySet()){
            List<Integer> indices=e.getValue(),sorted=new ArrayList<>(indices);var ranks=orders.get(e.getKey());
            sorted.sort(Comparator.comparingInt(i->ranks.getOrDefault(names.get(i),Integer.MAX_VALUE)));
            for(int i=0;i<indices.size();i++)result.set(indices.get(i),list.get(sorted.get(i)));
        }
        return result.equals(list)?list:result;
    }
}
