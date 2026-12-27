package com.yagay.YMiniGuard;
import android.content.Context;
import android.view.View;
import android.widget.*;
import com.yagay.ysuite.pluginsdk.*;
import org.json.*;
import android.content.SharedPreferences;
import java.util.*;
public final class PluginService extends HostedPluginService {
    @Override protected Page createPage(Context context) {
        PluginForm f=new PluginForm(context);

        f.title("YMiniGuard · 保活配置");
        SharedPreferences prefs=getSharedPreferences(ConfigKeys.LOCAL_PREFS,MODE_PRIVATE);
        for(String key:new String[]{ConfigKeys.MASTER_ENABLED,ConfigKeys.ENGINE_AUTO_RELOAD,ConfigKeys.MEDIA_BRIDGE_ENABLED}){
            f.toggle(key,prefs.getBoolean(key,ConfigKeys.defaultBoolean(key)),v->prefs.edit().putBoolean(key,v).apply());
        }
        for(String key:new String[]{ConfigKeys.FOREGROUND_PACKAGES,ConfigKeys.BACKGROUND_PLAYBACK_PACKAGES,ConfigKeys.FORCE_SUPPORT_PACKAGES}){
            EditText e=f.input(key,String.join("\n",prefs.getStringSet(key,Set.of())));
            f.button("保存 "+key,()->{HashSet<String> values=new HashSet<>();for(String p:e.getText().toString().split("[\\s,]+"))if(p.matches("[a-zA-Z][a-zA-Z0-9_]*(\\.[a-zA-Z][a-zA-Z0-9_]*)+"))values.add(p);prefs.edit().putStringSet(key,values).apply();});
        }
        TextView status=f.text("配置独立存储；可启用实验性 OPlus STOP 保护。通用进程优先级、强制前台判定及广泛杀进程拦截尚未迁移。");
        f.button("通知监听权限",()->requestCapability("media_permission","NOTIFICATION_LISTENER"));
        f.button("查看当前媒体会话",()->requestData("sessions","media_sessions",""));
        EditText mediaPackage=f.input("媒体应用包名","");
        f.button("启用系统媒体卡片（仅真实会话）",()->requestData("mirror","media_mirror_start",f.t(mediaPackage)));
        f.button("启用媒体卡片及实验性真实 UID 音频回退（Root）",()->requestData("mirror","media_mirror_audio_start",f.t(mediaPackage)));
        f.button("查看媒体卡片状态",()->requestData("mirror","media_mirror_status",""));
        f.button("关闭 Suite 媒体卡片",()->requestData("mirror","media_mirror_stop",""));
        f.button("播放",()->requestData("play","media_play",f.t(mediaPackage)));
        f.button("暂停",()->requestData("pause","media_pause",f.t(mediaPackage)));
        f.button("上一项",()->requestData("previous","media_previous",f.t(mediaPackage)));
        f.button("下一项",()->requestData("next","media_next",f.t(mediaPackage)));
        f.toggle("实验：锁屏保留 PAUSE（默认关闭）",prefs.getBoolean("preserveLockPause",false),v->prefs.edit().putBoolean("preserveLockPause",v).apply());
        f.toggle("实验：后台隐藏保留 PAUSE（默认关闭）",prefs.getBoolean("preserveBackgroundPause",false),v->prefs.edit().putBoolean("preserveBackgroundPause",v).apply());
        f.toggle("实验：已保护任务从最近任务移除时保留服务（默认关闭）",prefs.getBoolean("preserveTaskServices",false),v->prefs.edit().putBoolean("preserveTaskServices",v).apply());
        f.button("应用后台播放保护配置（系统作用域）",()->{
            try{String packages=String.join(",",prefs.getStringSet(ConfigKeys.BACKGROUND_PLAYBACK_PACKAGES,Set.of()));
                if(packages.isBlank()||packages.length()>2800){status.setText("请先保存有效的后台播放包名");return;}
                requestData("guard","apply_hook_config",new JSONObject().put("target","android").put("allowSystem",true)
                    .put("config",new JSONObject().put("enabled",prefs.getBoolean(ConfigKeys.MASTER_ENABLED,ConfigKeys.defaultBoolean(ConfigKeys.MASTER_ENABLED))).put("packages",packages).put("preserveLockPause",prefs.getBoolean("preserveLockPause",false)).put("preserveBackgroundPause",prefs.getBoolean("preserveBackgroundPause",false)).put("preserveTaskServices",prefs.getBoolean("preserveTaskServices",false))).toString());
            }catch(Exception e){status.setText("配置无效");}
        });
        f.button("撤销系统 STOP 保护",()->{try{requestData("guard","apply_hook_config",new JSONObject().put("target","android").put("allowSystem",true)
            .put("config",new JSONObject()).toString());}catch(Exception e){status.setText("配置无效");}});
        f.button("检查 LSPosed",()->requestCapability("hook","LSPOSED"));
        return new Page(){public View view(){return f.view();} public void capabilityResult(String r,String c,String s){status.setText(c+" · "+s);}
            public void dataResult(String r,String op,String code,String payload){status.setText(code+"\n"+payload);}};
    }
}
