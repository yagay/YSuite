package com.yagay.yparam;
import android.content.Context;
import android.view.View;
import android.widget.*;
import com.yagay.ysuite.pluginsdk.*;
import org.json.*;
import android.content.SharedPreferences;
import com.yagay.yparam.data.AppConfig;
import java.lang.reflect.Field;
import java.util.LinkedHashMap;
public final class PluginService extends HostedPluginService {
    @Override protected Page createPage(Context context) {
        PluginForm f=new PluginForm(context);

        f.title("YParam · 应用参数");
        SharedPreferences prefs=getSharedPreferences("app_configs",MODE_PRIVATE);
        EditText pkg=f.input("应用包名","");
        LinkedHashMap<Field,EditText> inputs=new LinkedHashMap<>();
        for(Field field:AppConfig.class.getFields()){if(java.lang.reflect.Modifier.isStatic(field.getModifiers()))continue;inputs.put(field,f.input(field.getName(),""));}
        TextView status=f.text("参数可独立保存，再通过 Suite 发布到 LSPosed；实际生效需检查目标进程。");
        Runnable load=()->{AppConfig config=AppConfig.fromJson(prefs.getString("app."+f.t(pkg),null));try{for(var entry:inputs.entrySet()){Object v=entry.getKey().get(config);entry.getValue().setText(v==null?"":v.toString());}status.setText("已读取本地参数");}catch(Exception e){status.setText("读取失败");}};
        Spinner saved=new Spinner(context);f.body.addView(saved);
        Runnable refresh=()->{java.util.ArrayList<String> names=new java.util.ArrayList<>();for(String key:prefs.getAll().keySet())if(key.startsWith("app."))names.add(key.substring(4));java.util.Collections.sort(names);saved.setAdapter(new ArrayAdapter<>(context,android.R.layout.simple_spinner_dropdown_item,names));};refresh.run();
        f.button("读取已保存应用",()->{Object item=saved.getSelectedItem();if(item!=null){pkg.setText(item.toString());load.run();}});
        f.button("读取参数",load);
        f.button("保存参数",()->{
            String target=f.t(pkg);if(!target.matches("[a-zA-Z][a-zA-Z0-9_]*(\\.[a-zA-Z][a-zA-Z0-9_]*)+")){status.setText("无效包名");return;}
            AppConfig c=new AppConfig();try{for(var entry:inputs.entrySet()){
                Field field=entry.getKey();String raw=f.t(entry.getValue());if(raw.isEmpty())continue;Class<?> t=field.getType();Object v;
                if(t==Integer.class)v=Integer.valueOf(raw);else if(t==Float.class){float n=Float.parseFloat(raw);if(!Float.isFinite(n))throw new IllegalArgumentException();v=n;}else if(t==Double.class){double n=Double.parseDouble(raw);if(!Double.isFinite(n))throw new IllegalArgumentException();v=n;}else if(t==Boolean.class){if(!raw.equals("true")&&!raw.equals("false"))throw new IllegalArgumentException();v=Boolean.valueOf(raw);}else v=raw;
                field.set(c,v);
            }
            if(c.densityDpi!=null&&(c.densityDpi<72||c.densityDpi>1000))throw new IllegalArgumentException();
            if(c.widthPixels!=null&&c.widthPixels<100||c.heightPixels!=null&&c.heightPixels<100)throw new IllegalArgumentException();
            if(c.latitude!=null&&(c.latitude< -90||c.latitude>90)||c.longitude!=null&&(c.longitude< -180||c.longitude>180))throw new IllegalArgumentException();
            if(c.locationMode!=null&&!java.util.Set.of("default","fixed","random").contains(c.locationMode))throw new IllegalArgumentException();
            if(c.locationMode!=null&&!"default".equals(c.locationMode)&&(c.latitude==null||c.longitude==null))throw new IllegalArgumentException();
            if(c.randomRadiusMeters!=null&&(c.randomRadiusMeters<0||c.randomRadiusMeters>100000)||c.fontScale!=null&&(c.fontScale<0.5f||c.fontScale>4f)||c.refreshRate!=null&&(c.refreshRate<1||c.refreshRate>360))throw new IllegalArgumentException();
            if(c.timeZoneId!=null&&!java.util.Set.of(java.util.TimeZone.getAvailableIDs()).contains(c.timeZoneId))throw new IllegalArgumentException();
            prefs.edit().putString("app."+target,c.toJson()).apply();refresh.run();status.setText("已保存 "+c.overrideCount()+" 项参数（未注入）");}catch(Exception ex){status.setText("无效参数");}
        });
        f.button("删除本地参数",()->{prefs.edit().remove("app."+f.t(pkg)).apply();load.run();refresh.run();});
        f.button("撤销目标应用的运行时参数",()->{try{requestData("clear","apply_hook_config",new JSONObject().put("target",f.t(pkg)).put("config",new JSONObject()).toString());}catch(Exception e){status.setText("配置无效");}});
        f.button("检查 LSPosed 作用域和参数下发状态",()->requestData("scope","hook_config_status",f.t(pkg)));
        f.button("通过 Suite 应用已保存参数",()->{
            try{String target=f.t(pkg);String raw=prefs.getString("app."+target,"{}");
                requestData("apply","apply_hook_config",new JSONObject().put("target",target).put("config",new JSONObject(raw)).toString());
            }catch(Exception e){status.setText("参数无效");}
        });
        return new Page(){public View view(){return f.view();}
            public void dataResult(String r,String o,String s,String payload){status.setText(s+" "+payload);}
        };
    }
}
