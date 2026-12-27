package com.yagay.ydownload;
import android.content.Context;
import android.view.View;
import android.widget.*;
import com.yagay.ysuite.pluginsdk.*;
import org.json.*;
import com.yagay.ysuite.feature.ydownload.api.YDownloadRetryPolicy;
public final class PluginService extends HostedPluginService {
    @Override protected Page createPage(Context context) {
        PluginForm f=new PluginForm(context);

        f.title("YDownload · 下载管理");
        EditText url=f.input("https://…","");
        TextView status=f.text("");
        f.button("提交系统下载",()->requestData("enqueue","enqueue_download",f.t(url)));
        EditText id=f.input("任务 ID","");
        EditText threads=f.input("分段数量（1–8）","4");
        EditText delay=f.input("延迟启动（分钟，0立即）","0");
        var downloadPrefs=getSharedPreferences("download_options",MODE_PRIVATE);
        f.toggle("分段不可用时允许单流下载（中断需重新下载）",downloadPrefs.getBoolean("fallback",false),v->downloadPrefs.edit().putBoolean("fallback",v).apply());
        for(String key:new String[]{"wifiOnly","unmetered","charging","autoRetry"}){String title=switch(key){case "wifiOnly"->"仅 Wi-Fi（检查活动网络）";case "unmetered"->"仅非计费网络";case "charging"->"仅充电时调度";default->"自动重试";};f.toggle(title,downloadPrefs.getBoolean(key,key.equals("autoRetry")),v->downloadPrefs.edit().putBoolean(key,v).apply());}
        EditText retries=f.input("最大自动重试次数（0–10）","2");
        EditText digest=f.input("预期 SHA-256（可选；镜像必填）","");
        EditText mirrors=f.input("备用 HTTPS 镜像（最多3个，每行一个）","");mirrors.setSingleLine(false);
        EditText auth=f.input("授权头（可选：Bearer / Basic）","");auth.setInputType(android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);
        f.button("提交私有分段下载",()->{
            try{long minutes=Long.parseLong(f.t(delay));if(minutes<0||minutes>525600L)throw new IllegalArgumentException();
                int maxRetries=Integer.parseInt(f.t(retries));if(maxRetries<0||maxRetries>10)throw new IllegalArgumentException();
                int n=Integer.parseInt(f.t(threads));if(n<1||n>8)throw new IllegalArgumentException();
                JSONArray sources=new JSONArray();for(String line:f.t(mirrors).split("\\R"))if(!line.isBlank())sources.put(line.trim());
                requestData("range","range_enqueue",new JSONObject().put("url",f.t(url)).put("threads",n).put("when",minutes==0?0:System.currentTimeMillis()+minutes*60000L)
                    .put("wifiOnly",downloadPrefs.getBoolean("wifiOnly",false)).put("unmetered",downloadPrefs.getBoolean("unmetered",false)).put("charging",downloadPrefs.getBoolean("charging",false)).put("autoRetry",downloadPrefs.getBoolean("autoRetry",true)).put("maxRetries",maxRetries).put("fallback",downloadPrefs.getBoolean("fallback",false)).put("sha256",f.t(digest)).put("mirrors",sources).put("authorization",f.t(auth)).toString());auth.setText("");
            }catch(Exception e){status.setText("参数无效");}
        });
        f.button("分段任务列表",()->requestData("range_list","range_list",""));
        f.button("暂停分段任务",()->requestData("range_pause","range_pause",f.t(id)));
        f.button("恢复 / 重试分段任务",()->requestData("range_resume","range_resume",f.t(id)));
        f.button("移除分段任务记录",()->requestData("range_remove","range_remove",f.t(id)));

        f.button("取消下载",()->requestData("cancel","cancel_download",f.t(id)));
        f.button("重试失败任务",()->requestData("retry","retry_download",f.t(id)));
        EditText hookTarget=f.input("下载策略目标应用包名","");
        android.content.SharedPreferences settings=getSharedPreferences("patch_settings",MODE_PRIVATE);
        String[] options={"enabled","allowMetered","allowRoaming","requireCharging","requireDeviceIdle","forceCompletionNotification"};
        for(String option:options)f.toggle(option,settings.getBoolean(option,java.util.Set.of("enabled","allowMetered","allowRoaming").contains(option)),on->settings.edit().putBoolean(option,on).apply());
        f.button("应用系统 DownloadManager 请求策略",()->{
            try{JSONObject config=new JSONObject();for(String option:options)config.put(option,settings.getBoolean(option,java.util.Set.of("enabled","allowMetered","allowRoaming").contains(option)));
                requestData("hook","apply_hook_config",new JSONObject().put("target",f.t(hookTarget)).put("config",config).toString());
            }catch(Exception e){status.setText("配置错误");}
        });
        f.button("刷新下载任务",()->requestData("list","list_downloads",""));
        return new Page(){public View view(){return f.view();}
            public void dataResult(String r,String op,String code,String payload){
                if(!code.equals("COMPLETED")){status.setText(code);return;}
                if(op.startsWith("range_")){
                    if(op.equals("range_list")){try{JSONArray rows=new JSONArray(payload);StringBuilder b=new StringBuilder();for(int i=0;i<rows.length();i++){JSONObject o=rows.getJSONObject(i);b.append(o.optString("id")).append(" · ").append(o.optString("status")).append(" · ").append(o.optLong("bytes")).append("/").append(o.optLong("total")).append("\n");}status.setText(b);}catch(Exception e){status.setText("读取任务失败");}}
                    else status.setText(code+" "+payload);return;
                }
                if(op.equals("cancel_download")){status.setText("已取消");return;}
                if(op.equals("enqueue_download")||op.equals("retry_download")){status.setText("任务 ID: "+payload);return;}
                try{
                    JSONArray arr=new JSONArray(payload);StringBuilder b=new StringBuilder();
                    for(int i=0;i<arr.length();i++){JSONObject o=arr.getJSONObject(i);int state=o.optInt("status");
                        String label=switch(state){case 1->"等待";case 2->"下载中";case 4->"暂停";case 8->"完成";case 16->"失败";default->"未知";};
                        b.append("#").append(o.optLong("id")).append(" · ").append(o.optString("title")).append(" · ").append(label).append(" · ").append(o.optLong("bytes")).append("/").append(o.optLong("total")).append("\n");
                    }
                    status.setText(b);
                }catch(Exception e){status.setText("读取任务失败");}
            }
        };
    }
}
