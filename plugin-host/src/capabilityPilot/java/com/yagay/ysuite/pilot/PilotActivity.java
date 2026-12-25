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
import com.yagay.common.sdk.plugin.YManagedPageWire;
import com.yagay.ysuite.plugins.ManagedPluginDialog;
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
        @Override public void onReceive(Context c,Intent i){
            if(!isFinishing())render();
        }
    };

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        zh=getResources().getConfiguration().getLocales().get(0).getLanguage().equals("zh");
        catalog=new PilotCatalog(this);
        PilotScopeService.get().start(this);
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
        info(t("测试功能。普通应用需已在 LSPosed 作用域，并在这里另外确认。",
                "Trial features. A user app must already be in LSPosed scope and separately confirmed here."));
        info(t("同一目标的已批准订阅数：","Approved subscriptions for one target: ")+catalog.observers().size());
        info(t("本次宿主进程收到的测试 Hook 次数：","Fixture observations received by this host process: ")+PilotProvider.hits.get());
        if(catalog.hasFontConflict())info(t("字体缩放冲突：只允许一个扩展写入，当前保留系统值。",
                "Font scale conflict: approve only one writer. Keeping the system value."));
        if(!lastRoot.isEmpty())info(lastRoot);
        button(t("刷新","Refresh"),this::render);
        button(t("给已授权的用户应用应用字体试验规则","Apply display trial to a scoped user app"),this::pickDisplayTarget);
        button(t("停止用户应用字体试验","Stop live display trial"),()-> {PilotScopeService.get().invalidate();render();});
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
                box.setOnClickListener(v->{catalog.grant(plugin.revision(),cap,box.isChecked());
                    if(PilotCatalog.YPARAM_TEXT.equals(cap))PilotScopeService.get().invalidate();
                    if(PilotCatalog.YDIAG_RESUME.equals(cap))PilotScopeService.get().invalidateDiag();
                    if(PilotCatalog.YTASK_MEMORY.equals(cap))PilotProvider.memoryResult.clear();
                    render();});
                body.addView(box);
            }
            if(YManagedPageWire.available(this,plugin.pkg()))
                button("com.yagay.yfiles.hostedtest".equals(plugin.pkg())
                        ? t("在 YSuite 内查看文件夹授权","View folder access in YSuite")
                        : PilotCatalog.NFC_STATUS_PACKAGE.equals(plugin.pkg())
                        ? t("在 YSuite 内查看 NFC 状态","View NFC status in YSuite")
                        : PilotCatalog.managedStatusOnly(plugin.pkg())
                        ? t("查看 "+plugin.label()+" 概况","View "+plugin.label()+" overview")
                        : t("在 YSuite 内打开设置","Open settings in YSuite"),
                        ()->ManagedPluginDialog.show(this,plugin.pkg(),plugin.label()));
            if("com.yagay.ydownload.hostedtest".equals(plugin.pkg())&&YManagedPageWire.available(this,plugin.pkg()))
                button(t("在 YSuite 内查看下载队列","Open download queue in YSuite"),
                        ()->ManagedPluginDialog.showDownloadQueue(this,plugin.pkg(),plugin.label()));
            if(PilotCatalog.NFC_STATUS_PACKAGE.equals(plugin.pkg()))
                button(t("打开系统 NFC 设置","Open Android NFC settings"),()->{
                    try { startActivity(new Intent(android.provider.Settings.ACTION_NFC_SETTINGS)); }
                    catch (RuntimeException e) { info(t("系统 NFC 设置不可用。","Android NFC settings are unavailable.")); }
                });
            else if (!PilotCatalog.managedStatusOnly(plugin.pkg())) button(t("独立插件界面（旧入口）","Standalone extension UI (legacy)"),()->{
                try { startActivity(new Intent(PilotCatalog.ENTRY).setPackage(plugin.pkg())); }
                catch (RuntimeException e) { info(t("扩展已变更，请刷新。","Extension changed; refresh the list.")); }
            });
            button(t("卸载扩展","Uninstall extension"),()->{
                try { startActivity(new Intent(Intent.ACTION_DELETE, Uri.parse("package:"+plugin.pkg()))); }
                catch (RuntimeException e) { info(t("请在系统应用设置中卸载。","Uninstall from Android app settings.")); }
            });
            if(!probing&&selected.enabled().contains(PilotCatalog.ROOT_PROBE))
                button(t("运行只读 Root 探测","Run read-only Root probe"),()->confirmProbe(plugin));
            if(!probing&&selected.enabled().contains(PilotCatalog.YDIAG_SUMMARY))
                button(t("YDiag：读取应用运行状态","YDiag: read app process status"),()->pickDiagTarget(plugin));
            if(!probing&&selected.enabled().contains(PilotCatalog.YTASK_MEMORY))
                button(t("YTaskManager：读取系统摘要","YTaskManager: read system summary"),()->confirmTaskMemory(plugin));
            if(selected.enabled().contains(PilotCatalog.YDIAG_RESUME)) {
                button(t("YDiag：观察应用回到前台","YDiag: observe app resumes"),()->pickDiagResume(plugin));
                button(t("停止前台观察","Stop observing app resumes"),()-> {PilotScopeService.get().invalidateDiag();render();});
            }
        }
    }

    private void pickDisplayTarget() {
        var targets=PilotScopeService.get().eligible(this);
        if(targets.isEmpty()) {
            info(t("没有可用的已授权普通应用，或检测到旧版 YParam。不会删除旧版或改动作用域。",
                    "No eligible scoped user app, or a legacy YParam was found. Nothing was removed or re-scoped."));
            return;
        }
        new AlertDialog.Builder(this).setTitle(t("选择一个已授权的普通应用","Select one already scoped user app"))
                .setItems(targets.toArray(new String[0]),(chooser,index)->{
                    String pkg=targets.get(index);
                    var confirm=new AlertDialog.Builder(this).setTitle(pkg)
                            .setMessage(t("只测试字体缩放，有效期两分钟。必要时重开目标应用；不会申请额外作用域。",
                                    "Apply font scale only for two minutes. Reopen the target if needed. No additional scope is requested."))
                            .setNegativeButton(android.R.string.cancel,null)
                            .setPositiveButton(android.R.string.ok,(dlg,which)->info(PilotScopeService.get().publish(this,pkg)?
                                    t("已发布规则；请返回目标应用确认。如尚未载入模块，再重开进程。","Rule published. Return to the target; restart its process if the module is not loaded.") :
                                    t("未发布：检查 YParam 请求、宿主授权、作用域或写入冲突。","Not published: check the YParam request, host grant, scope, or conflict.")))
                            .show();
                    confirm.getButton(AlertDialog.BUTTON_POSITIVE).setFilterTouchesWhenObscured(true);
                }).show();
    }

    private void pickDiagResume(PilotCatalog.Plugin plugin) {
        var scope=PilotScopeService.get();
        var targets=scope.eligible(this,YDiagSnapshot.LEGACY);
        if(targets.isEmpty()) {
            info(t("没有已授权的普通应用，或旧版 YDiag 仍在安装。没有更改任何授权。",
                    "No scoped user apps, or legacy YDiag is installed. No grants were changed."));
            return;
        }
        new AlertDialog.Builder(this).setTitle(t("选择要观察的应用","Select an app to observe"))
                .setItems(targets.toArray(new String[0]),(chooser,index)->{
                    String pkg=targets.get(index);
                    var d=new AlertDialog.Builder(this).setTitle(pkg)
                            .setMessage(t("两分钟内观察 Activity 恢复，每个进程最多记录十次。不记录界面内容；目标进程须已载入 YSuite 模块。",
                                    "For two minutes, record up to ten successful Activity resumes per process, without content. The target process must have loaded the YSuite module."))
                            .setNegativeButton(android.R.string.cancel,null)
                            .setPositiveButton(android.R.string.ok,(dialog,which)->info(scope.publishResume(this,plugin.revision(),pkg)?
                                    t("已发布。返回目标应用后，可在 LSPosed 日志查看观察记录；若模块未载入，再重开进程。",
                                            "Published. Return to the target and see LSPosed logs. Restart its process if the module has not loaded."):
                                    t("未发布：授权、目标或 LSPosed 连接已变更。",
                                            "Not published: check the grant, target, or LSPosed connection."))).show();
                    d.getButton(AlertDialog.BUTTON_POSITIVE).setFilterTouchesWhenObscured(true);
                }).show();
    }

    private int currentDiagUid(PilotCatalog.Plugin plugin,String pkg) {
        if(!catalog.diagAllowed(plugin.revision()) ||
                !PilotScopeService.get().eligible(this,YDiagSnapshot.LEGACY).contains(pkg)) return -1;
        try {
            var application = getPackageManager().getApplicationInfo(pkg,0);
            int excluded = android.content.pm.ApplicationInfo.FLAG_SYSTEM | android.content.pm.ApplicationInfo.FLAG_UPDATED_SYSTEM_APP;
            return application.enabled && (application.flags & excluded) == 0 ? application.uid : -1;
        } catch (android.content.pm.PackageManager.NameNotFoundException | SecurityException stale) { return -1; }
    }

    private void pickDiagTarget(PilotCatalog.Plugin plugin) {
        var targets=PilotScopeService.get().eligible(this,YDiagSnapshot.LEGACY);
        if(targets.isEmpty()) {
            info(t("没有已授权的普通应用，或旧版 YDiag 仍在安装。没有更改任何授权。",
                    "No scoped user apps, or legacy YDiag is installed. No grants were changed."));
            return;
        }
        new AlertDialog.Builder(this).setTitle(t("选择要检查的应用","Select the app to check"))
                .setItems(targets.toArray(new String[0]),(chooser,index)->{
                    String pkg=targets.get(index);
                    int uid=currentDiagUid(plugin,pkg);
                    if(uid<10000){render();return;}
                    var d=new AlertDialog.Builder(this).setTitle(pkg)
                            .setMessage(t("由 YSuite 用 Root 一次性读取此应用的运行状态。仅显示主进程是否运行以及匹配的进程数。",
                                    "YSuite uses Root once to read this app’s running status. Only main-process state and the matching count are shown."))
                            .setNegativeButton(android.R.string.cancel,null)
                            .setPositiveButton(android.R.string.ok,(dialog,which)->startDiagSnapshot(plugin,pkg,uid)).show();
                    d.getButton(AlertDialog.BUTTON_POSITIVE).setFilterTouchesWhenObscured(true);
                }).show();
    }

    private void startDiagSnapshot(PilotCatalog.Plugin plugin,String pkg,int uid) {
        if(probing)return;
        probing=true;
        lastRoot=t("正在读取应用运行状态…","Reading app process status…");
        render();
        new Thread(()->{
            String result;
            String stale=t("应用或插件授权已变更。","The app or plugin grant changed.");
            try {
                if(currentDiagUid(plugin,pkg)!=uid) result=stale;
                else {
                    var counts=PilotDiagRoot.read(pkg,uid);
                    result=currentDiagUid(plugin,pkg)!=uid?stale:pkg+"\n"+
                            (counts.mainRunning()?t("主进程在运行","Main process running"):
                                    t("未发现运行中的主进程","Main process not found"))+
                            t("；匹配进程数：","; matching processes: ")+counts.processes();
                }
            } catch(IOException | RuntimeException ex){result=t("未能读取应用运行状态。","App process status unavailable.");}
            catch(InterruptedException ex){Thread.currentThread().interrupt();result=t("读取已取消。","Read cancelled.");}
            final String outcome=result;
            runOnUiThread(()->{if(!isFinishing()&&!isDestroyed()){probing=false;lastRoot=outcome;render();}});
        },"ysuite-diag-process-summary").start();
    }

    private void confirmTaskMemory(PilotCatalog.Plugin plugin) {
        if(!catalog.taskMemoryAllowed(plugin.revision())){
            info(t("扩展授权已变更，或仍安装了旧 YTaskManager。","The grant changed, or legacy YTaskManager is installed."));
            return;
        }
        var dialog=new AlertDialog.Builder(this)
                .setTitle(t("读取系统摘要","Read system summary"))
                .setMessage(t("YSuite 用 Root 读取一次内存、交换区和约一秒的总体 CPU 占用。不读取进程内容，也不修改系统。",
                        "YSuite uses Root once to read RAM, swap and about one second of aggregate CPU usage. No process contents or system changes."))
                .setNegativeButton(android.R.string.cancel,null)
                .setPositiveButton(android.R.string.ok,(d,which)->startTaskMemory(plugin)).show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setFilterTouchesWhenObscured(true);
    }

    private void startTaskMemory(PilotCatalog.Plugin plugin) {
        if(probing)return;
        probing=true;
        lastRoot=t("正在读取系统摘要…","Reading system summary…");
        PilotProvider.memoryResult.clear();
        render();
        new Thread(()->{
            String result;
            String stale=t("扩展授权已变更。","The extension grant changed.");
            try {
                if(!catalog.taskMemoryAllowed(plugin.revision()))result=stale;
                else {
                    var summary=PilotDiagRoot.systemSummary();
                    var m=summary.memory();
                    if(catalog.taskMemoryAllowed(plugin.revision())){
                        PilotProvider.memoryResult.publish(plugin.revision(),summary,android.os.SystemClock.elapsedRealtime());
                        result="CPU: "+(summary.cpuPercent()<0?t("不可用","Unavailable"):summary.cpuPercent()+"%")+"\n"+
                                "RAM: "+m.ramUsedKiB()/1024+" / "+m.ramTotalKiB()/1024+" MiB\n"+
                                t("交换区","Swap")+": "+m.swapUsedKiB()/1024+" / "+m.swapTotalKiB()/1024+" MiB";
                    }else result=stale;
                }
            } catch(IOException | RuntimeException ex){result=t("未能读取系统摘要。","System summary unavailable.");}
            catch(InterruptedException ex){Thread.currentThread().interrupt();result=t("读取已取消。","Read cancelled.");}
            final String outcome=result;
            runOnUiThread(()->{if(!isFinishing()&&!isDestroyed()){probing=false;lastRoot=outcome;render();}});
        },"ysuite-task-memory-summary").start();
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
