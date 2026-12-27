package com.yagay.ysuite.dynamic;

import android.content.*;
import android.content.pm.PackageManager;
import io.github.libxposed.service.XposedService;
import io.github.libxposed.service.XposedServiceHelper;
import com.yagay.common.sdk.YCommonAndroid;
import java.util.*;
import java.util.concurrent.Executors;
import java.io.*;
import java.security.MessageDigest;
import org.json.*;

/** App-process LSPosed owner. Only confirmed targets and same-signer enabled plugins enter registry. */
final class HookBroker implements XposedServiceHelper.OnServiceListener {
    private static volatile HookBroker instance;
    private final Context context;
    private final SharedPreferences selections;
    private final java.util.concurrent.Executor executor=Executors.newSingleThreadExecutor();
    private volatile XposedService service;
    private final Map<String,String> pendingScope=new HashMap<>();
    private HookBroker(Context context){
        this.context=context.getApplicationContext();
        selections=context.getSharedPreferences("hook_selections",Context.MODE_PRIVATE);
        IntentFilter filter=new IntentFilter();filter.addAction(Intent.ACTION_PACKAGE_ADDED);filter.addAction(Intent.ACTION_PACKAGE_REMOVED);filter.addAction(Intent.ACTION_PACKAGE_REPLACED);filter.addDataScheme("package");
        BroadcastReceiver receiver=new BroadcastReceiver(){public void onReceive(Context c,Intent i){refreshAsync();HostNetworkOperations.discardStale(context);HostCloudOperations.discardStale(context);HostLogCaptureService.discardStale(context);if(Intent.ACTION_PACKAGE_REMOVED.equals(i.getAction())&&!i.getBooleanExtra(Intent.EXTRA_REPLACING,false)&&i.getData()!=null)HostCloudOperations.removePackage(context,i.getData().getSchemeSpecificPart());}};
        if(android.os.Build.VERSION.SDK_INT>=33)context.registerReceiver(receiver,filter,Context.RECEIVER_NOT_EXPORTED);
        else context.registerReceiver(receiver,filter);
    }
    static synchronized void start(Context context){
        if(instance!=null)return;
        instance=new HookBroker(context);
        try{XposedServiceHelper.registerListener(instance);}catch(RuntimeException|LinkageError e){YCommonAndroid.get().log(5,"LSPosed connector unavailable",e);}
    }
    static boolean connected(){return instance!=null&&instance.service!=null;}
    static void refreshAsync(){HookBroker broker=instance;if(broker!=null)broker.executor.execute(broker::publish);}
    @Override public void onServiceBind(XposedService s){service=s;refreshAsync();}
    @Override public synchronized void onServiceDied(XposedService s){if(service==s){service=null;pendingScope.clear();}}
    static HostOperations.Result apply(PluginCatalog.Entry plugin,String request){
        HookBroker b=instance;if(b==null||b.service==null)return new HostOperations.Result("LSPOSED_DISCONNECTED","");
        return b.applyInternal(plugin,request);
    }
    private synchronized HostOperations.Result applyInternal(PluginCatalog.Entry plugin,String request){
        try{
            PluginCatalog catalog=new PluginCatalog(context);
            PluginCatalog.Entry current=catalog.find(plugin.pkg());
            if(current==null||!current.equals(plugin)||!catalog.enabled(current)||plugin.hookClass().isEmpty())return new HostOperations.Result("PLUGIN_NOT_AUTHORIZED","");
            JSONObject data=new JSONObject(request);String target=data.getString("target");
            JSONObject config=data.getJSONObject("config");
            if(config.length()>64||config.toString().length()>3500)return new HostOperations.Result("INVALID_CONFIGURATION","");
            for(var keys=config.keys();keys.hasNext();){String k=keys.next();Object value=config.get(k);if(!k.matches("[A-Za-z0-9_.-]{1,80}")||!(value instanceof String||value instanceof Number||value instanceof Boolean))return new HostOperations.Result("INVALID_CONFIGURATION","");}
            if(!("android".equals(target)||target.matches("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+"))||target.equals(context.getPackageName())||target.equals(plugin.pkg()))return new HostOperations.Result("INVALID_TARGET","");
            var app=context.getPackageManager().getApplicationInfo(target,0);
            boolean system=(app.flags&android.content.pm.ApplicationInfo.FLAG_SYSTEM)!=0;
            if(system&&(!plugin.systemTargets().contains(target)||!data.optBoolean("allowSystem",false)))return new HostOperations.Result("SYSTEM_TARGET_NOT_DECLARED_OR_CONFIRMED","");
            XposedService s=service;if(s==null)return new HostOperations.Result("LSPOSED_DISCONNECTED","");
            String key=plugin.pkg()+"|"+target;pendingScope.remove(key);
            if(!s.getScope().contains(target)){
                if(config.length()==0){String previous=selections.getString(key,null);if(previous!=null)clearRemote(s,new JSONObject(previous));selections.edit().remove(key).commit();return new HostOperations.Result(publish()?"CONFIG_REVOKED":"REGISTRY_WRITE_FAILED","");}
                if(pendingScope.size()>=64)return new HostOperations.Result("SCOPE_QUEUE_FULL","");
                String ticket=UUID.randomUUID().toString();pendingScope.put(key,ticket);
                s.requestScope(Collections.singletonList(target),new XposedService.OnScopeEventListener(){
                    @Override public void onScopeRequestApproved(List<String> approved){executor.execute(()->{
                        synchronized(HookBroker.this){if(!ticket.equals(pendingScope.get(key)))return;pendingScope.remove(key);
                            try{if(service!=s||approved==null||!approved.contains(target)||!s.getScope().contains(target))return;
                                var outcome=applyInternal(plugin,request);YCommonAndroid.get().log(4,"Suite approved scope delivery: "+outcome.status(),null);
                            }catch(Exception|LinkageError error){YCommonAndroid.get().log(5,"Suite scope delivery failed",error);}
                        }}); }
                    @Override public void onScopeRequestFailed(String message){synchronized(HookBroker.this){pendingScope.remove(key,ticket);}YCommonAndroid.get().log(5,"Suite scope request denied",null);}
                });
                return new HostOperations.Result("SCOPE_REQUESTED_AUTO_DELIVERY_PENDING","");
            }
            String eventToken=config.length()==0?"":java.util.UUID.randomUUID().toString().replace("-","")+java.util.UUID.randomUUID().toString().replace("-","");
            if(!s.getRemotePreferences("plugin_"+plugin.id()).edit().putString("app."+target,config.toString()).putString("event.token."+target,eventToken).commit())return new HostOperations.Result("CONFIG_WRITE_FAILED","");
            if(config.length()==0){String previous=selections.getString(key,null);if(previous!=null)clearRemote(s,new JSONObject(previous));selections.edit().remove(key).commit();}
            else{
                String hash=hash(plugin.apkPath());
                JSONObject choice=new JSONObject().put("pkg",plugin.pkg()).put("id",plugin.id()).put("version",plugin.version()).put("epoch",plugin.epoch()).put("target",target)
                    .put("config",config.toString()).put("eventToken",eventToken).put("systemApproved",system).put("entry",plugin.hookClass()).put("apk",plugin.apkPath()).put("sha256",hash);
                if(!selections.edit().putString(key,choice.toString()).commit())return new HostOperations.Result("REGISTRY_SAVE_FAILED","");
            }
            return publish()?new HostOperations.Result("CONFIG_SENT_TARGET_VERIFICATION_REQUIRED",""):new HostOperations.Result("REGISTRY_WRITE_FAILED","");
        }catch(Exception|LinkageError e){YCommonAndroid.get().log(5,"Hook registry update failed",e);return new HostOperations.Result("FAILED",e.getClass().getSimpleName());}
    }
    static HostOperations.Result configurationStatus(PluginCatalog.Entry plugin,String target){
        HookBroker b=instance;if(b==null)return new HostOperations.Result("LSPOSED_DISCONNECTED","");
        synchronized(b){try{
            if(!("android".equals(target)||target.matches("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z0-9_]+)+")))return new HostOperations.Result("INVALID_TARGET","");
            var catalog=new PluginCatalog(b.context);var fresh=catalog.find(plugin.pkg());if(fresh==null||!fresh.equals(plugin)||!catalog.enabled(fresh))return new HostOperations.Result("PLUGIN_NOT_AUTHORIZED","");
            String key=plugin.pkg()+"|"+target;JSONObject row=new JSONObject(b.selections.getString(key,"{}"));
            boolean selected=row.optLong("version")==plugin.version()&&row.optLong("epoch")==plugin.epoch()&&row.has("config");
            var s=b.service;boolean scoped=s!=null&&s.getScope().contains(target),matches=false,registered=false;
            if(selected&&scoped){matches=row.getString("config").equals(s.getRemotePreferences("plugin_"+plugin.id()).getString("app."+target,""));
                JSONArray rows=new JSONArray(s.getRemotePreferences("ysuite_dynamic_registry").getString("entries","[]"));
                for(int i=0;i<rows.length();i++){JSONObject e=rows.optJSONObject(i);if(e!=null&&plugin.pkg().equals(e.optString("pkg"))&&target.equals(e.optString("target"))&&e.optLong("version")==plugin.version()&&e.optLong("epoch")==plugin.epoch()){registered=true;break;}}
            }
            return new HostOperations.Result("COMPLETED",new JSONObject().put("connected",s!=null).put("scopePending",b.pendingScope.containsKey(key)).put("scoped",scoped).put("selected",selected).put("remoteMatches",matches).put("registryContains",registered).put("targetExecutionVerified",false).toString());
        }catch(Exception|LinkageError e){return new HostOperations.Result("FAILED",e.getClass().getSimpleName());}}
    }
    private synchronized boolean publish(){
        XposedService s=service;if(s==null)return false;
        try{
            PluginCatalog catalog=new PluginCatalog(context);Map<String,PluginCatalog.Entry> installed=new HashMap<>();
            for(var e:catalog.scan())if(catalog.enabled(e))installed.put(e.pkg(),e);
            JSONArray out=new JSONArray();Set<String> scope=new HashSet<>(s.getScope());
            var snapshot=selections.getAll();Map<String,String> claims=new HashMap<>();
            for(Object item:snapshot.values())if(item instanceof String raw)try{
                JSONObject e=new JSONObject(raw);var plugin=installed.get(e.optString("pkg"));
                if(plugin!=null&&plugin.version()==e.optLong("version")&&plugin.epoch()==e.optLong("epoch")&&plugin.apkPath().equals(e.optString("apk"))&&scope.contains(e.optString("target")))
                    claims.put(plugin.id()+"|"+e.optString("target"),plugin.pkg());
            }catch(JSONException ignored){}
            for(Object item:snapshot.values()){
                if(!(item instanceof String raw))continue;
                JSONObject e=new JSONObject(raw);var plugin=installed.get(e.optString("pkg"));
                if(plugin==null||plugin.version()!=e.optLong("version")||plugin.epoch()!=e.optLong("epoch")||
                        !plugin.apkPath().equals(e.optString("apk"))||!plugin.hookClass().equals(e.optString("entry"))||!scope.contains(e.optString("target"))){
                    String claimant=claims.get(e.optString("id")+"|"+e.optString("target"));
                    if(claimant==null||claimant.equals(e.optString("pkg")))clearRemote(s,e);
                    continue;
                }
                try{
                    var app=context.getPackageManager().getApplicationInfo(e.optString("target"),0);
                    if((app.flags&android.content.pm.ApplicationInfo.FLAG_SYSTEM)!=0&&(!e.optBoolean("systemApproved")||!plugin.systemTargets().contains(e.optString("target")))){clearRemote(s,e);continue;}
                }catch(PackageManager.NameNotFoundException gone){clearRemote(s,e);continue;}
                if(!hash(plugin.apkPath()).equals(e.optString("sha256"))){clearRemote(s,e);continue;}
                if(out.length()>=64){clearRemote(s,e);continue;}
                String desired=e.optString("config","");
                // Older preview selections have no retained configuration; they require explicit reapplication.
                if(desired.isEmpty()){clearRemote(s,e);continue;}
                var remote=s.getRemotePreferences("plugin_"+plugin.id());String tk="event.token."+e.optString("target"),ck="app."+e.optString("target");
                if(!desired.equals(remote.getString(ck,""))||!e.optString("eventToken").equals(remote.getString(tk,""))){
                    if(!remote.edit().putString(ck,desired).putString(tk,e.optString("eventToken")).commit())continue;
                }
                e.remove("eventToken");e.remove("config");out.put(e);
            }
            return s.getRemotePreferences("ysuite_dynamic_registry").edit().putString("entries",out.toString()).commit();
        }catch(Exception|LinkageError e){YCommonAndroid.get().log(5,"Hook registry publish failed",e);return false;}
    }
    private static void clearRemote(XposedService service,JSONObject selection){
        try{
            String id=selection.optString("id"),target=selection.optString("target");
            if(!id.matches("[a-z][a-z0-9-]{0,63}")||target.isBlank())return;
            var remote=service.getRemotePreferences("plugin_"+id);
            if(!"{}".equals(remote.getString("app."+target,"{}"))||!remote.getString("event.token."+target,"").isEmpty())
                remote.edit().putString("app."+target,"{}").remove("event.token."+target).commit();
        }catch(Exception|LinkageError ignored){}
    }
    static PluginCatalog.Entry authorizeEvent(String id,String target,String token,int uid,String type){
        HookBroker b=instance;if(b==null)return null;
        return b.authorizeEventInternal(id,target,token,uid,type);
    }
    private synchronized PluginCatalog.Entry authorizeEventInternal(String id,String target,String token,int uid,String type){
        try{
            if(service==null||!service.getScope().contains(target)||context.getPackageManager().getApplicationInfo(target,0).uid!=uid)return null;
            var catalog=new PluginCatalog(context);
            for(var plugin:catalog.scan()){
                if(!plugin.id().equals(id)||!plugin.events().contains(type)||!catalog.eventEnabled(plugin))continue;
                String raw=selections.getString(plugin.pkg()+"|"+target,null);if(raw==null)return null;
                JSONObject s=new JSONObject(raw);
                if(s.optLong("version")!=plugin.version()||s.optLong("epoch")!=plugin.epoch()||!s.optString("apk").equals(plugin.apkPath()))return null;
                String expected=s.optString("eventToken");
                if(expected.length()!=64||token==null||token.length()!=64||!MessageDigest.isEqual(expected.getBytes(java.nio.charset.StandardCharsets.US_ASCII),token.getBytes(java.nio.charset.StandardCharsets.US_ASCII)))return null;
                return plugin;
            }
        }catch(Exception|LinkageError ignored){}
        return null;
    }
    static boolean eventSubjectAllowed(PluginCatalog.Entry entry,String target,String subject){
        HookBroker b=instance;if(b==null)return false;
        synchronized(b){try{
            JSONObject selected=new JSONObject(b.selections.getString(entry.pkg()+"|"+target,"{}"));
            if(selected.optLong("version")!=entry.version()||selected.optLong("epoch")!=entry.epoch()||!entry.systemTargets().contains(target))return false;
            JSONObject config=new JSONObject(selected.getString("config"));
            return config.optBoolean("enabled",false)&&java.util.Arrays.asList(config.optString("eventPackages").split("[,\\s]+")).contains(subject);
        }catch(Exception e){return false;}}
    }
    private static String hash(String path)throws Exception{
        MessageDigest digest=MessageDigest.getInstance("SHA-256");
        try(InputStream in=new FileInputStream(path)){byte[] b=new byte[65536];int n;long count=0;while((n=in.read(b))!=-1){count+=n;if(count>256L*1024*1024)throw new IOException("APK too large");digest.update(b,0,n);}}
        StringBuilder hex=new StringBuilder();for(byte b:digest.digest())hex.append(String.format(Locale.ROOT,"%02x",b&255));return hex.toString();
    }
}
