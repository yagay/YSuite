package com.yagay.ysuite.dynamic;

import android.content.*;
import android.content.pm.*;
import android.net.Uri;
import java.io.*;
import java.security.MessageDigest;
import java.util.*;
import java.util.zip.ZipFile;
import static com.yagay.ysuite.pluginsdk.PluginProtocol.*;

final class PluginCatalog {
    record Entry(String id, String label, String pkg, ComponentName service, long version, long epoch,
                 int uid, Set<String> capabilities, String hookClass, String apkPath, Set<String> events, Set<String> systemTargets) {}
    private final Context context;
    private final PackageManager pm;
    private final SharedPreferences state;
    private static final int FLAGS = PackageManager.GET_SERVICES | PackageManager.GET_META_DATA |
        PackageManager.GET_SIGNING_CERTIFICATES | PackageManager.GET_ACTIVITIES |
        PackageManager.GET_RECEIVERS | PackageManager.GET_PROVIDERS | PackageManager.GET_PERMISSIONS | PackageManager.MATCH_DISABLED_COMPONENTS;
    PluginCatalog(Context context) {
        this.context=context.getApplicationContext(); pm=context.getPackageManager();
        state=context.getSharedPreferences("dynamic_plugins_v1",Context.MODE_PRIVATE);
    }
    private static Set<String> signers(PackageInfo i) {
        Set<String> values=new HashSet<>();
        if(i.signingInfo==null) return values;
        try {
            for(Signature s:i.signingInfo.getApkContentsSigners()) {
                byte[] hash=MessageDigest.getInstance("SHA-256").digest(s.toByteArray());
                StringBuilder hex=new StringBuilder(); for(byte b:hash) hex.append(String.format(Locale.ROOT,"%02x",b&255));
                values.add(hex.toString());
            }
        } catch(Exception e) { return Collections.emptySet(); }
        return values;
    }
    private Entry validate(PackageInfo info, File apk) throws Exception {
        if(info==null||info.applicationInfo==null||info.packageName.equals(context.getPackageName())) return null;
        Set<String> trusted=signers(pm.getPackageInfo(context.getPackageName(),PackageManager.GET_SIGNING_CERTIFICATES));
        if(trusted.isEmpty()||!trusted.equals(signers(info))) return null;
        if(info.services==null||info.services.length!=1||nonempty(info.activities)||nonempty(info.receivers)
            ||nonempty(info.requestedPermissions)||nonempty(info.applicationInfo.splitSourceDirs)
            ||(info.providers!=null&&Arrays.stream(info.providers).anyMatch(p->p.exported))) return null;
        ServiceInfo service=info.services[0];
        if(!service.exported||!service.enabled||!info.applicationInfo.enabled||!PERMISSION.equals(service.permission)
            ||service.metaData==null) return null;
        String id=service.metaData.getString(ID);
        if(!validId(id)||service.metaData.getInt(API,-1)!=VERSION||!COMMON_VERSION.equals(service.metaData.getString(COMMON))) return null;
        Set<String> caps=new HashSet<>();
        String raw=service.metaData.getString(CAPABILITIES,"");
        if(!raw.isBlank()) for(String c:raw.split(",",-1)) { if(!validCapability(c)||!caps.add(c))return null; }
        try(ZipFile zip=new ZipFile(apk)) {
            var entries=zip.entries(); while(entries.hasMoreElements()) {
                String n=entries.nextElement().getName();
                if(n.startsWith("META-INF/xposed/")||n.equals("assets/xposed_init"))return null;
                if(n.startsWith("lib/")&&n.endsWith(".so")&&!n.startsWith("lib/arm64-v8a/"))return null;
            }
        }
        String hookClass=service.metaData.getString("ysuite.plugin.hook","");
        if(!hookClass.isEmpty()&&(!caps.contains("LSPOSED")||!hookClass.matches("[A-Za-z_$][A-Za-z0-9_$]*(\\.[A-Za-z_$][A-Za-z0-9_$]*)+")))return null;
        Set<String> events=new HashSet<>();
        String eventRaw=service.metaData.getString(EVENTS,"");
        if(!eventRaw.isBlank())for(String e:eventRaw.split(",",-1)){
            String required=eventCapability(e);
            if(required==null||!caps.contains(required)||!events.add(e))return null;
        }
        Set<String> systemTargets=new HashSet<>();
        String systemRaw=service.metaData.getString("ysuite.plugin.systemTargets","");
        if(!systemRaw.isBlank())for(String target:systemRaw.split(",",-1)){
            if(hookClass.isEmpty()||!("android".equals(target)||target.matches("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+"))||!systemTargets.add(target)||systemTargets.size()>16)return null;
        }
        return new Entry(id,info.applicationInfo.loadLabel(pm).toString(),info.packageName,
            new ComponentName(info.packageName,service.name),info.getLongVersionCode(),info.firstInstallTime,
            info.applicationInfo.uid,Collections.unmodifiableSet(caps),hookClass,apk.getAbsolutePath(),Set.copyOf(events),Set.copyOf(systemTargets));
    }
    static String eventCapability(String event){
        return switch(event){case "notification_posted","notification_removed" -> "NOTIFICATION_LISTENER"; case "toast_observed" -> "ACCESSIBILITY"; case "hook_ui","hook_surface","hook_status" -> "LSPOSED";default -> null;};
    }
    boolean eventEnabled(Entry e){return enabled(e)&&state.getBoolean("events:"+key(e),false);}
    void setEventEnabled(Entry e,boolean allowed){state.edit().putBoolean("events:"+key(e),allowed).apply();if(!allowed)HostEventBroker.revoke(context,e);}
    private static boolean nonempty(Object[] a){return a!=null&&a.length>0;}
    List<Entry> scan() {
        ArrayList<Entry> found=new ArrayList<>();
        Map<String,Integer> counts=new HashMap<>();
        for(ResolveInfo r:pm.queryIntentServices(new Intent(ACTION),PackageManager.GET_META_DATA)) {
            try {
                PackageInfo info=pm.getPackageInfo(r.serviceInfo.packageName,FLAGS);
                Entry entry=validate(info,new File(info.applicationInfo.sourceDir));
                if(entry!=null&&entry.service().getClassName().equals(r.serviceInfo.name)) {
                    found.add(entry); counts.merge(entry.id(),1,Integer::sum);
                }
            } catch(Exception ignored) {}
        }
        found.removeIf(e->counts.get(e.id())!=1);
        found.sort(Comparator.comparing(Entry::label,String.CASE_INSENSITIVE_ORDER));
        return found;
    }
    Entry find(String pkg) { for(Entry e:scan())if(e.pkg().equals(pkg))return e;return null; }
    private String key(Entry e){return e.pkg()+":"+e.id()+":"+e.version()+":"+e.epoch();}
    boolean enabled(Entry e){return state.getBoolean(key(e),false);}
    void setEnabled(Entry e,boolean enabled){var edit=state.edit().putBoolean(key(e),enabled);if(!enabled)edit.remove("events:"+key(e));edit.apply();if(!enabled){HostEventBroker.revoke(context,e);HostTransferJobs.revoke(context,e);HostNetworkOperations.revoke(e);HostCloudOperations.revoke(e);HostMediaMirror.revoke(context,e);HostCaptureOverlay.revoke(e);var restore=HostCaptureOverlay.restorePrefs(context);if(e.pkg().equals(restore.getString("pkg",""))&&e.epoch()==restore.getLong("epoch",-1))restore.edit().clear().apply();HostLogCaptureService.revoke(e);}HookBroker.refreshAsync();}
    Entry inspect(File file)throws Exception{
        PackageInfo info=pm.getPackageArchiveInfo(file.getAbsolutePath(),FLAGS);
        if(info!=null&&info.applicationInfo!=null){info.applicationInfo.sourceDir=file.getAbsolutePath();info.applicationInfo.publicSourceDir=file.getAbsolutePath();}
        return validate(info,file);
    }
    File stage(Uri uri) throws Exception {
        File dir=new File(context.getCacheDir(),"plugin-install");
        if(!dir.exists()&&!dir.mkdirs())throw new IOException("cache");
        File file=File.createTempFile("plugin-", ".apk",dir);
        try {
            try(InputStream input=context.getContentResolver().openInputStream(uri); OutputStream out=new FileOutputStream(file)) {
                if(input==null)throw new IOException("no input");
                byte[] b=new byte[65536]; long total=0; int n;
                while((n=input.read(b))!=-1){total+=n;if(total>256L*1024*1024)throw new IOException("APK too large");out.write(b,0,n);}
            }
            Entry candidate=inspect(file);
            if(candidate==null)throw new SecurityException("Incompatible or untrusted plugin");
            Entry installed=find(candidate.pkg());
            if(installed!=null&&(!installed.id().equals(candidate.id())||candidate.version()<=installed.version()))
                throw new SecurityException("Plugin ID or version mismatch");
            for(Entry e:scan())if(e.id().equals(candidate.id())&&!e.pkg().equals(candidate.pkg()))throw new SecurityException("Duplicate plugin ID");
            return file;
        } catch(Exception e){file.delete();throw e;}
    }
}
