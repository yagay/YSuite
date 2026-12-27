package com.yagay.ysuite.dynamic;
import android.content.*;
import android.content.pm.*;
import org.json.*;
import java.util.*;

/** Durable, owner/installation-scoped component changes. Explicit reconcile only; never override unrelated edits. */
final class ComponentLedger {
    private static final Set<Integer> RESTORABLE=Set.of(PackageManager.COMPONENT_ENABLED_STATE_DEFAULT,PackageManager.COMPONENT_ENABLED_STATE_ENABLED,PackageManager.COMPONENT_ENABLED_STATE_DISABLED);
    private static String key(PluginCatalog.Entry e){return e.pkg()+":"+e.id()+":"+e.epoch();}
    private static SharedPreferences prefs(Context c){return c.getSharedPreferences("component_ledger_v1",Context.MODE_PRIVATE);}
    private static JSONObject ledger(Context c,PluginCatalog.Entry e)throws JSONException{return new JSONObject(prefs(c).getString(key(e),"{}"));}
    private static boolean persist(Context c,PluginCatalog.Entry e,JSONObject data){return prefs(c).edit().putString(key(e),data.toString()).commit();}
    private static ComponentName validate(Context c,String target)throws Exception{
        if(!target.matches("[A-Za-z_][A-Za-z0-9_]*(\\.[A-Za-z_][A-Za-z0-9_]*)+/[A-Za-z_$][A-Za-z0-9_$]*(\\.[A-Za-z_$][A-Za-z0-9_$]*)+"))throw new IllegalArgumentException();
        ComponentName n=ComponentName.unflattenFromString(target);String pkg=n.getPackageName();
        if(pkg.equals(c.getPackageName())||new PluginCatalog(c).find(pkg)!=null)throw new SecurityException();
        var info=c.getPackageManager().getActivityInfo(n,PackageManager.MATCH_DISABLED_COMPONENTS);
        if(!info.exported||(info.applicationInfo.flags&(ApplicationInfo.FLAG_SYSTEM|ApplicationInfo.FLAG_UPDATED_SYSTEM_APP))!=0)throw new SecurityException();
        return n;
    }
    private static String command(int state){return switch(state){case 0 -> "default-state";case 1 -> "enable";case 2 -> "disable";default -> throw new IllegalArgumentException();};}
    private static long epoch(Context c,ComponentName n)throws Exception{return c.getPackageManager().getPackageInfo(n.getPackageName(),0).firstInstallTime;}
    static synchronized HostOperations.Result run(Context c,PluginCatalog.Entry e,String op,String target){
        try{
            JSONObject data=ledger(c,e);
            if(op.equals("component_ledger")){
                if(!target.isEmpty())return result("INVALID_TARGET");JSONArray rows=new JSONArray();
                for(Iterator<String> it=data.keys();it.hasNext();){String component=it.next();JSONObject row=data.getJSONObject(component);JSONObject display=new JSONObject(row.toString()).put("component",component);
                    try{ComponentName n=validate(c,component);display.put("current",c.getPackageManager().getComponentEnabledSetting(n)).put("sameInstallation",epoch(c,n)==row.getLong("epoch"));}
                    catch(Exception ex){display.put("current","UNAVAILABLE");}rows.put(display);
                }return new HostOperations.Result("COMPLETED",rows.toString());
            }
            ComponentName n=validate(c,target);long epoch=epoch(c,n);int current=c.getPackageManager().getComponentEnabledSetting(n);
            JSONObject row=data.optJSONObject(target);if(row!=null&&row.optLong("epoch")!=epoch)return result("INSTALLATION_CHANGED");
            if(op.equals("component_restore")||op.equals("component_reapply")){
                if(row==null)return result("NO_MANAGED_CHANGE");
                int before=row.getInt("before"),desired=row.getInt("desired");int wanted=op.equals("component_restore")?before:desired,expected=op.equals("component_restore")?desired:before;
                // A user or another app may have changed state since our command; do not overwrite a third state.
                if(current!=expected&&current!=wanted)return result("STATE_CONFLICT");
                var r=current==wanted?result("COMPLETED"):HostOperations.rootStrict("/system/bin/pm "+command(wanted)+" --user current '"+target+"'");
                if(!r.status().equals("COMPLETED"))return r;
                if(c.getPackageManager().getComponentEnabledSetting(n)!=wanted)return result("STATE_NOT_CONFIRMED");
                if(op.equals("component_restore"))data.remove(target);else row.put("phase","APPLIED");
                return persist(c,e,data)?result("COMPLETED"):result("LEDGER_WRITE_FAILED");
            }
            if(!RESTORABLE.contains(current))return result("UNSUPPORTED_PRIOR_STATE");
            int desired=op.equals("enable_component")?PackageManager.COMPONENT_ENABLED_STATE_ENABLED:PackageManager.COMPONENT_ENABLED_STATE_DISABLED;
            if(row==null){if(data.length()>=100)return result("LEDGER_LIMIT");row=new JSONObject().put("epoch",epoch).put("before",current);}
            else if(current!=row.optInt("before")&&current!=row.optInt("desired"))return result("STATE_CONFLICT");
            row.put("desired",desired).put("phase","PENDING");data.put(target,row);
            // Persist before invoking Root, so process death does not lose the previous state.
            if(!persist(c,e,data))return result("LEDGER_WRITE_FAILED");
            var r=current==desired?result("COMPLETED"):HostOperations.rootStrict("/system/bin/pm "+command(desired)+" --user current '"+target+"'");
            if(!r.status().equals("COMPLETED"))return r;
            if(c.getPackageManager().getComponentEnabledSetting(n)!=desired)return result("STATE_NOT_CONFIRMED");
            row.put("phase","APPLIED");return persist(c,e,data)?result("COMPLETED"):result("LEDGER_WRITE_FAILED");
        }catch(SecurityException ex){return result("SYSTEM_OR_PRIVATE_COMPONENT_DENIED");}catch(Exception ex){return result("FAILED");}
    }
    static synchronized boolean pending(Context c,PluginCatalog.Entry e){try{return ledger(c,e).length()>0;}catch(Exception ex){return true;}}
    static synchronized String restoreAll(Context c,PluginCatalog.Entry e){
        try{
            JSONObject data=ledger(c,e);ArrayList<String> names=new ArrayList<>();data.keys().forEachRemaining(names::add);int restored=0;StringBuilder failures=new StringBuilder();
            for(String target:names){var r=run(c,e,"component_restore",target);if(r.status().equals("COMPLETED"))restored++;else failures.append(target).append(": ").append(r.status()).append('\n');}
            return "Restored "+restored+" / "+names.size()+"\n"+failures;
        }catch(Exception ex){return "Ledger unavailable";}
    }
    private static HostOperations.Result result(String status){return new HostOperations.Result(status,"");}
}
