package com.yagay.YEntryCleaner;
import android.content.Context;
import android.view.View;
import android.widget.*;
import com.yagay.ysuite.pluginsdk.*;
import org.json.*;
import com.yagay.YEntryCleaner.domain.FilterPolicy;
import com.yagay.YEntryCleaner.domain.ComponentStatePolicy;
public final class PluginService extends HostedPluginService {
    @Override protected Page createPage(Context context) {
        PluginForm f=new PluginForm(context);

        f.title("YEntryCleaner · 组件管理");
        EditText pkg=f.input("应用包名","");EditText cls=f.input("完整组件类名","");
        TextView output=f.text("");
        Runnable disable=()->{String p=f.t(pkg),c=f.t(cls);
            if(!ComponentStatePolicy.valid(p,c,0)){output.setText("无效组件");return;}
            requestData("disable","disable_component",p+"/"+c);};
        f.button("禁用指定组件",disable);
        f.button("启用指定组件",()->{String p=f.t(pkg),c=f.t(cls);if(!ComponentStatePolicy.valid(p,c,0)){output.setText("无效组件");return;}requestData("enable","enable_component",p+"/"+c);});
        f.button("查看本插件已管理的组件及原状态",()->requestData("ledger","component_ledger",""));
        f.button("恢复指定组件原状态",()->requestData("restore","component_restore",f.t(pkg)+"/"+f.t(cls)));
        f.button("重新应用指定组件记录状态",()->requestData("reapply","component_reapply",f.t(pkg)+"/"+f.t(cls)));
        f.text("Root 修改为系统持久状态；停用或卸载前请恢复组件。不会自动覆盖其他应用所做的状态修改。");
        f.button("文本分享组件",()->requestData("share","query_share","share"));
        f.button("图片分享组件",()->requestData("image","query_share","share_image"));
        f.button("多文件分享组件",()->requestData("multi","query_share","multi_share"));
        f.button("图片打开方式",()->requestData("open","query_share","open_image"));
        f.button("文本选择处理",()->requestData("text","query_share","text_selection"));
        var prefs=context.getSharedPreferences("resolver_rules",Context.MODE_PRIVATE);
        EditText target=f.input("Hook 目标包名",prefs.getString("target","com.android.intentresolver"));
        EditText mode=f.input("模式：SHOW_ALL / HIDE_SELECTED / SHOW_SELECTED",prefs.getString("mode","SHOW_ALL"));
        f.text("规则类型：SHARE、SHARE_MULTIPLE、OPEN、BROWSER、PROCESS_TEXT、DEEP_LINK、TILE、SHORTCUT、WIDGET、DIRECT_SHARE；发现过滤只在指定调用方生效。");
        EditText rules=f.input("每行 KIND|包名|完整类名",prefs.getString("rules",""));
        rules.setSingleLine(false);rules.setMinLines(4);
        EditText priority=f.input("优先级（每行 KIND|包名，按顺序排列）",prefs.getString("priority",""));priority.setSingleLine(false);priority.setMinLines(3);
        f.button("保存并应用动态过滤",()->{
            try{
                String t=f.t(target),m=f.t(mode),r=f.t(rules);
                if(!java.util.Set.of("SHOW_ALL","HIDE_SELECTED","SHOW_SELECTED").contains(m)||r.length()+f.t(priority).length()>2800){output.setText("模式或规则长度无效");return;}
                prefs.edit().putString("target",t).putString("mode",m).putString("rules",r).putString("priority",f.t(priority)).apply();
                requestData("resolver","apply_hook_config",new JSONObject().put("target",t).put("allowSystem",java.util.Set.of("com.android.intentresolver","com.android.systemui").contains(t))
                    .put("config",new JSONObject().put("mode",m).put("rules",r).put("priority",f.t(priority))).toString());
            }catch(Exception e){output.setText("配置无效");}
        });
        f.button("移除目标动态 Hook",()->{try{String t=f.t(target);requestData("resolver","apply_hook_config",new JSONObject().put("target",t)
            .put("allowSystem",java.util.Set.of("com.android.intentresolver","com.android.systemui").contains(t)).put("config",new JSONObject()).toString());}catch(Exception e){output.setText("配置无效");}});
        f.title("系统包可见性（独立作用域）");
        f.text("只隐藏明确指定的第三方包；不会改变组件启用状态。需单独授权系统作用域。");
        EditText callers=f.input("允许过滤的调用方包名（逗号）",prefs.getString("visibility_callers",""));
        EditText hidden=f.input("要隐藏的第三方包名（逗号）",prefs.getString("visibility_hidden",""));
        f.button("应用系统可见性过滤",()->{try{
            String a=f.t(callers),b=f.t(hidden);if(a.isBlank()||b.isBlank()||a.length()+b.length()>2800)throw new IllegalArgumentException();
            prefs.edit().putString("visibility_callers",a).putString("visibility_hidden",b).apply();
            requestData("visibility","apply_hook_config",new JSONObject().put("target","android").put("allowSystem",true).put("config",new JSONObject().put("visibility",true).put("callers",a).put("hidden",b)).toString());
        }catch(Exception e){output.setText("配置无效");}});
        f.button("关闭系统可见性过滤",()->{try{requestData("visibility","apply_hook_config",new JSONObject().put("target","android").put("allowSystem",true).put("config",new JSONObject()).toString());}catch(Exception e){output.setText("配置无效");}});
        return new Page(){public View view(){return f.view();}
            public void dataResult(String r,String op,String status,String payload){output.setText(status+"\n"+payload);}
        };
    }
}
