package com.yagay.ypower;
import android.content.Context;
import android.view.View;
import android.widget.*;
import com.yagay.ysuite.pluginsdk.*;
import org.json.*;
import com.yagay.ypower.diag.LogEventParser;
import java.util.*;
public final class PluginService extends HostedPluginService {
    @Override protected Page createPage(Context context) {
        PluginForm f=new PluginForm(context);

        f.title("YPower · 检测日志分析");
        EditText pkg=f.input("目标应用包名","");EditText input=f.input("粘贴 YPowerTrace 日志","");input.setMinLines(4);
        TextView status=f.text("");
        Runnable parse=()->{StringBuilder b=new StringBuilder();var list=LogEventParser.parse(Arrays.asList(input.getText().toString().split("\n")),f.t(pkg),"",0,0);
            for(var e:list)b.append(e.ruleId).append(" · ").append(e.hitState).append(" · ").append(e.result).append("\n");
            status.setText(list.size()+" 条记录\n"+b);};
        f.button("分析检测记录",parse);
        var tracePrefs=getSharedPreferences("trace_categories",MODE_PRIVATE);
        String[] categories={"traceDebugger","traceFiles","traceProperties","tracePackages","traceCommands","tracePermissions","traceSecurity","traceExceptions"};
        for(String cat:categories)f.toggle(cat,tracePrefs.getBoolean(cat,cat.equals("traceDebugger")),v->tracePrefs.edit().putBoolean(cat,v).apply());
        f.button("应用选定检测追踪",()->{
            try{JSONObject cfg=new JSONObject();for(String cat:categories)cfg.put(cat,tracePrefs.getBoolean(cat,cat.equals("traceDebugger")));requestData("trace","apply_hook_config",new JSONObject().put("target",f.t(pkg)).put("config",cfg).toString());}
            catch(Exception e){status.setText("配置错误");}
        });
        f.button("停止目标应用追踪",()->{
            try{requestData("trace","apply_hook_config",new JSONObject().put("target",f.t(pkg)).put("config",new JSONObject()).toString());}
            catch(Exception e){status.setText("配置错误");}
        });
        f.button("读取实际 Doze / 省电 / 待机桶状态",()->requestData("power","power_state",f.t(pkg)));
        f.button("Doze 加入白名单",()->requestData("doze","doze_allow",f.t(pkg)));
        f.button("Doze 移除白名单",()->requestData("doze","doze_remove",f.t(pkg)));
        f.button("设置应用待机状态为 Active",()->requestData("standby","standby_active",f.t(pkg)));
        f.button("通过 Suite 读取近期日志",()->requestData("logcat","read_logcat",""));
        return new Page(){public View view(){return f.view();}public void dataResult(String r,String op,String s,String payload){if(s.equals("COMPLETED")&&op.equals("read_logcat")){input.setText(payload);parse.run();}else status.setText(s+" "+payload);}};
    }
}
