package com.yagay.ysuite.dynamic.hook;

import android.content.SharedPreferences;
import android.util.Log;
import com.yagay.common.hook.modern.YModernHooks;
import com.yagay.ysuite.pluginsdk.HookPlugin;
import com.yagay.ysuite.pluginsdk.PluginProtocol;
import dalvik.system.DexClassLoader;
import io.github.libxposed.api.XposedModule;
import java.io.*;
import java.security.MessageDigest;
import java.util.*;
import org.json.*;

/** One LSPosed owner. Registry supplied by the signed Suite app via framework remote preferences. */
public final class DynamicXposedModule extends XposedModule {
    private final Map<String,Loaded> active=new HashMap<>();
    private final Set<String> failedDetach=new HashSet<>();
    private record Loaded(String fingerprint,AutoCloseable handle){}
    private YModernHooks hooks;
    private SharedPreferences registry;
    private String packageName;
    private ClassLoader targetLoader;
    private SharedPreferences.OnSharedPreferenceChangeListener listener;
    @Override public void onPackageReady(PackageReadyParam param) {
        if(!param.isFirstPackage()||packageName!=null||param.getPackageName().equals(PluginProtocol.HOST_PACKAGE))return;
        initialize(param.getPackageName(),param.getClassLoader());
    }
    @Override public void onSystemServerStarting(SystemServerStartingParam param){
        initialize("android",param.getClassLoader());
    }
    private synchronized void initialize(String target,ClassLoader loader){
        if(packageName!=null)return;
        packageName=target;targetLoader=loader;
        try{
            hooks=new YModernHooks(this,"ysuite",3,e->log(Log.WARN,"YSuite","Plugin hook callback failed",e));
            registry=getRemotePreferences("ysuite_dynamic_registry");
            listener=(prefs,key)->{if("entries".equals(key))refresh();};
            registry.registerOnSharedPreferenceChangeListener(listener);
            refresh();
        }catch(RuntimeException|LinkageError e){log(Log.ERROR,"YSuite","Dynamic hook registry unavailable",e);}
    }
    private synchronized void refresh(){
        if(registry==null)return;
        Map<String,JSONObject> requested=new HashMap<>();
        try{
            JSONArray entries=new JSONArray(registry.getString("entries","[]"));
            if(entries.length()>64)throw new IllegalArgumentException("Registry exceeds limit");
            for(int i=0;i<entries.length();i++){
                JSONObject e=entries.getJSONObject(i);
                if(packageName.equals(e.optString("target"))&&e.optString("id").matches("[a-z][a-z0-9-]{0,63}"))
                    if(requested.put(e.getString("id"),e)!=null)throw new IllegalArgumentException("Duplicate plugin ID");
            }
            if(requested.size()>("android".equals(packageName)?8:16))throw new IllegalArgumentException("Too many plugins for target process");
        }catch(Exception e){log(Log.WARN,"YSuite","Invalid registry; detaching plugins",e);requested.clear();}
        for(var iterator=active.entrySet().iterator();iterator.hasNext();){
            var item=iterator.next();JSONObject desired=requested.get(item.getKey());
            if(failedDetach.contains(item.getKey())){requested.remove(item.getKey());continue;}
            if(desired!=null&&item.getValue().fingerprint().equals(desired.optString("sha256")))continue;
            try{item.getValue().handle().close();iterator.remove();}
            catch(Exception|LinkageError error){log(Log.ERROR,"YSuite","Hook detach uncertain; restart target",error);failedDetach.add(item.getKey());requested.remove(item.getKey());}
        }
        for(var wanted:requested.entrySet()){
            if(active.containsKey(wanted.getKey())||failedDetach.contains(wanted.getKey()))continue;
            try{
                JSONObject e=wanted.getValue();String path=e.getString("apk");
                if(!path.startsWith("/data/app/")||!path.endsWith("/base.apk")||!e.getString("sha256").equals(hash(path)))continue;
                ClassLoader loader=new DexClassLoader(path,null,null,getClass().getClassLoader());
                Class<?> entry=Class.forName(e.getString("entry"),true,loader);
                if(entry.getClassLoader()!=loader||!HookPlugin.class.isAssignableFrom(entry))continue;
                HookPlugin plugin=(HookPlugin)entry.getDeclaredConstructor().newInstance();
                var context=new HookPlugin.Context(packageName,targetLoader,getRemotePreferences("plugin_"+wanted.getKey()),hooks,
                    (message,failure)->log(Log.WARN,"YSuite",wanted.getKey()+": "+message,failure));
                AutoCloseable ownership=Objects.requireNonNull(plugin.install(context));
                active.put(wanted.getKey(),new Loaded(e.getString("sha256"),ownership));
                log(Log.INFO,"YSuite","Dynamic plugin loaded: "+wanted.getKey());
            }catch(Exception|LinkageError error){log(Log.ERROR,"YSuite","Dynamic plugin failed: "+wanted.getKey(),error);}
        }
    }
    private static String hash(String path)throws Exception{
        MessageDigest digest=MessageDigest.getInstance("SHA-256");
        try(InputStream in=new FileInputStream(path)){byte[] bytes=new byte[65536];int read;long count=0;while((read=in.read(bytes))!=-1){count+=read;if(count>256L*1024*1024)throw new IOException("APK too large");digest.update(bytes,0,read);}}
        StringBuilder hex=new StringBuilder();for(byte b:digest.digest())hex.append(String.format(Locale.ROOT,"%02x",b&255));return hex.toString();
    }
}
