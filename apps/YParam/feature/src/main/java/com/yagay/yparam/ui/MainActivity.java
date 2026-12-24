package com.yagay.yparam.ui;

import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.widget.Button;
import android.widget.EditText;
import android.text.InputType;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import com.yagay.yui.YCommonAppCompatActivity;
import androidx.appcompat.widget.AppCompatEditText;
import androidx.appcompat.widget.SwitchCompat;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.yagay.yparam.R;
import com.yagay.suite.api.InstalledAppCatalog;
import com.yagay.yparam.YParamApp;
import com.yagay.yparam.data.ConfigRepository;
import com.yagay.yparam.data.HostedFontTrial;
import com.yagay.yui.YViewLayout;
import com.yagay.yui.YViewStatusTone;

import java.text.Collator;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.Executors;
import java.util.concurrent.ExecutorService;

public final class MainActivity extends YCommonAppCompatActivity implements YParamApp.ServiceObserver {
    private final List<AppEntry> all = new ArrayList<>();
    private final ExecutorService appLoader = Executors.newSingleThreadExecutor();
    private AppAdapter adapter;
    private AppCompatEditText search;
    private ParamDisplayPreferences displayPreferences;
    private SwitchCompat includeSystem;
    private SwitchCompat configuredOnly;
    private TextView serviceState;
    private ProgressBar progress;

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if(HostedFontTrial.enabled(this)){
            buildHostedFontUi();
            return;
        }
        buildUi();
        YParamApp.addObserver(this);
        loadApps();
        updateServiceState();
    }

    @Override protected void onDestroy() {
        YParamApp.removeObserver(this);
        appLoader.shutdownNow();
        super.onDestroy();
    }

    private void buildHostedFontUi(){
        var root=YViewLayout.installFixed(this,getString(R.string.yparam_title),getString(R.string.yparam_hosted_trial));
        var form=YViewLayout.card(root,getString(R.string.yparam_font_scale_label),getString(R.string.yparam_hosted_scope));
        var value=new EditText(this);
        value.setInputType(InputType.TYPE_CLASS_NUMBER);
        value.setHint("85–160");
        form.addView(value);
        var notice=YViewLayout.statusLine(this,getString(R.string.yparam_hosted_scope));
        form.addView(notice);
        var save=new Button(this);
        save.setText(R.string.yparam_hosted_apply);
        save.setFilterTouchesWhenObscured(true);
        save.setOnClickListener(v->{
            int pct;
            try{pct=Integer.parseInt(value.getText().toString());}
            catch(NumberFormatException invalid){notice.setText(R.string.yparam_hosted_invalid);return;}
            if(pct<85||pct>160){notice.setText(R.string.yparam_hosted_invalid);return;}
            sendHostedFontScale(notice,pct);
        });
        form.addView(save);
        var reset=new Button(this);
        reset.setText(R.string.yparam_hosted_reset);
        reset.setFilterTouchesWhenObscured(true);
        reset.setOnClickListener(v->sendHostedFontScale(notice,0));
        form.addView(reset);
    }

    private void sendHostedFontScale(TextView status,int percent){
        appLoader.execute(()->{
            boolean accepted=HostedFontTrial.save(this,percent);
            runOnUiThread(()->{
                if(!isDestroyed())status.setText(accepted?R.string.yparam_hosted_accepted:R.string.yparam_hosted_denied);
            });
        });
    }

    private void buildUi() {
        LinearLayout root = YViewLayout.installFixed(
                this,
                getString(R.string.yparam_title),
                getString(R.string.yparam_subtitle));

        LinearLayout filters = YViewLayout.card(
                root,
                getString(R.string.yparam_filters_title),
                getString(R.string.yparam_filters_desc));

        serviceState = YViewLayout.statusLine(this, getString(R.string.yparam_service_checking));
        filters.addView(serviceState);

        search = YViewLayout.searchField(this, getString(R.string.yparam_search_hint));
        filters.addView(
                search,
                new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT));

        displayPreferences = new ParamDisplayPreferences(this);
        includeSystem = YViewLayout.switchRow(
                filters,
                getString(R.string.yparam_system_apps),
                getString(R.string.yparam_system_apps_desc),
                displayPreferences.read(ParamDisplayPreferences.SYSTEM),
                (button, checked) -> {
                    displayPreferences.set(ParamDisplayPreferences.SYSTEM, checked);
                    applyFilter();
                });
        configuredOnly = YViewLayout.switchRow(
                filters,
                getString(R.string.yparam_modified_only),
                getString(R.string.yparam_modified_only_desc),
                displayPreferences.read(ParamDisplayPreferences.CONFIGURED),
                (button, checked) -> {
                    displayPreferences.set(ParamDisplayPreferences.CONFIGURED, checked);
                    applyFilter();
                });

        progress = YViewLayout.progressIndicator(this);
        filters.addView(
                progress,
                new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT));

        RecyclerView list = new RecyclerView(this);
        list.setLayoutManager(new LinearLayoutManager(this));
        list.setClipToPadding(false);
        adapter = new AppAdapter(e -> {
            Intent i = new Intent(this, AppDetailActivity.class);
            i.putExtra("package", e.packageName);
            startActivity(i);
        });
        list.setAdapter(adapter);
        root.addView(
                list,
                new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        0,
                        1f));

        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) { applyFilter(); }
            @Override public void afterTextChanged(Editable s) {}
        });
    }

    private void loadApps() {
        progress.setVisibility(android.view.View.VISIBLE);
        appLoader.execute(() -> {
            Set<String> configured = new HashSet<>(ConfigRepository.configuredPackages());
            List<AppEntry> data = new ArrayList<>();
            for (InstalledAppCatalog.Entry entry : InstalledAppCatalog.list(this, PackageManager.MATCH_DISABLED_COMPONENTS)) {
                if (getPackageName().equals(entry.packageName)) continue;
                data.add(new AppEntry(entry.label, entry.packageName,
                        InstalledAppCatalog.icon(this, entry.packageName, 64),
                        entry.system, configured.contains(entry.packageName)));
            }
            Collator collator = Collator.getInstance(Locale.getDefault());
            data.sort(Comparator.comparing((AppEntry a) -> !a.configured).thenComparing(a -> a.name, collator));
            runOnUiThread(() -> {
                if (isDestroyed()) return;
                all.clear();
                all.addAll(data);
                progress.setVisibility(android.view.View.GONE);
                applyFilter();
            });
        });
    }

    private void applyFilter() {
        if (adapter == null) return;
        String q = search == null ? "" : search.getText().toString().trim().toLowerCase(Locale.ROOT);
        boolean sys = includeSystem != null && includeSystem.isChecked();
        boolean only = configuredOnly != null && configuredOnly.isChecked();
        List<AppEntry> out = new ArrayList<>();
        for (AppEntry e : all) {
            if (!sys && e.system) continue;
            if (only && !e.configured) continue;
            if (!q.isEmpty()
                    && !e.name.toLowerCase(Locale.ROOT).contains(q)
                    && !e.packageName.toLowerCase(Locale.ROOT).contains(q)) {
                continue;
            }
            out.add(e);
        }
        adapter.submit(out);
    }

    @Override protected void onResume() {
        super.onResume();
        if (includeSystem != null) includeSystem.setChecked(displayPreferences.read(ParamDisplayPreferences.SYSTEM));
        if (configuredOnly != null) configuredOnly.setChecked(displayPreferences.read(ParamDisplayPreferences.CONFIGURED));
        if (!all.isEmpty()) loadApps();
        updateServiceState();
    }

    private void updateServiceState() {
        if (serviceState == null) return;
        var service = YParamApp.getService();
        if (service == null) {
            YViewLayout.setStatus(
                    serviceState,
                    getString(R.string.yparam_service_disconnected),
                    YViewStatusTone.Warning);
        } else {
            YViewLayout.setStatus(
                    serviceState,
                    getString(R.string.yparam_service_connected, service.getApiVersion()),
                    YViewStatusTone.Good);
        }
    }

    @Override public void onServiceChanged() {
        runOnUiThread(() -> {
            updateServiceState();
            loadApps();
        });
    }
}
