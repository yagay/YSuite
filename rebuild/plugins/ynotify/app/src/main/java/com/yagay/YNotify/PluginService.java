package com.yagay.YNotify;
import android.content.Context;
import android.view.View;
import android.widget.*;
import com.yagay.ysuite.pluginsdk.*;
import org.json.*;
import com.yagay.YNotify.data.CapturePolicy;
import com.yagay.YNotify.data.EventRecord;
import com.yagay.YNotify.data.EventStore;
import com.yagay.YNotify.data.NotifyDatabase;
public final class PluginService extends HostedPluginService {
    @Override protected void onSystemEvent(String type,String payload)throws Exception{
        JSONObject n=new JSONObject(payload);Context app=getApplicationContext();String pkg=n.getString("package");
        // Use the original serialized event store for both snapshots and background delivery.
        EventStore.io().submit(()->{
            if(CapturePolicy.isIgnored(app,pkg))return;
            if("notification_removed".equals(type)){
                EventStore.markRemovedBlocking(app,n.optString("key"),n.optLong("time"),n.optInt("reason"));return;
            }
            if("hook_surface".equals(type)){
                EventStore.markSurfaceBlocking(app,n.optString("key"),n.optLong("time"),n.optString("kind"));return;
            }
            EventRecord rec=record(n);
            if("toast_observed".equals(type)||"hook_ui".equals(type)){
                rec.eventType="hook_ui".equals(type)?switch(n.optString("kind")){case "snackbar"->com.yagay.YNotify.data.EventTypes.SNACKBAR;case "dialog"->com.yagay.YNotify.data.EventTypes.DIALOG;case "popup"->com.yagay.YNotify.data.EventTypes.POPUP;default->com.yagay.YNotify.data.EventTypes.TOAST;}:com.yagay.YNotify.data.EventTypes.TOAST;rec.source="hook_ui".equals(type)?"lsposed":"accessibility";rec.className=n.optString("class");
                rec.eventKey=rec.eventType+":"+pkg+":"+rec.postedAt+":"+n.optString("_deliveryId",java.util.UUID.randomUUID().toString());
                rec.notificationKey=null;
            }
            if(CapturePolicy.isRedacted(app,pkg))CapturePolicy.redact(app,rec);
            EventStore.saveBlocking(app,rec);
        }).get(8,java.util.concurrent.TimeUnit.SECONDS);
    }
    private static EventRecord record(JSONObject n){
        EventRecord rec=new EventRecord();rec.packageName=n.optString("package");rec.appLabel=rec.packageName;
        rec.title=n.optString("title");rec.text=n.optString("text");rec.fullText=n.optString("fullText",rec.text);
        rec.notificationKey=n.optString("key");rec.notificationId=n.optInt("id");rec.channelId=n.optString("channel");rec.flags=n.optInt("flags");
        rec.eventKey="notification:"+rec.notificationKey+"@"+n.optLong("time");rec.postedAt=n.optLong("time");rec.updatedAt=System.currentTimeMillis();
        rec.source="notification_listener";rec.ongoing=n.optBoolean("ongoing");rec.clearable=n.optBoolean("clearable");
        rec.category=n.optString("category");rec.progress=n.optInt("progress");rec.progressMax=n.optInt("progressMax");return rec;
    }
    @Override protected Page createPage(Context context) {
        PluginForm f=new PluginForm(context);

        f.title("YNotify · 通知历史");
        f.text("持续采集需在 Suite 插件管理页启用后台事件，并授权相应系统服务。");
        f.button("Toast 观察权限",()->requestCapability("toast","ACCESSIBILITY"));
        EditText pkg=f.input("应用包名（过滤设置）","");
        TextView status=f.text("");
        f.text("LSPosed 增强采集仅适用于明确授权的应用。SystemUI 仅采集通知展示类型和关联键。");
        var hookPrefs=getSharedPreferences("notify_hook_opts",MODE_PRIVATE);
        f.toggle("额外记录 Dialog / Popup 显示事件（不读取内容）",hookPrefs.getBoolean("dialogs",false),v->hookPrefs.edit().putBoolean("dialogs",v).apply());
        f.toggle("额外记录标准 AlertDialog 消息（不含编辑框，可能含私人信息）",hookPrefs.getBoolean("dialogMessages",false),v->hookPrefs.edit().putBoolean("dialogMessages",v).apply());
        f.button("启用目标应用 Toast / Snackbar Hook",()->{
            try{String target=f.t(pkg);requestData("hook","apply_hook_config",new JSONObject().put("target",target)
                .put("config",new JSONObject().put("enabled",true).put("observeDialogs",hookPrefs.getBoolean("dialogs",false)||hookPrefs.getBoolean("dialogMessages",false)).put("observeDialogMessages",hookPrefs.getBoolean("dialogMessages",false))).toString());}catch(Exception e){status.setText("配置无效");}
        });
        f.button("启用系统通知横幅 / 气泡观察",()->{
            try{requestData("hook","apply_hook_config",new JSONObject().put("target","com.android.systemui").put("allowSystem",true)
                .put("config",new JSONObject().put("enabled",true)).toString());}catch(Exception e){status.setText("配置无效");}
        });
        EditText toastPackages=f.input("系统 Toast 采集目标包名（逗号分隔）",hookPrefs.getString("toastPackages",""));
        f.button("启用系统 Toast 观察",()->{try{
            String selected=f.t(toastPackages);if(selected.isBlank()||selected.length()>2800)throw new IllegalArgumentException();
            hookPrefs.edit().putString("toastPackages",selected).apply();
            requestData("system_toast","apply_hook_config",new JSONObject().put("target","android").put("allowSystem",true).put("config",new JSONObject().put("enabled",true).put("eventPackages",selected)).toString());
        }catch(Exception e){status.setText("配置无效");}});
        f.button("移除系统 Toast Hook",()->{try{requestData("system_toast","apply_hook_config",new JSONObject().put("target","android").put("allowSystem",true).put("config",new JSONObject()).toString());}catch(Exception e){status.setText("配置无效");}});
        f.button("移除指定应用 Hook",()->{
            try{String target=f.t(pkg);requestData("hook","apply_hook_config",new JSONObject().put("target",target).put("allowSystem","com.android.systemui".equals(target))
                .put("config",new JSONObject()).toString());}catch(Exception e){status.setText("配置无效");}
        });
        f.button("忽略该应用",()->CapturePolicy.setIgnored(context,f.t(pkg),true));
        f.button("取消忽略",()->CapturePolicy.setIgnored(context,f.t(pkg),false));
        f.button("隐藏该应用通知内容",()->CapturePolicy.setRedacted(context,f.t(pkg),true));
        f.button("恢复内容显示",()->CapturePolicy.setRedacted(context,f.t(pkg),false));
        Runnable history=()->EventStore.io().execute(()->{
            try{StringBuilder b=new StringBuilder();for(EventRecord rec:NotifyDatabase.get(context).eventDao().latestForDiagnostics(200)){
                if(CapturePolicy.isIgnored(context,rec.packageName))continue;
                if(CapturePolicy.isRedacted(context,rec.packageName))CapturePolicy.redact(context,rec);
                b.append(rec.packageName).append(" · ").append(rec.title).append("\n").append(rec.text==null?"":rec.text).append("\n\n");
            }String text=b.toString();status.post(()->status.setText(text));}
            catch(Exception e){status.post(()->status.setText("历史读取失败"));}
        });
        f.button("查看加密通知历史",history);

        f.button("通知权限",()->requestCapability("permission","NOTIFICATION_LISTENER"));
        f.button("通过 Suite 获取当前通知",()->requestData("snapshot","list_notifications",""));
        return new Page(){public View view(){return f.view();}
            public void capabilityResult(String r,String c,String s){status.setText(c+" · "+s);}
            public void dataResult(String r,String o,String code,String payload){
                if(!"list_notifications".equals(o)){status.setText(code);return;}
                if(!code.equals("COMPLETED")){status.setText(code);return;}
                try{JSONArray a=new JSONArray(payload);StringBuilder b=new StringBuilder();
                    for(int i=0;i<a.length();i++){JSONObject n=a.getJSONObject(i);String p=n.getString("package");if(CapturePolicy.isIgnored(context,p))continue;
                        EventRecord rec=record(n);
                        if(CapturePolicy.isRedacted(context,p))CapturePolicy.redact(context,rec);
                        EventStore.save(context,rec);
                        b.append(p).append(" · ").append(rec.title).append("\n").append(rec.text==null?"":rec.text).append("\n\n");
                    }status.setText(b);
                }catch(Exception e){status.setText("通知数据错误");}
            }
        };
    }
}
