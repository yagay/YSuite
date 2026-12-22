package @PACKAGE@;

import com.yagay.common.sdk.window.YSafeActivity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.widget.Toast;
import com.yagay.common.sdk.concurrent.YTaskScope;
import com.yagay.common.sdk.diagnostic.YAndroidDiagnostics;
import android.os.Bundle;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import com.yagay.common.core.R;
import com.yagay.common.sdk.YCommonAndroid;
import com.yagay.common.sdk.locale.*;
import java.util.*;
import java.util.concurrent.*;

public final class MainActivity extends YSafeActivity {
    private final YTaskScope worker=new YTaskScope("@ID@",1,4);
    private YLocaleManager languages;
    private AutoCloseable subscription;
    private String renderedLocale;
    @Override protected void attachBaseContext(Context base) {
        super.attachBaseContext(new YLocaleManager(base).wrap(base));
    }
    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        languages=new YLocaleManager(this);
        renderedLocale=languages.effectiveChoice();
        subscription=languages.observe(() -> {
            if (!isDestroyed() && !isFinishing() && !renderedLocale.equals(languages.effectiveChoice())) recreate();
        });
        LinearLayout layout=new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        TextView stateText=new TextView(this);
        stateText.setText(getString(R.string.yc_status)+": "+YCommonAndroid.get().state());
        layout.addView(stateText);
        Button choice=new Button(this);
        choice.setText(R.string.yc_app_language);
        choice.setOnClickListener(v -> chooseLanguage());
        layout.addView(choice);
        Button export=new Button(this);
        export.setText(R.string.yc_export_logs);
        export.setOnClickListener(v -> startActivityForResult(YAndroidDiagnostics.createExportIntent(), 301));
        layout.addView(export);
        setContentView(layout);
    }
    private void chooseLanguage() {
        List<String> options=new ArrayList<>();
        options.add(YLocalePolicy.INHERIT); options.add(YLocalePolicy.SYSTEM); options.addAll(YLocalePolicy.LANGUAGES);
        String[] labels=new String[options.size()];
        for(int i=0;i<options.size();i++) {
            String option=options.get(i);
            labels[i]=YLocalePolicy.INHERIT.equals(option)?getString(R.string.yc_inherit):
                YLocalePolicy.SYSTEM.equals(option)?getString(R.string.yc_system):
                YLocalePolicy.displayName(option,Locale.forLanguageTag(option));
        }
        new AlertDialog.Builder(this).setTitle(R.string.yc_app_language)
            .setSingleChoiceItems(labels,options.indexOf(languages.localChoice()),(dialog,index)->{
                languages.setLocalChoice(options.get(index)); dialog.dismiss();
            }).show();
    }
    @Override protected void onResume() {
        super.onResume();
        Context app=getApplicationContext();
        worker.submit(()->YLocaleBridge.refresh(app));
    }
    @Override protected void onActivityResult(int request,int result,Intent data) {
        super.onActivityResult(request,result,data);
        if(request!=301||result!=RESULT_OK||data==null||data.getData()==null)return;
        Context app=getApplicationContext();
        android.net.Uri uri=data.getData();
        worker.submit(() -> {
            boolean ok;
            try { YAndroidDiagnostics.writeExport(app,uri,YCommonAndroid.get(),null); ok=true; }
            catch(Exception failure) { ok=false; }
            final boolean success=ok;
            runOnUiThread(()->{ if(!isDestroyed())Toast.makeText(this,success?R.string.yc_completed:R.string.yc_failed,Toast.LENGTH_SHORT).show(); });
            return null;
        });
    }
    @Override protected void onDestroy() {
        if(subscription!=null) try { subscription.close(); } catch(Exception ignored) {}
        worker.close();
        super.onDestroy();
    }
}
