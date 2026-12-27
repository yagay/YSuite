package com.yagay.ydiag;
import android.content.Context;
import android.view.View;
import android.widget.*;
import com.yagay.ysuite.pluginsdk.*;
import org.json.*;
import com.yagay.ydiag.service.LogParser;
import com.yagay.ydiag.service.ParsedLog;
public final class PluginService extends HostedPluginService {
    @Override protected Page createPage(Context context) {
        PluginForm f=new PluginForm(context);

        f.title("YDiag · 日志分析");
        EditText input=f.input("粘贴 logcat 日志","");input.setMinLines(4);
        TextView output=f.text("");
        Runnable analyze=()->{
            StringBuilder out=new StringBuilder();
            for(String line:input.getText().toString().split("\n",201)){
                ParsedLog parsed=LogParser.INSTANCE.parse(line);
                var event=LogParser.INSTANCE.event(parsed,null,null);
                out.append(event.getSeverity()).append(" · ").append(event.getCategory()).append(" · ").append(event.getTitle()).append("\n");
            }
            output.setText(out);
        };
        f.button("分析日志",analyze);
        EditText target=f.input("诊断目标应用包名","");
        String[] choices={"lifecycle","intent","webview","network","file_io","hook_health"};
        var prefs=getSharedPreferences("hook_choices",MODE_PRIVATE);
        for(String option:choices)f.toggle(option,prefs.getBoolean(option,false),on->prefs.edit().putBoolean(option,on).apply());
        f.button("应用诊断 Hook",()->{
            try{JSONObject config=new JSONObject();for(String option:choices)config.put(option,prefs.getBoolean(option,false));
                requestData("hook","apply_hook_config",new JSONObject().put("target",f.t(target)).put("config",config).toString());
            }catch(Exception e){output.setText("配置错误");}
        });
        f.button("停止诊断 Hook",()->{
            try{requestData("hook","apply_hook_config",new JSONObject().put("target",f.t(target)).put("config",new JSONObject()).toString());}
            catch(Exception e){output.setText("配置错误");}
        });
        final com.yagay.ydiag.data.LiveCapture[] live={null};
        Runnable stop=()->{if(live[0]!=null){live[0].finish();live[0]=null;}};
        f.button("连续采样设备日志（含所有应用，最长10分钟）",()->{
            if(live[0]!=null){output.setText("采样已启动");return;}
            try {live[0]=new com.yagay.ydiag.data.LiveCapture(context,"");requestData("capture","watch_start",new JSONObject().put("kind","read_logcat").put("interval",3).toString());}
            catch(Exception e){stop.run();output.setText("配置无效");}
        });
        f.button("标记当前问题",()->{if(live[0]!=null)live[0].mark();});
        f.button("停止并结束采样",()->{requestData("capture_stop","watch_stop","");stop.run();});
        f.title("后台实时诊断（Suite 前台服务）");
        f.text("关闭此页面后继续采集，通知栏可停止。最长15分钟或4 MiB，日志只在 Suite 私有缓存内短期保留。");
        f.button("授权通知",()->requestCapability("capture_notification","NOTIFICATIONS"));
        f.button("录制15秒 Perfetto 系统追踪",()->requestData("background","perfetto_capture_start",""));
        f.button("开启后台实时采集",()->requestData("background","log_capture_start",""));
        f.button("查询后台采集状态",()->requestData("background","log_capture_status",""));
        f.button("标记后台采集问题",()->requestData("background","log_capture_mark",""));
        f.button("停止后台采集",()->requestData("background","log_capture_stop",""));
        f.button("将已结束日志或追踪导入诊断会话",()->requestData("background","log_capture_import",""));
        f.button("清理 Suite 中的后台采集文件",()->requestData("background","log_capture_clear",""));
        f.button("导出最近已结束的会话 ZIP",()->{if(live[0]!=null){output.setText("请先停止采样");return;}requestData("export","export_document","YDiag-session.zip");});
        f.button("保存诊断会话",()->{
            String raw=input.getText().toString();
            if(raw.length()>2_000_000){output.setText("日志过大");return;}
            com.yagay.ydiag.data.SnapshotSession.save(context,raw,(ok,result)->output.post(()->output.setText(result)));
        });
        f.button("查看历史会话",()->com.yagay.ydiag.data.SnapshotSession.list(context,(ok,result)->output.post(()->output.setText(result))));
f.button("通过 Suite 读取近期日志",()->requestData("read","read_logcat",""));
        return new Page(){public View view(){return f.view();}
            public void close(){stop.run();}
            public void capabilityResult(String r,String c,String status){output.setText(c+" · "+status);}
            public void dataResult(String r,String op,String status,String payload){
                if(op.startsWith("log_capture_")||op.equals("perfetto_capture_start")){
                    if(op.equals("log_capture_import")&&status.equals("COMPLETED"))com.yagay.ydiag.data.SnapshotSession.importCapture(context,payload,(ok,result)->output.post(()->output.setText(result)));
                    else output.setText(status+" · "+payload);return;
                }
                if(op.equals("watch_start")){
                    if("SAMPLE".equals(status)&&live[0]!=null){try{live[0].sample(new JSONObject(payload).getString("data"),(ok,result)->output.post(()->output.setText(result)));}catch(Exception e){output.setText("采样解析失败");}}
                    else{stop.run();output.setText(status);}return;
                }
                if(op.equals("export_document")){if("COMPLETED".equals(status))com.yagay.ydiag.data.SessionArchive.exportLatest(context,android.net.Uri.parse(payload),(ok,result)->output.post(()->output.setText(result)));else output.setText(status);return;}

                if(status.equals("COMPLETED")&&op.equals("read_logcat")){input.setText(payload);analyze.run();}else output.setText(status);
            }
        };
    }
}
