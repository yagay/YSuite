package com.yagay.YNFC;
import android.content.Context;
import android.view.View;
import android.widget.*;
import com.yagay.ysuite.pluginsdk.*;
import org.json.*;
import android.content.SharedPreferences;
import java.util.UUID;

public final class PluginService extends HostedPluginService {
    private SharedPreferences cards(){return getSharedPreferences("cards_v1",MODE_PRIVATE);}
    @Override protected void onSystemEvent(String type,String payload)throws Exception{
        if(!"hook_status".equals(type))return;
        JSONObject event=new JSONObject(payload);String generation=event.optString("generation");
        var prefs=cards();
        if(generation.equals(prefs.getString("generation",""))&&"com.android.nfc".equals(event.optString("package"))){
            String runtime=event.optString("runtime");long epoch=event.optLong("epoch"),sequence=event.optLong("sequence"),time=event.optLong("time");
            if(!runtime.matches("[0-9a-f]{32}")||epoch<=0||sequence<=0)return;
            String previousGeneration=prefs.getString("rf_event_generation","");
            if(generation.equals(previousGeneration)){
                if(runtime.equals(prefs.getString("rf_runtime",""))&&sequence<=prefs.getLong("rf_sequence",0))return;
                if(!runtime.equals(prefs.getString("rf_runtime",""))&&time<prefs.getLong("rf_status_time",0))return;
            }
            prefs.edit().putString("rf_event_generation",generation).putString("rf_runtime",runtime).putLong("rf_epoch",epoch)
                .putLong("rf_sequence",sequence).putString("rf_status",event.optString("code")).putLong("rf_status_time",time).apply();
        }
    }
    @Override protected Page createPage(Context context) {
        PluginForm f=new PluginForm(context);
        f.title("YNFC · 卡片配置");
        SharedPreferences prefs=cards();
        EditText name=f.input("名称",""),uid=f.input("UID（4、7 或 10 字节）",""),sak=f.input("SAK",""),atqa=f.input("ATQA","");
        Spinner saved=new Spinner(context);f.body.addView(saved);
        TextView status=f.text("卡片参数只保存在插件私有文件；物理 UID 必须由外部读卡器核验。");
        final JSONArray[] list={new JSONArray()};
        Runnable render=()->{
            try{list[0]=new JSONArray(prefs.getString("cards","[]"));java.util.ArrayList<String> labels=new java.util.ArrayList<>();
                for(int i=0;i<list[0].length();i++){JSONObject card=list[0].getJSONObject(i);labels.add(card.optString("name","NFC-A")+" · "+card.optString("uid"));}
                saved.setAdapter(new ArrayAdapter<>(context,android.R.layout.simple_spinner_dropdown_item,labels));
            }catch(Exception e){status.setText("卡片记录读取失败");}
        };render.run();
        java.util.function.Supplier<CardModel> current=()->CardProfiles.checked(f.t(name),f.t(uid),f.t(sak),f.t(atqa));
        java.util.function.Consumer<CardModel> fill=card->{name.setText(card.getName());uid.setText(card.getUid());sak.setText(card.getSak());atqa.setText(card.getAtqa());};
        f.button("载入选中卡片",()->{try{int i=saved.getSelectedItemPosition();if(i>=0)fill.accept(CardProfiles.read(list[0].getJSONObject(i)));}catch(Exception e){status.setText("记录无效");}});
        f.button("新增卡片",()->{try{
            JSONArray a=new JSONArray(prefs.getString("cards","[]"));if(a.length()>=256){status.setText("卡片数量已达上限");return;}
            a.put(CardProfiles.json(current.get()));if(!prefs.edit().putString("cards",a.toString()).commit())throw new IllegalStateException();render.run();status.setText("卡片已保存");
        }catch(Exception e){status.setText("参数无效或保存失败");}});
        f.button("更新选中卡片",()->{try{int i=saved.getSelectedItemPosition();if(i<0)return;
            list[0].put(i,CardProfiles.json(current.get()));if(!prefs.edit().putString("cards",list[0].toString()).commit())throw new IllegalStateException();render.run();status.setText("已更新");
        }catch(Exception e){status.setText("更新失败");}});
        final String[] pendingDelete={null};
        f.button("删除选中卡片（需再次确认）",()->{int i=saved.getSelectedItemPosition();if(i<0)return;
            JSONObject selected=list[0].optJSONObject(i);if(selected==null)return;
            pendingDelete[0]=i+":"+selected.toString();
            status.setText("待删除："+selected.optString("name")+"。再按确认删除；不会写入 NFC 控制器。");
        });
        f.button("确认删除 / 清空待删除操作",()->{try{
            int i=saved.getSelectedItemPosition();JSONObject selected=list[0].optJSONObject(i);
            String expected=pendingDelete[0];pendingDelete[0]=null;
            if(selected==null||!java.util.Objects.equals(expected,i+":"+selected.toString())){status.setText("无有效待删除记录");return;}
            JSONArray refreshed=new JSONArray(prefs.getString("cards","[]"));
            if(!java.util.Objects.equals(selected.toString(),refreshed.getJSONObject(i).toString()))throw new IllegalStateException();
            refreshed.remove(i);if(!prefs.edit().putString("cards",refreshed.toString()).commit())throw new IllegalStateException();
            render.run();status.setText("已删除卡片记录");
        }catch(Exception e){status.setText("删除失败");}});
        f.button("导入 NFC-A JSON 配置",()->requestData("profile","select_document","application/json"));
        f.toggle("禁止轮询（Java Discovery）",prefs.getBoolean("polling_disabled",false),v->prefs.edit().putBoolean("polling_disabled",v).apply());
        f.button("应用轮询模式",()->publish(prefs,status));
        f.button("使用已验证配置等待 RF 写入（实验性 UID 模式）",()->{
            try{
                CardModel card=CardProfiles.select(context,current.get());
                prefs.edit().putBoolean("uid_enabled",true).putString("active_uid",card.getUid()).putString("generation",generation())
                    .putString("rf_status","WAITING_NATURAL_WRITE").apply();publish(prefs,status);
            }catch(Exception e){status.setText("卡片配置无效");}
        });
        f.button("停止 UID 修改（等待系统原生 RF 写入）",()->{
            prefs.edit().putBoolean("uid_enabled",false).putString("generation",generation()).putString("rf_status","WAITING_ORIGINAL_WRITE").apply();
            publish(prefs,status);
        });
        f.button("撤销全部 Hook",()->{
            try{prefs.edit().putBoolean("polling_disabled",false).putBoolean("uid_enabled",false).putString("generation",generation()).putString("rf_status","DETACH_REQUESTED").apply();
                requestData("hook","apply_hook_config",new JSONObject().put("target","com.android.nfc").put("allowSystem",true).put("config",new JSONObject()).toString());
            }catch(Exception e){status.setText("配置错误");}
        });
        f.button("检查 NFC 作用域及配置下发",()->requestData("hook","hook_config_status","com.android.nfc"));
        f.button("刷新 Hook 状态",()->status.setText(prefs.getString("rf_status","NO_RUNTIME_EVIDENCE")+" · 控制器 epoch "+prefs.getLong("rf_epoch",0)+" · 仅代表 Java/原生调用证据，不代表外部读卡结果。"));
        f.button("读取附近 NFC 标签",()->requestData("read","read_nfc_tag",""));
        f.button("诊断 NFC HAL 最近记录（只读，不验证物理 UID）",()->requestData("hal","read_logcat",""));
        f.button("检查 NFC",()->requestCapability("nfc","NFC"));
        return new Page(){public View view(){return f.view();}public void capabilityResult(String r,String c,String s){status.setText(c+" · "+s);}
            public void dataResult(String r,String op,String code,String payload){
                if("hook".equals(r)){status.setText(code+" · 等待真实运行时事件（需在 Suite 启用后台事件）");return;}
                if(!"COMPLETED".equals(code)){status.setText(code);return;}
                try{
                    if("hal".equals(r)){
                        status.setText(NciHalTrace.INSTANCE.summarize(payload,prefs.getLong("rf_status_time",0L))+"\n仅日志证据；不能证明物理 UID 或控制器当前状态。");return;
                    }
                    if("profile".equals(r)){try(var input=context.getContentResolver().openInputStream(android.net.Uri.parse(payload))){if(input==null)throw new java.io.IOException();fill.accept(CardProfiles.read(input));status.setText("配置已导入，请确认后保存");}return;}
                    JSONObject tag=new JSONObject(payload);uid.setText(tag.optString("uid"));sak.setText(tag.optString("sak"));atqa.setText(tag.optString("atqa"));status.setText(tag.optString("technologies"));
                }catch(Exception e){status.setText("读取失败");}
            }};
    }
    private static String generation(){return UUID.randomUUID().toString().replace("-","");}
    private void publish(SharedPreferences prefs,TextView status){
        try{
            String gen=prefs.getString("generation","");if(gen.isBlank()){gen=generation();prefs.edit().putString("generation",gen).apply();}
            JSONObject config=new JSONObject().put("polling_disabled",prefs.getBoolean("polling_disabled",false))
                .put("uid_enabled",prefs.getBoolean("uid_enabled",false)).put("uid",prefs.getString("active_uid","")).put("generation",gen);
            requestData("hook","apply_hook_config",new JSONObject().put("target","com.android.nfc").put("allowSystem",true).put("config",config).toString());
        }catch(Exception e){status.setText("配置错误");}
    }
}
