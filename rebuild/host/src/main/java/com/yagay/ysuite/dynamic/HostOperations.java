package com.yagay.ysuite.dynamic;

import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Environment;
import android.service.notification.StatusBarNotification;
import com.yagay.hook.CommonRootCommand;
import java.io.File;
import java.util.*;
import org.json.*;

/** Typed, bounded host-owned operations. Nothing accepts a command supplied by a plugin. */
final class HostOperations {
    record Result(String status,String payload){}
    static String capability(String op) {
        return switch(op) {
            case "read_logcat","list_processes","process_page","uid_network","process_ticks","process_ticks_all","gpu_metrics","system_metrics","query_share","enable_component","disable_component","component_ledger","component_restore","component_reapply","doze_allow","doze_remove","standby_active","power_state" -> "ROOT";
            case "list_files","mkdir","copy_file","copy_tree","zip_create","zip_extract","move_file","delete_file" -> "ALL_FILES";
            case "media_mirror_start","media_mirror_audio_start","media_mirror_status","media_mirror_stop","list_notifications","media_sessions","media_play","media_pause","media_next","media_previous" -> "NOTIFICATION_LISTENER";
            case "apply_hook_config","hook_config_status" -> "LSPOSED";
            case "shizuku_processes","shizuku_force_stop" -> "SHIZUKU";
            case "provider_copy" -> "NETWORK";
            case "asset_fetch","cloud_add","cloud_forget","cloud_list","cloud_search","cloud_info","cloud_mkdir","cloud_create","cloud_upload","cloud_download","cloud_delete","cloud_rename","cloud_copy","cloud_move" -> "NETWORK";
            case "net_profile_save","net_profile_list","net_profile_delete","net_profile_key_remove","net_connect","net_disconnect","net_trust","net_list","net_info","net_size","net_search","net_checksum","net_mkdir","net_rename","net_copy","net_move","net_delete","net_download","net_upload" -> "NETWORK";
            case "enqueue_download","list_downloads","cancel_download","retry_download","range_enqueue","range_list","range_pause","range_resume","range_remove" -> "NETWORK";
            default -> null;
        };
    }
    static Result run(Context context,PluginCatalog.Entry plugin,String op,String target) {
        try {
            return switch(op) {
                case "hook_config_status" -> HookBroker.configurationStatus(plugin,target);
                case "read_logcat" -> root("logcat -d -v epoch -t 200");
                case "list_processes" -> root("ps -A -o PID,UID,NAME");
                case "process_page" -> processPage(target);
                case "uid_network" -> target.isEmpty()?UidNetwork.read(context):new Result("INVALID_TARGET","");
                case "shizuku_processes","shizuku_force_stop" -> shizuku(context,plugin,op,target);
                case "process_ticks" -> processTicks(target);
                case "process_ticks_all" -> target.isEmpty()?allProcessTicks():new Result("INVALID_TARGET","");
                case "gpu_metrics" -> root("for f in /sys/class/kgsl/kgsl-3d0/gpubusy /sys/class/kgsl/kgsl-3d0/devfreq/cur_freq /sys/class/kgsl/kgsl-3d0/devfreq/min_freq /sys/class/kgsl/kgsl-3d0/devfreq/max_freq /sys/class/devfreq/*gpu*/load /sys/class/devfreq/*gpu*/cur_freq /sys/class/devfreq/*gpu*/min_freq /sys/class/devfreq/*gpu*/max_freq /sys/class/devfreq/*mali*/load /sys/class/devfreq/*mali*/cur_freq /sys/class/devfreq/*mali*/min_freq /sys/class/devfreq/*mali*/max_freq; do [ -r \"$f\" ] && { printf '%s: ' \"$f\"; cat \"$f\"; }; done; true");
                case "system_metrics" -> root("cat /proc/stat /proc/meminfo /proc/net/dev");
                case "doze_allow","doze_remove","standby_active","power_state" -> power(context,op,target);
                case "query_share" -> share(context,target);
                case "enable_component","disable_component","component_ledger","component_restore","component_reapply" -> ComponentLedger.run(context,plugin,op,target);
                case "list_files" -> files(target);
                case "mkdir","copy_file","copy_tree","zip_create","zip_extract","move_file","delete_file" -> HostFileOperations.run(op,target);
                case "list_notifications" -> HostNotificationListener.snapshot();
                case "media_mirror_start","media_mirror_audio_start","media_mirror_status","media_mirror_stop" -> HostMediaMirror.operation(context,plugin,op,target);
                case "media_sessions","media_play","media_pause","media_next","media_previous" -> media(context,op,target);
                case "asset_fetch" -> HostAssetBundle.fetch(context,plugin,target);
                case "provider_copy" -> HostProviderTransfer.run(context,plugin,target);
                case "cloud_add","cloud_forget","cloud_list","cloud_search","cloud_info","cloud_mkdir","cloud_create","cloud_upload","cloud_download","cloud_delete","cloud_rename","cloud_copy","cloud_move" -> HostCloudOperations.run(context,plugin,op,target);
                case "net_profile_save","net_profile_list","net_profile_delete","net_profile_key_remove","net_connect","net_disconnect","net_trust","net_list","net_info","net_size","net_search","net_checksum","net_mkdir","net_rename","net_copy","net_move","net_delete","net_download","net_upload" -> HostNetworkOperations.run(context,plugin,op,target);
                case "range_enqueue","range_list","range_pause","range_resume","range_remove" -> HostTransferJobs.operation(context,plugin,op,target);
                case "enqueue_download" -> download(context,plugin,target);
                case "list_downloads" -> downloads(context,plugin);
                case "cancel_download","retry_download" -> modifyDownload(context,plugin,op,target);
                default -> new Result("UNSUPPORTED","");
            };
        } catch(LinkageError e) {return new Result("BACKEND_UNAVAILABLE",e.getClass().getSimpleName());} catch(Exception e) {return new Result("FAILED",e.getClass().getSimpleName());}
    }
    private static Result shizuku(Context context,PluginCatalog.Entry plugin,String op,String pkg)throws Exception{
        int user=android.os.Process.myUid()/100000;
        if("shizuku_force_stop".equals(op)){
            if(!CommonRootCommand.validPackage(pkg)||pkg.equals(context.getPackageName())||pkg.equals(plugin.pkg()))return new Result("INVALID_TARGET","");
            var app=context.getPackageManager().getApplicationInfo(pkg,0);
            if((app.flags&android.content.pm.ApplicationInfo.FLAG_SYSTEM)!=0)return new Result("SYSTEM_TARGET_DENIED","");
        }
        var coordinator=new com.yagay.common.services.PrivilegeCoordinator();
        java.util.concurrent.atomic.AtomicReference<String> payload=new java.util.concurrent.atomic.AtomicReference<>("");
        var adapter=com.yagay.common.services.YAndroidPrivilegeAdapters.adapter(com.yagay.common.services.PrivilegeCoordinator.Mode.SHIZUKU,
            q->q.operation().equals(op),q->q.confirmed()&&q.userId()==user&&java.util.Objects.equals(q.packageName(),pkg)&&HostShizuku.state()==com.yagay.common.services.PrivilegeCoordinator.State.AVAILABLE,
            q->{var r=HostShizuku.execute(op,pkg,user);payload.set(r.payload());return new com.yagay.common.services.PrivilegeCoordinator.Result(
                com.yagay.common.services.PrivilegeCoordinator.Mode.SHIZUKU,com.yagay.common.services.PrivilegeCoordinator.State.AVAILABLE,"COMPLETED".equals(r.status()),r.status());});
        try(var lease=coordinator.registerOperation(op,adapter)){
            var outcome=coordinator.execute(new com.yagay.common.services.PrivilegeCoordinator.Request(op,pkg,user,true),java.util.List.of(com.yagay.common.services.PrivilegeCoordinator.Mode.SHIZUKU));
            return new Result(outcome.completed()?"COMPLETED":outcome.code(),payload.get());
        }
    }
    private static Result processPage(String target){
        if(!target.matches("0|[1-9][0-9]{0,8}"))return new Result("INVALID_CURSOR","");
        // Keyset paging, not offsets: a changing process list cannot shift earlier rows into the next page.
        return rootStrict("rows=$(ps -A -o PID,UID,NAME) || exit 1; printf '%s\\n' \"$rows\" | sort -n -k1,1 | awk '$1 ~ /^[0-9]+$/ && $1 > "+target+" { if (++n > 100) { print \"MORE\"; exit } printf \"%s|%s|%.160s\\n\", $1,$2,$3 }'");
    }
    private static Result allProcessTicks(){
        // Fixed script; only compact numeric fields, not process arguments. Bound each sample.
        return root("printf 'HZ|'; getconf CLK_TCK 2>/dev/null; count=0; for f in /proc/[0-9]*/stat; do "+
            "[ \"$count\" -ge 512 ] && { printf 'LIMIT|512\n'; break; }; IFS= read -r line < \"$f\" 2>/dev/null || continue; "+
            "pid=${line%% *}; rest=${line##*) }; set -- $rest; [ \"$#\" -ge 20 ] || continue; "+
            "printf 'P|%s|%s|%s|%s\n' \"$pid\" \"${20}\" \"${12}\" \"${13}\"; count=$((count+1)); done; true");
    }
    private static Result processTicks(String target){
        if(!target.matches("[1-9][0-9]{0,8}(,[1-9][0-9]{0,8}){0,31}"))return new Result("INVALID_PID_LIST","");
        // No shell expansion of unvalidated user input. An unavailable CLK_TCK is not invented.
        return root("printf 'HZ|'; getconf CLK_TCK 2>/dev/null; for p in "+target.replace(',', ' ')+"; do [ -r /proc/$p/stat ] && cat /proc/$p/stat; done; true");
    }
    static Result rootStrict(String command){
        if(!CommonRootCommand.authorized())return new Result("DENIED","");
        var result=CommonRootCommand.run(command,8,32768,false);
        if(result.truncated())return new Result("OUTPUT_LIMIT","");
        return new Result(result.ok()?"COMPLETED":result.status().name(),result.output());
    }
    static Result root(String command){
        if(!CommonRootCommand.authorized())return new Result("DENIED","");
        var result=CommonRootCommand.run(command,8,32768,false);
        return new Result(result.ok()?"COMPLETED":result.status().name(),result.output());
    }
    private static Result power(Context context,String op,String pkg)throws Exception{
        if(!CommonRootCommand.validPackage(pkg)||pkg.equals(context.getPackageName()))return new Result("INVALID_TARGET","");
        var app=context.getPackageManager().getApplicationInfo(pkg,0);
        if((app.flags&android.content.pm.ApplicationInfo.FLAG_SYSTEM)!=0)return new Result("SYSTEM_TARGET_DENIED","");
        if("power_state".equals(op)){
            var power=context.getSystemService(android.os.PowerManager.class);var bucket=rootStrict("am get-standby-bucket --user current "+pkg);
            var device=rootStrict("dumpsys deviceidle get deep; dumpsys deviceidle get light");
            return new Result("COMPLETED",new JSONObject().put("batteryOptimizationExempt",power.isIgnoringBatteryOptimizations(pkg)).put("deviceIdleMode",power.isDeviceIdleMode()).put("powerSaveMode",power.isPowerSaveMode()).put("standbyStatus",bucket.status()).put("standbyBucket",bucket.payload().trim()).put("idleStatus",device.status()).put("idleState",device.payload().trim()).toString());
        }
        String command=switch(op){
            case "doze_allow" -> "/system/bin/dumpsys deviceidle whitelist +"+pkg;
            case "doze_remove" -> "/system/bin/dumpsys deviceidle whitelist -"+pkg;
            case "standby_active" -> "/system/bin/am set-standby-bucket --user current "+pkg+" active";
            default -> throw new IllegalArgumentException();
        };
        return root(command);
    }
    private static Result media(Context context,String op,String pkg)throws Exception{
        var component=new ComponentName(context,HostNotificationListener.class);
        if(!context.getSystemService(NotificationManager.class).isNotificationListenerAccessGranted(component))return new Result("DENIED","");
        var manager=context.getSystemService(android.media.session.MediaSessionManager.class);
        var sessions=manager.getActiveSessions(component);
        JSONArray rows=new JSONArray();
        for(var controller:sessions){
            if(op.equals("media_sessions")){
                if(rows.length()>=64)break;
                var meta=controller.getMetadata();var state=controller.getPlaybackState();
                String title=meta==null?"":meta.getString(android.media.MediaMetadata.METADATA_KEY_TITLE);
                rows.put(new JSONObject().put("package",controller.getPackageName()).put("title",title==null?"":title.substring(0,Math.min(256,title.length())))
                    .put("state",state==null?-1:state.getState()).put("position",state==null?-1:state.getPosition())
                    .put("duration",meta==null?-1:meta.getLong(android.media.MediaMetadata.METADATA_KEY_DURATION)));
            }else if(controller.getPackageName().equals(pkg)){
                var transport=controller.getTransportControls();var state=controller.getPlaybackState();
                long supported=state==null?0:state.getActions();
                long required=switch(op){
                    case "media_play" -> android.media.session.PlaybackState.ACTION_PLAY;
                    case "media_pause" -> android.media.session.PlaybackState.ACTION_PAUSE;
                    case "media_next" -> android.media.session.PlaybackState.ACTION_SKIP_TO_NEXT;
                    case "media_previous" -> android.media.session.PlaybackState.ACTION_SKIP_TO_PREVIOUS;
                    default -> 0;
                };
                if((required&supported)==0)return new Result("NOT_SUPPORTED","");
                switch(op){case "media_play" -> transport.play();case "media_pause" -> transport.pause();
                    case "media_next" -> transport.skipToNext();case "media_previous" -> transport.skipToPrevious();}
                return new Result("COMMAND_SENT","");
            }
        }
        return op.equals("media_sessions")?new Result("COMPLETED",rows.toString()):new Result("NO_SESSION","");
    }
    private static Result share(Context context,String kind)throws Exception{
        var pm=context.getPackageManager();
        Intent intent=switch(kind){
            case "" ,"share" -> new Intent(Intent.ACTION_SEND).setType("text/plain");
            case "share_image" -> new Intent(Intent.ACTION_SEND).setType("image/*");
            case "multi_share" -> new Intent(Intent.ACTION_SEND_MULTIPLE).setType("*/*");
            case "open_image" -> new Intent(Intent.ACTION_VIEW).setDataAndType(Uri.parse("content://com.yagay.ysuite.placeholder/image"),"image/*");
            case "text_selection" -> new Intent(Intent.ACTION_PROCESS_TEXT).setType("text/plain");
            default -> throw new IllegalArgumentException("unknown entry type");
        };
        var entries=pm.queryIntentActivities(intent,PackageManager.MATCH_DEFAULT_ONLY|PackageManager.MATCH_DISABLED_COMPONENTS);
        StringBuilder out=new StringBuilder();
        for(var item:entries){
            if(item.activityInfo==null||!item.activityInfo.exported)continue;
            out.append(item.activityInfo.packageName).append("/").append(item.activityInfo.name).append("\n");
            if(out.length()>32000)break;
        }
        return new Result("COMPLETED",out.toString());
    }
    private static Result files(String target)throws Exception{
        if(!Environment.isExternalStorageManager())return new Result("DENIED","");
        File base=Environment.getExternalStorageDirectory().getCanonicalFile();
        File dir=new File(base,target).getCanonicalFile();
        if(!dir.equals(base)&&!dir.getPath().startsWith(base.getPath()+File.separator))return new Result("DENIED","");
        File[] list=dir.listFiles();if(list==null)return new Result("UNAVAILABLE","");
        Arrays.sort(list,Comparator.comparing((File f)->!f.isDirectory()).thenComparing(File::getName,String.CASE_INSENSITIVE_ORDER));
        JSONArray data=new JSONArray();
        for(int i=0;i<Math.min(200,list.length);i++){
            File f=list[i];File real=f.getCanonicalFile();
            if(!real.getPath().startsWith(base.getPath()+File.separator))continue;
            data.put(new JSONObject().put("name",f.getName()).put("directory",f.isDirectory()).put("size",f.length()));
        }
        return new Result("COMPLETED",data.toString());
    }
    private static Result download(Context context,PluginCatalog.Entry plugin,String target)throws Exception{
        Uri uri=Uri.parse(target);
        if(!Set.of("http","https").contains(uri.getScheme())||uri.getHost()==null||uri.getEncodedUserInfo()!=null)return new Result("INVALID_URL","");
        String name=uri.getLastPathSegment();if(name==null||name.isBlank())name="download";
        name=name.replaceAll("[^A-Za-z0-9._-]","_");if(name.length()>80)name=name.substring(0,80);
        if(name.equals(".")||name.equals(".."))name="download";
        String unique=System.currentTimeMillis()+"-"+name;
        DownloadManager manager=context.getSystemService(DownloadManager.class);
        long id=manager.enqueue(new DownloadManager.Request(uri).setTitle(name)
            .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS,unique)
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED));
        downloadPrefs(context,plugin).edit().putString(Long.toString(id),target).apply();
        return new Result("COMPLETED",Long.toString(id));
    }
    private static Result downloads(Context context,PluginCatalog.Entry plugin)throws Exception{
        DownloadManager manager=context.getSystemService(DownloadManager.class);
        JSONArray items=new JSONArray();
        try(android.database.Cursor c=manager.query(new DownloadManager.Query())){
            if(c!=null)while(c.moveToNext()&&items.length()<100){
                long id=c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_ID));
                if(!downloadPrefs(context,plugin).contains(Long.toString(id)))continue;
                items.put(new JSONObject().put("id",id)
                    .put("title",c.getString(c.getColumnIndexOrThrow(DownloadManager.COLUMN_TITLE)))
                    .put("status",c.getInt(c.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS)))
                    .put("bytes",c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR)))
                    .put("total",c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES))));
            }
        }
        return new Result("COMPLETED",items.toString());
    }
    private static SharedPreferences downloadPrefs(Context context,PluginCatalog.Entry plugin){
        return context.getSharedPreferences("download_"+plugin.id()+"_"+plugin.pkg()+"_"+plugin.epoch(),Context.MODE_PRIVATE);
    }
    private static Result modifyDownload(Context context,PluginCatalog.Entry plugin,String op,String target)throws Exception{
        if(!target.matches("[0-9]{1,19}"))return new Result("INVALID_ID","");
        long id=Long.parseLong(target);var prefs=downloadPrefs(context,plugin);String url=prefs.getString(target,null);
        if(url==null)return new Result("NOT_OWNED","");
        DownloadManager manager=context.getSystemService(DownloadManager.class);
        if("cancel_download".equals(op)){
            manager.remove(id);prefs.edit().remove(target).apply();return new Result("COMPLETED","");
        }
        try(android.database.Cursor c=manager.query(new DownloadManager.Query().setFilterById(id))){
            if(c==null||!c.moveToFirst()||c.getInt(c.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS))!=DownloadManager.STATUS_FAILED)
                return new Result("NOT_FAILED","");
        }
        return download(context,plugin,url);
    }
}
