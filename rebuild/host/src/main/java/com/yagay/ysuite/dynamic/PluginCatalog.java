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
    private volatile Map<String,String> scanReport=Map.of();
    private static final String LOCAL_PERMISSION_SUFFIX=".DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION";
    private static final String PROFILE_RECEIVER="androidx.profileinstaller.ProfileInstallReceiver";
    private static final String ROOM_SERVICE="androidx.room.MultiInstanceInvalidationService";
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
    private static void require(boolean valid,String reason) {
        if(!valid)throw new SecurityException(reason);
    }
    // These exact AndroidX manifest entries do not grant a device capability to a plugin.
    private static boolean localPermissionsOnly(PackageInfo info) {
        String local=info.packageName+LOCAL_PERMISSION_SUFFIX;
        boolean declared=false;
        if(info.permissions!=null)for(PermissionInfo permission:info.permissions){
            if(!local.equals(permission.name)||permission.protectionLevel!=PermissionInfo.PROTECTION_SIGNATURE||declared)return false;
            declared=true;
        }
        if(info.requestedPermissions!=null)for(String permission:info.requestedPermissions)
            if(!declared||!local.equals(permission))return false;
        return true;
    }
    private static boolean infrastructureReceiversOnly(PackageInfo info){
        if(info.receivers==null)return true;
        return info.receivers.length<=1&&Arrays.stream(info.receivers).allMatch(r->
            PROFILE_RECEIVER.equals(r.name)&&r.exported&&"android.permission.DUMP".equals(r.permission));
    }
    private static ServiceInfo pluginService(PackageInfo info){
        ServiceInfo candidate=null;
        if(info.services!=null)for(ServiceInfo service:info.services){
            if(ROOM_SERVICE.equals(service.name)&&!service.exported&&service.permission==null)continue;
            require(candidate==null,"UNEXPECTED_SERVICE");
            candidate=service;
        }
        require(candidate!=null&&candidate.exported&&candidate.enabled&&info.applicationInfo.enabled&&PERMISSION.equals(candidate.permission)&&candidate.metaData!=null,"PLUGIN_SERVICE_PROTOCOL");
        return candidate;
    }
    private Entry validate(PackageInfo info, File apk) throws Exception {
        require(info!=null&&info.applicationInfo!=null&&!context.getPackageName().equals(info.packageName),"INVALID_PACKAGE");
        Set<String> trusted=signers(pm.getPackageInfo(context.getPackageName(),PackageManager.GET_SIGNING_CERTIFICATES));
        require(!trusted.isEmpty()&&trusted.equals(signers(info)),"SIGNATURE_MISMATCH");
        require(!nonempty(info.activities)&&!nonempty(info.applicationInfo.splitSourceDirs),"ACTIVITY_OR_SPLIT_NOT_ALLOWED");
        require(localPermissionsOnly(info),"PLUGIN_REQUESTS_DEVICE_PERMISSION");
        require(infrastructureReceiversOnly(info),"UNEXPECTED_RECEIVER");
        require(info.providers==null||Arrays.stream(info.providers).noneMatch(p->p.exported),"EXPORTED_PROVIDER");
        ServiceInfo service=pluginService(info);
        String id=service.metaData.getString(ID);
        require(validId(id)&&service.metaData.getInt(API,-1)==VERSION&&COMMON_VERSION.equals(service.metaData.getString(COMMON)),"SDK_PROTOCOL_MISMATCH");
        Set<String> caps=new HashSet<>();
        String raw=service.metaData.getString(CAPABILITIES,"");
        if(!raw.isBlank()) for(String c:raw.split(",",-1)) { require(validCapability(c)&&caps.add(c),"INVALID_CAPABILITY"); }
        try(ZipFile zip=new ZipFile(apk)) {
            var entries=zip.entries(); while(entries.hasMoreElements()) {
                String n=entries.nextElement().getName();
                require(!n.startsWith("META-INF/xposed/")&&!n.equals("assets/xposed_init"),"INDEPENDENT_XPOSED_ENTRY");
                require(!n.startsWith("lib/")||!n.endsWith(".so")||n.startsWith("lib/arm64-v8a/"),"UNSUPPORTED_ABI");
            }
        }
        String hookClass=service.metaData.getString("ysuite.plugin.hook","");
        require(hookClass.isEmpty()||(caps.contains("LSPOSED")&&hookClass.matches("[A-Za-z_$][A-Za-z0-9_$]*(\\.[A-Za-z_$][A-Za-z0-9_$]*)+")),"INVALID_HOOK");
        Set<String> events=new HashSet<>();
        String eventRaw=service.metaData.getString(EVENTS,"");
        if(!eventRaw.isBlank())for(String e:eventRaw.split(",",-1)){
            String required=eventCapability(e);
            require(required!=null&&caps.contains(required)&&events.add(e),"INVALID_EVENT");
        }
        Set<String> systemTargets=new HashSet<>();
        String systemRaw=service.metaData.getString("ysuite.plugin.systemTargets","");
        if(!systemRaw.isBlank())for(String target:systemRaw.split(",",-1)){
            require(!hookClass.isEmpty()&&("android".equals(target)||target.matches("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+"))&&systemTargets.add(target)&&systemTargets.size()<=16,"INVALID_SYSTEM_TARGET");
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
        Map<String,String> report=new TreeMap<>();
        Set<ComponentName> seen=new HashSet<>();
        for(ResolveInfo r:pm.queryIntentServices(new Intent(ACTION),PackageManager.GET_META_DATA|PackageManager.MATCH_DISABLED_COMPONENTS)) {
            if(r.serviceInfo==null)continue;
            String pkg=r.serviceInfo.packageName;
            if(!seen.add(new ComponentName(pkg,r.serviceInfo.name)))continue;
            try {
                PackageInfo info=pm.getPackageInfo(pkg,FLAGS);
                Entry entry=validate(info,new File(info.applicationInfo.sourceDir));
                require(entry!=null&&entry.service().getClassName().equals(r.serviceInfo.name),"SERVICE_DISCOVERY_MISMATCH");
                found.add(entry); counts.merge(entry.id(),1,Integer::sum);
                report.put(pkg,"COMPATIBLE");
            } catch(SecurityException e) {report.put(pkg,safeReason(e));}
              catch(Exception e) {report.put(pkg,"PACKAGE_READ_FAILED");}
        }
        found.removeIf(e->{if(counts.get(e.id())==1)return false;report.put(e.pkg(),"DUPLICATE_PLUGIN_ID");return true;});
        found.sort(Comparator.comparing(Entry::label,String.CASE_INSENSITIVE_ORDER));
        scanReport=Map.copyOf(report);
        return found;
    }
    static String safeReason(Exception e){
        String reason=e.getMessage();
        return reason!=null&&reason.matches("[A-Z_]{1,64}")?reason:"PACKAGE_READ_FAILED";
    }
    Map<String,String> scanReport(){return scanReport;}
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
            if(candidate==null)throw new SecurityException("INCOMPATIBLE_PLUGIN");
            Entry installed=find(candidate.pkg());
            if(installed!=null&&(!installed.id().equals(candidate.id())||candidate.version()<=installed.version()))
                throw new SecurityException("PLUGIN_ID_OR_VERSION_MISMATCH");
            for(Entry e:scan())if(e.id().equals(candidate.id())&&!e.pkg().equals(candidate.pkg()))throw new SecurityException("DUPLICATE_PLUGIN_ID");
            return file;
        } catch(Exception e){file.delete();throw e;}
    }
}
