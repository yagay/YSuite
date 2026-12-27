package com.yagay.YFloat;
import android.content.Context;
import android.view.View;
import android.widget.*;
import com.yagay.ysuite.pluginsdk.*;
import org.json.*;

public final class PluginService extends HostedPluginService {
    @Override protected String onCapture(android.net.Uri uri)throws Exception{
        java.util.concurrent.CompletableFuture<String> result=new java.util.concurrent.CompletableFuture<>();
        LocalPaddlePort.recognize(getApplicationContext(),uri.toString(),(ok,text)->{
            if(ok)result.complete(text);else result.completeExceptionally(new IllegalStateException("Recognition failed"));
        });
        return result.get(105,java.util.concurrent.TimeUnit.SECONDS);
    }
    @Override protected Page createPage(Context context) {
        PluginForm f=new PluginForm(context);

        f.title("YFloat · 图片菜单设置");
        LinearLayout rows=new LinearLayout(context);rows.setOrientation(LinearLayout.VERTICAL);f.body.addView(rows);
        Runnable render=new Runnable(){public void run(){rows.removeAllViews();
            for(String id:ImageMenuSettings.ordered(context)){
                LinearLayout line=new LinearLayout(context);
                Switch toggle=new Switch(context);toggle.setText(ImageMenuSettings.label(context,id));toggle.setChecked(ImageMenuSettings.isVisible(context,id));
                toggle.setOnCheckedChangeListener((a,b)->ImageMenuSettings.setVisible(context,id,b));
                line.addView(toggle,new LinearLayout.LayoutParams(0,-2,1));
                Button up=new Button(context);up.setText("↑");up.setOnClickListener(v->{ImageMenuSettings.move(context,id,-1);run();});line.addView(up);
                Button down=new Button(context);down.setText("↓");down.setOnClickListener(v->{ImageMenuSettings.move(context,id,1);run();});line.addView(down);
                rows.addView(line);
            }
        }};render.run();
        EditText count=f.input("主菜单按钮数量",Integer.toString(TextMenuSettings.mainItemCount(context)));
        f.button("保存数量",()->{try{TextMenuSettings.setMainItemCount(context,Integer.parseInt(f.t(count)));count.setText(Integer.toString(TextMenuSettings.mainItemCount(context)));}catch(NumberFormatException ignored){}});
        f.button("恢复默认菜单",()->{ImageMenuSettings.reset(context);render.run();});
        f.button("悬浮窗权限",()->requestCapability("overlay","OVERLAY"));
        f.button("无障碍权限",()->requestCapability("access","ACCESSIBILITY"));
        f.title("本地 PaddleOCR");
        TextView status=f.text(LocalPaddlePort.ready(context)?"已导入本地模型":"请导入原 Paddle 检测模型、识别模型和 YAML 字典");
        f.text("在线模型由 Suite 下载，插件本地校验后整体启用。原始模型版本未固定远端提交，校验用于传输和本地完整性。");
        for(ModelCatalog.Spec model:ModelCatalog.MODELS){
            f.button("下载 "+model.title(),()->{try{
                status.setText("请求下载 "+model.title());requestData("model_"+model.key(),"asset_fetch",ModelCatalog.request(model.key()));
            }catch(Exception e){status.setText("模型请求错误");}});
            f.button("切换到已下载 "+model.title(),()->LocalPaddlePort.selectModel(context,model.key(),(ok,text)->status.post(()->status.setText(text))));
        }
        f.button("使用手动导入模型",()->LocalPaddlePort.selectManual(context,(ok,text)->status.post(()->status.setText(text))));
        f.button("导入检测模型 ONNX",()->requestData("det","select_document","*/*"));
        f.button("导入识别模型 ONNX",()->requestData("rec","select_document","*/*"));
        f.button("导入识别配置 YAML",()->requestData("config","select_document","*/*"));
        f.button("启动悬浮截图识别",()->requestData("capture","start_screen_capture",""));
        f.button("开启持续悬浮截图入口（每次手动点击）",()->requestData("capture_repeat","start_screen_capture","repeat"));
        f.button("持续悬浮入口（异常重启后恢复按钮）",()->requestData("capture_persistent","start_screen_capture","persistent"));
        f.button("关闭悬浮截图入口",()->requestData("capture_stop","stop_screen_capture",""));
        EditText pdfFirst=f.input("PDF 起始页（从1开始）","1"),pdfCount=f.input("PDF 识别页数（最多10页）","5");
        f.button("选择 PDF 并离线逐页 OCR",()->requestData("pdf","select_document","application/pdf"));
        f.button("选择图片离线识别",()->requestData("image","select_document","image/*"));
        EditText document=f.input("识别结果（可编辑、追加 PDF 页）","");document.setMinLines(4);
        Switch append=f.toggle("将新识别结果追加到文档",false,v->{});
        String[] export={null};
        f.button("清空文档",()->document.setText(""));
        f.button("导出 UTF-8 文本文档",()->{String raw=document.getText().toString();if(raw.isEmpty()||raw.getBytes(java.nio.charset.StandardCharsets.UTF_8).length>2*1024*1024){status.setText("文档为空或超过2 MiB");return;}if(export[0]!=null){status.setText("导出正在进行");return;}export[0]=raw;requestData("export_ocr","export_text","YFloat-OCR.txt");});
        java.util.function.Consumer<String> recognized=text->{String old=append.isChecked()?document.getText().toString():"";String next=old.isEmpty()?text:old+"\n\n"+text;if(next.getBytes(java.nio.charset.StandardCharsets.UTF_8).length>2*1024*1024){status.setText("文档超过2 MiB，先导出或清空");return;}document.setText(next);status.setText("识别完成");};
        RegionPicker region=new RegionPicker(context);
        f.body.addView(region,new LinearLayout.LayoutParams(-1,(int)(280*context.getResources().getDisplayMetrics().density)));
        f.button("选择图片并框选识别区域",()->requestData("region","select_document","image/*"));
        f.button("重置选区",region::reset);
        f.button("识别框选区域",()->region.recognize((ok,text)->status.post(()->{if(ok)recognized.accept(text);else status.setText("失败: "+text);})));
        return new Page(){public View view(){return f.view();}public void close(){region.close();}public void capabilityResult(String r,String c,String s){status.setText(c+" · "+s);}
            public void dataResult(String r,String op,String code,String payload){
                if("export_ocr".equals(r)){String text=export[0];if(!"COMPLETED".equals(code)||text==null){export[0]=null;status.setText(code);return;}
                    new Thread(()->{boolean ok=false;try(var out=context.getContentResolver().openOutputStream(android.net.Uri.parse(payload),"wt")){if(out==null)throw new java.io.IOException();out.write(text.getBytes(java.nio.charset.StandardCharsets.UTF_8));out.flush();ok=true;}catch(Exception ignored){}boolean success=ok;status.post(()->{export[0]=null;status.setText(success?"已导出文本文档":"导出失败");});},"ocr-export").start();return;}
                if(!"COMPLETED".equals(code)){status.setText(code);return;}
                status.setText("处理中…");
                LocalPaddlePort.Callback result=(ok,text)->status.post(()->status.setText(ok?text:"失败: "+text));
                if(r.startsWith("model_"))LocalPaddlePort.installBundle(context,r.substring(6),payload,result);
                else if("image".equals(r))LocalPaddlePort.recognize(context,payload,(ok,text)->status.post(()->{if(ok)recognized.accept(text);else status.setText("失败: "+text);}));
                else if("pdf".equals(r)){
                    try{LocalPaddlePort.recognizePdf(context,payload,Integer.parseInt(f.t(pdfFirst)),Integer.parseInt(f.t(pdfCount)),(ok,text)->status.post(()->{if(ok)recognized.accept(text);else status.setText("失败: "+text);}));}
                    catch(NumberFormatException e){status.setText("PDF 页码无效");}
                }
                else if("region".equals(r))region.load(payload,status::setText);
                else if(java.util.Set.of("det","rec","config").contains(r))LocalPaddlePort.importModel(context,r,payload,result);
            }};
    }
}
