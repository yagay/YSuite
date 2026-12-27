package com.yagay.ysuite.dynamic;

import android.app.*;
import android.content.*;
import android.net.Uri;
import android.os.Bundle;
import android.widget.*;
import androidx.core.content.FileProvider;
import com.yagay.common.sdk.YCommonAndroid;
import com.yagay.common.sdk.window.YWindowInsets;
import com.yagay.common.sdk.locale.YLocaleManager;
import com.yagay.xhongguo.ui.UiTheme;
import java.io.File;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class HostActivity extends Activity {
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private PluginCatalog catalog;
    private LinearLayout root, list;
    private UiTheme theme;
    @Override protected void attachBaseContext(Context base){super.attachBaseContext(new YLocaleManager(base).wrap(base));}
    @Override protected void onCreate(Bundle state){
        super.onCreate(state); catalog=new PluginCatalog(this);
        theme=new UiTheme(this,getSharedPreferences("ui",MODE_PRIVATE),null,false);
        root=new LinearLayout(this); root.setOrientation(LinearLayout.VERTICAL); root.setBackgroundColor(theme.getPage());
        YWindowInsets.install(getWindow(),root);YWindowInsets.appearance(getWindow(),theme.getDark());
        TextView title=theme.label("YSuite",24,theme.getText(),true);root.addView(title);
        Button install=new Button(this);install.setText("Install / update plugin");install.setOnClickListener(v->{
            Intent doc=new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*").addCategory(Intent.CATEGORY_OPENABLE);
            startActivityForResult(doc,1);
        });root.addView(install);
        Button rescan=new Button(this);rescan.setText("Refresh plugins");rescan.setOnClickListener(v->refresh());root.addView(rescan);
        Button diagnostics=new Button(this);diagnostics.setText("Export Suite and plugin diagnostics");diagnostics.setOnClickListener(v->{
            new AlertDialog.Builder(this).setMessage("Export redacted YCommon diagnostic logs for Suite and enabled plugins? Private notification and file databases are not included.")
                .setPositiveButton("Export",(d,w)->startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                    .setType("application/zip").putExtra(Intent.EXTRA_TITLE,"YSuite-diagnostic.zip"),2)).setNegativeButton("Cancel",null).show();
        });root.addView(diagnostics);
        ScrollView scroll=new ScrollView(this); list=new LinearLayout(this);list.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(list);root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));setContentView(root);
    }
    @Override protected void onResume(){super.onResume();refresh();}
    private void refresh(){
        worker.execute(()->{
            var entries=catalog.scan();
            var report=catalog.scanReport();
            runOnUiThread(()->{
                if(isDestroyed()||isFinishing())return;
                list.removeAllViews();
                if(entries.isEmpty()){TextView empty=theme.label(report.isEmpty()?"No plugin services found. Install the plugin APKs from the same build as Suite.":"Installed plugins found but rejected. See reasons below.",16,theme.getSecondary(),false);list.addView(empty);}
                for(var rejected:report.entrySet())if(!"COMPATIBLE".equals(rejected.getValue())){
                    list.addView(theme.label(rejected.getKey()+" · "+rejected.getValue(),14,theme.getSecondary(),false));
                }
                for(PluginCatalog.Entry entry:entries){
                    TextView title=theme.label(entry.label()+" · "+entry.version(),18,theme.getText(),true);list.addView(title);
                    Switch enabled=new Switch(this);enabled.setText("Enabled");enabled.setChecked(catalog.enabled(entry));
                    enabled.setOnCheckedChangeListener((v,checked)->catalog.setEnabled(entry,checked));list.addView(enabled);
                    if(!entry.events().isEmpty()){
                        Switch capture=new Switch(this);capture.setText("Background event capture");capture.setChecked(catalog.eventEnabled(entry));
                        capture.setOnCheckedChangeListener((v,checked)->{
                            if(!checked){catalog.setEventEnabled(entry,false);return;}
                            if(!catalog.enabled(entry)){capture.setChecked(false);return;}
                            new AlertDialog.Builder(this).setTitle(entry.label()).setMessage("Allow this plugin to receive notification or explicitly scoped UI event content while its page is closed? Data is sent only to this signed plugin. Undelivered events are encrypted in Suite for up to 24 hours, not written to logs.")
                                .setPositiveButton("Allow",(d,w)->catalog.setEventEnabled(entry,true))
                                .setNegativeButton("Deny",(d,w)->capture.setChecked(false)).setOnCancelListener(d->capture.setChecked(false)).show();
                        });list.addView(capture);
                    }
                    Button open=new Button(this);open.setText("Open inside Suite");open.setOnClickListener(v->{
                        if(!catalog.enabled(entry)){Toast.makeText(this,"Enable plugin first",Toast.LENGTH_SHORT).show();return;}
                        startActivity(new Intent(this,PluginPageActivity.class).putExtra("pkg",entry.pkg()));
                    });list.addView(open);
                    if(HostRollback.available(this,entry)){
                        Button rollback=new Button(this);rollback.setText("Restore previous plugin APK");
                        rollback.setOnClickListener(v->new AlertDialog.Builder(this).setTitle(entry.label())
                            .setMessage("Attempt an in-place Root downgrade of this plugin only? App data is retained, but an older version may not understand the new schema. Android may reject the downgrade.")
                            .setPositiveButton("Restore",(d,w)->worker.execute(()->{String result=HostRollback.rollback(getApplicationContext(),entry);runOnUiThread(()->{Toast.makeText(this,result,Toast.LENGTH_LONG).show();refresh();});}))
                            .setNegativeButton("Cancel",null).show());list.addView(rollback);
                    }
                    if(HostRollback.hasRetained(this,entry)){
                        Button discard=new Button(this);discard.setText("Discard retained APK");
                        discard.setOnClickListener(v->new AlertDialog.Builder(this).setMessage("Delete this plugin’s retained rollback APK? Installed data is not changed.")
                            .setPositiveButton("Discard",(d,w)->worker.execute(()->{boolean ok=HostRollback.discard(getApplicationContext(),entry);runOnUiThread(()->{Toast.makeText(this,ok?"Rollback APK discarded":"Discard failed",Toast.LENGTH_SHORT).show();refresh();});}))
                            .setNegativeButton("Cancel",null).show());list.addView(discard);
                    }
                    if(ComponentLedger.pending(this,entry)){
                        Button restoreComponents=new Button(this);restoreComponents.setText("Restore managed system components");
                        restoreComponents.setOnClickListener(v->new AlertDialog.Builder(this).setTitle(entry.label())
                            .setMessage("Restore recorded component states through Root? Conflicts and changed installations will be left untouched.")
                            .setPositiveButton("Restore",(d,w)->worker.execute(()->{String result=ComponentLedger.restoreAll(getApplicationContext(),entry);runOnUiThread(()->{new AlertDialog.Builder(this).setMessage(result).setPositiveButton("OK",null).show();refresh();});})).setNegativeButton("Cancel",null).show());list.addView(restoreComponents);
                    }
                    Button remove=new Button(this);remove.setText("Uninstall");remove.setOnClickListener(v->{
                        if(ComponentLedger.pending(this,entry)){new AlertDialog.Builder(this).setMessage("Restore managed component states before uninstalling this plugin through Suite.").setPositiveButton("OK",null).show();return;}
                        new AlertDialog.Builder(this).setMessage("Uninstall "+entry.label()+"?").setPositiveButton("Uninstall",(d,w)->
                            startActivity(new Intent(Intent.ACTION_DELETE,Uri.parse("package:"+entry.pkg())))).setNegativeButton("Cancel",null).show();
                    });list.addView(remove);
                }
            });
        });
    }
    @Override protected void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);
        if(result!=RESULT_OK||data==null||data.getData()==null)return;
        if(request==2){
            Uri destination=data.getData();worker.execute(()->{
                try{HostDiagnostics.export(getApplicationContext(),destination);runOnUiThread(()->Toast.makeText(this,"Diagnostics exported",Toast.LENGTH_SHORT).show());}
                catch(Exception e){YCommonAndroid.get().log(5,"Diagnostics export failed",e);runOnUiThread(()->Toast.makeText(this,"Export failed; output may be incomplete",Toast.LENGTH_LONG).show());}
            });return;
        }
        if(request!=1)return;
        Uri uri=data.getData();
        worker.execute(()->{
            try{
                File file=catalog.stage(uri);
                var candidate=catalog.inspect(file);var old=candidate==null?null:catalog.find(candidate.pkg());
                runOnUiThread(()->{
                    if(isFinishing()||isDestroyed()){file.delete();return;}
                    if(old==null){launchInstaller(file);return;}
                    new AlertDialog.Builder(this).setTitle("Update "+old.label())
                        .setMessage("Retain previous verified APK. Optional automatic Root downgrade if the first native page fails to open. App data is not wiped; older schemas may be incompatible and Android can refuse downgrades.")
                        .setPositiveButton("Retain + auto rollback",(d,w)->retainAndInstall(file,old,candidate,true))
                        .setNeutralButton("Retain only",(d,w)->retainAndInstall(file,old,candidate,false))
                        .setNegativeButton("Cancel",(d,w)->file.delete()).setOnCancelListener(d->file.delete()).show();
                });
            }catch(Exception e){YCommonAndroid.get().log(5,"plugin installer rejected candidate",e);runOnUiThread(()->Toast.makeText(this,"Plugin rejected: "+PluginCatalog.safeReason(e),Toast.LENGTH_LONG).show());}
        });
    }
    private void retainAndInstall(File file,PluginCatalog.Entry old,PluginCatalog.Entry candidate,boolean auto){
        worker.execute(()->{
            try{HostRollback.retain(getApplicationContext(),old,candidate,auto);runOnUiThread(()->launchInstaller(file));}
            catch(Exception e){file.delete();YCommonAndroid.get().log(5,"Previous plugin APK retention failed",e);runOnUiThread(()->Toast.makeText(this,"Backup failed; update cancelled",Toast.LENGTH_LONG).show());}
        });
    }
    private void launchInstaller(File file){
        if(isFinishing()||isDestroyed()){file.delete();return;}
        Uri apk=FileProvider.getUriForFile(this,getPackageName()+".plugin.install",file);
        try{startActivity(new Intent(Intent.ACTION_VIEW).setDataAndType(apk,"application/vnd.android.package-archive").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));}
        catch(ActivityNotFoundException e){file.delete();Toast.makeText(this,"Package installer unavailable",Toast.LENGTH_LONG).show();}
    }
    @Override protected void onDestroy(){if(root!=null)YWindowInsets.unbind(root);worker.shutdownNow();super.onDestroy();}
}
