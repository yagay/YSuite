package com.yagay.ysuite.pilot;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.IntentFilter;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.os.Build;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import com.yagay.common.sdk.plugin.YCapabilityProtocol.Token;
import com.yagay.common.sdk.window.YWindowInsets;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;

/** Experimental controls; no plugin can invoke this private Activity to run Root. */
public final class PilotActivity extends Activity {
    private PilotCatalog catalog;
    private LinearLayout body;
    private boolean probing;
    private String lastRoot="";
    private boolean zh;
    private final BroadcastReceiver packageChanges=new BroadcastReceiver() {
        @Override public void onReceive(Context c,Intent i){ if(!isFinishing()) render(); }
    };

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        zh=getResources().getConfiguration().getLocales().get(0).getLanguage().equals("zh");
        catalog=new PilotCatalog(this);
        body=new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        int pad=(int)(16*getResources().getDisplayMetrics().density);
        body.setPadding(pad,pad,pad,pad);
        var scroll=new ScrollView(this);
        scroll.addView(body,new ViewGroup.LayoutParams(-1,-2));
        YWindowInsets.install(getWindow(),scroll);
        setContentView(scroll);
    }

    @Override protected void onStart(){
        super.onStart();
        var changes=new IntentFilter();
        changes.addAction(Intent.ACTION_PACKAGE_ADDED);
        changes.addAction(Intent.ACTION_PACKAGE_REMOVED);
        changes.addAction(Intent.ACTION_PACKAGE_REPLACED);
        changes.addDataScheme("package");
        if(Build.VERSION.SDK_INT>=33)registerReceiver(packageChanges,changes,Context.RECEIVER_NOT_EXPORTED);
        else registerReceiver(packageChanges,changes);
    }
    @Override protected void onStop(){ unregisterReceiver(packageChanges); super.onStop(); }
    @Override protected void onResume() { super.onResume(); render(); }
    private String t(String cn,String en){ return zh?cn:en; }

    private void render() {
        body.removeAllViews();
        info(t("插件能力试验（仅测试包）","Plugin capabilities (pilot only)"));
        info(t("只支持随包提供的测试入口。启用后仍需在 LSPosed 选择测试作用域。",
                "Only the supplied fixture is hooked. Choose its scope in LSPosed separately."));
        info(t("同一目标的已批准订阅数：","Approved subscriptions for one target: ")+catalog.observers().size());
        info(t("本次宿主进程收到的测试 Hook 次数：","Fixture observations received by this host process: ")+PilotProvider.hits.get());
        if(catalog.hasFontConflict())info(t("字体缩放冲突：只允许一个扩展写入，当前保留系统值。",
                "Font scale conflict: approve only one writer. Keeping the system value."));
        if(!lastRoot.isEmpty())info(lastRoot);
        button(t("刷新","Refresh"),this::render);
        var plugins=catalog.installed();
        if (plugins.isEmpty()) info(t("未发现同签名扩展；请安装同一批测试产物。","No same-signed extensions found. Install fixtures from this build."));
        for(var plugin:plugins) {
            info(plugin.label()+" · "+plugin.version()+"\n"+plugin.pkg());
            var selected=catalog.selection(plugin);
            for (Token cap:plugin.declares().stream().sorted(java.util.Comparator.comparing(Token::wire)).collect(java.util.stream.Collectors.toList())) {
                var box=new CheckBox(this);
                box.setText(cap.wire()+(selected.unsupported().contains(cap)?t(" · 不支持"," · Unsupported"):""));
                box.setChecked(selected.enabled().contains(cap));
                box.setEnabled(!selected.unsupported().contains(cap));
                box.setFilterTouchesWhenObscured(true);
                box.setOnClickListener(v->{catalog.grant(plugin.revision(),cap,box.isChecked());render();});
                body.addView(box);
            }
            button(t("打开扩展","Open extension"),()->{
                try { startActivity(new Intent(PilotCatalog.ENTRY).setPackage(plugin.pkg())); }
                catch (RuntimeException e) { info(t("扩展已变更，请刷新。","Extension changed; refresh the list.")); }
            });
            button(t("卸载扩展","Uninstall extension"),()->{
                try { startActivity(new Intent(Intent.ACTION_DELETE, Uri.parse("package:"+plugin.pkg()))); }
                catch (RuntimeException e) { info(t("请在系统应用设置中卸载。","Uninstall from Android app settings.")); }
            });
            if(!probing&&selected.enabled().contains(PilotCatalog.ROOT_PROBE))
                button(t("运行只读 Root 探测","Run read-only Root probe"),()->confirmProbe(plugin));
        }
    }

    private void confirmProbe(PilotCatalog.Plugin plugin) {
        var d=new AlertDialog.Builder(this)
                .setTitle(t("检查 YSuite 的 Root 授权","Check Root access for YSuite"))
                .setMessage(t("只读取当前 Root 调用的有效 UID，不修改设备设置。","Reads the effective UID only; does not change device settings."))
                .setNegativeButton(android.R.string.cancel,null)
                .setPositiveButton(android.R.string.ok,(dialog,which)->startProbe(plugin)).show();
        d.getButton(AlertDialog.BUTTON_POSITIVE).setFilterTouchesWhenObscured(true);
    }

    private void startProbe(PilotCatalog.Plugin plugin){
        if(probing)return;
        probing=true;
        lastRoot=t("正在等 Root 授权…","Waiting for the Root manager…");
        render();
        new Thread(()->{
            String result;
            try{
                if(!catalog.rootAllowed(plugin.revision()))result=t("插件权限已失效。","The plugin grant is no longer valid.");
                else result=readRootUid()?t("Root 授权已确认（UID 0）。","Root access confirmed (UID 0)."):
                        t("未确认 Root 授权。","Root access was not confirmed.");
            }catch(IOException ex){result=t("Root 不可用。","Root is unavailable.");}
            catch(InterruptedException ex){Thread.currentThread().interrupt();result=t("探测已取消。","Probe cancelled.");}
            final String outcome=result;
            runOnUiThread(()->{if(!isFinishing()&&!isDestroyed()){probing=false;lastRoot=outcome;render();}});
        },"ysuite-root-identity-pilot").start();
    }
    private static boolean readRootUid() throws IOException,InterruptedException {
        // No IPC or plugin data can supply a command, arguments, path or target.
        var child=new ProcessBuilder("su","-c","id -u").redirectErrorStream(true).start();
        try {
            if(!child.waitFor(12,TimeUnit.SECONDS)||child.exitValue()!=0)return false;
            byte[] bytes=new byte[32];
            int count=child.getInputStream().read(bytes);
            if(count<=0||count==bytes.length)return false;
            String result=new String(bytes,0,count,StandardCharsets.US_ASCII);
            return result.trim().equals("0");
        } finally { if(child.isAlive())child.destroyForcibly(); }
    }
    private void info(String value){var v=new TextView(this);v.setText(value);v.setTextIsSelectable(true);body.addView(v);}
    private void button(String label,Runnable click){var b=new Button(this);b.setText(label);b.setAllCaps(false);
        b.setFilterTouchesWhenObscured(true);b.setOnClickListener(v->click.run());body.addView(b);}
}
