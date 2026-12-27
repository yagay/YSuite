package com.yagay.YTaskManager;
import android.content.Context;
import android.view.View;
import android.widget.*;
import com.yagay.ysuite.pluginsdk.*;
import org.json.*;
import android.app.ActivityManager;
import com.yagay.YTaskManager.model.ProcessSort;
public final class PluginService extends HostedPluginService {
    @Override protected Page createPage(Context context) {
        PluginForm f=new PluginForm(context);

        f.title("YTaskManager · 进程管理");
        TextView summary=f.text("");Runnable memory=()->{ActivityManager.MemoryInfo info=new ActivityManager.MemoryInfo();context.getSystemService(ActivityManager.class).getMemoryInfo(info);
            summary.setText("内存 "+(info.totalMem-info.availMem)/1048576+" / "+info.totalMem/1048576+" MB · CPU 核心 "+Runtime.getRuntime().availableProcessors());};memory.run();
        f.button("刷新系统信息",memory);
        UidSamples uidSamples=new UidSamples();int[] cursor={0};boolean[] more={false};
        CpuSamples cpu=new CpuSamples(),allCpu=new CpuSamples();SystemSamples metrics=new SystemSamples();TextView output=f.text("");f.button("通过 Root 刷新进程（第一页）",()->{cursor[0]=0;more[0]=false;requestData("page","process_page","0");});
        f.button("下一页进程",()->{if(more[0])requestData("page","process_page",Integer.toString(cursor[0]));else output.setText("没有更多进程，请刷新第一页");});
        f.button("读取应用 UID 网络计数器",()->requestData("uid","uid_network",""));
        f.button("读取 CPU / 内存 / 网络计数器",()->requestData("metrics","system_metrics",""));
        EditText pids=f.input("PID（最多32个，逗号分隔）","");
        f.button("采样进程 CPU（间隔再次采样）",()->requestData("cpu","process_ticks",f.t(pids)));
        f.button("读取 GPU 驱动计数器",()->requestData("gpu","gpu_metrics",""));
        java.util.function.BiConsumer<String,String> watch=(kind,arg)->{try{requestData("watch","watch_start",new JSONObject().put("kind",kind).put("argument",arg).put("interval",3).toString());}catch(Exception e){output.setText("参数无效");}};
        f.button("自动采样进程并按 CPU 排序（最多512）",()->watch.accept("process_ticks_all",""));
        f.button("自动采样选定进程",()->watch.accept("process_ticks",f.t(pids)));
        f.button("自动刷新系统 CPU / 内存 / 每接口网速",()->watch.accept("system_metrics",""));
        f.button("自动刷新 GPU 使用率",()->watch.accept("gpu_metrics",""));
        f.button("自动刷新应用 UID 网络速度",()->watch.accept("uid_network",""));
        f.button("停止自动刷新",()->requestData("watch_stop","watch_stop",""));
        EditText pkg=f.input("需停止的应用包名","");
        f.button("授权 Suite Shizuku",()->requestCapability("shizuku","SHIZUKU"));
        f.button("Shizuku 刷新进程",()->requestData("process_shizuku","shizuku_processes",""));
        f.button("Shizuku 停止应用",()->requestData("stop_shizuku","shizuku_force_stop",f.t(pkg)));
        f.button("停止应用",()->requestForceStop("stop",f.t(pkg)));
        return new Page(){public View view(){return f.view();}public void capabilityResult(String r,String c,String s){output.setText(c+" · "+s);}public void dataResult(String r,String op,String s,String payload){if("watch_start".equals(op)&&"SAMPLE".equals(s)){
                try{JSONObject sample=new JSONObject(payload);String kind=sample.getString("kind"),data=sample.getString("data");long at=sample.getLong("elapsed");
                    output.setText(switch(kind){case "process_ticks"->cpu.sample(data,at);case "process_ticks_all"->allCpu.compact(data,at);case "system_metrics"->metrics.sample(data,at);case "gpu_metrics"->SystemSamples.gpu(data);case "uid_network"->uidSamples.sample(data,at);default->"未知采样";});
                }catch(Exception e){output.setText("采样解析失败");}return;
            }
            String result=payload;if("COMPLETED".equals(s)){
                if("process_ticks".equals(op))result=cpu.sample(payload,android.os.SystemClock.elapsedRealtime());
                else if("system_metrics".equals(op))result=metrics.sample(payload,android.os.SystemClock.elapsedRealtime());
                else if("gpu_metrics".equals(op))result=SystemSamples.gpu(payload);
                else if("uid_network".equals(op))result=uidSamples.sample(payload,android.os.SystemClock.elapsedRealtime());
                else if("process_page".equals(op)){StringBuilder rows=new StringBuilder();more[0]=false;int prior=cursor[0];
                    for(String line:payload.split("\\R")){if(line.equals("MORE")){more[0]=true;continue;}String[] parts=line.split("\\|",3);if(parts.length!=3)continue;try{int id=Integer.parseInt(parts[0]);if(id<=prior)continue;cursor[0]=Math.max(cursor[0],id);rows.append(id).append(" · ").append(parts[1]).append(" · ").append(parts[2]).append('\n');}catch(NumberFormatException ignored){}}
                    result=rows+(more[0]?"\n还有下一页":"\n已到末页（实时列表，进程可能变化）");}
            }output.setText(s+"\n"+result);}};
    }
}
