package com.yagay.YMiniGuard;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import com.yagay.yui.YViewLayout;
import com.yagay.yui.YViewScreen;
import com.yagay.yui.YViewStatusTone;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** OPlus FlexibleWindow control panel. */
public final class MainActivity extends com.yagay.yui.YCommonNativeActivity {
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    // A heartbeat may arrive after the Activity is first shown; refresh while visible.
    private final Runnable statusTicker = new Runnable() {
        @Override public void run() {
            if (engineStatus == null || !engineStatus.isAttachedToWindow()) return;
            refreshStatus();
            engineStatus.postDelayed(this, 2_000L);
        }
    };

    private TextView engineStatus;
    private TextView diagnosticsStatus;
    private TextView mediaStatus;
    private Button diagnosticsExport;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        YViewScreen screen = YViewLayout.install(
                this,
                getString(R.string.ymg_title),
                getString(R.string.ymg_subtitle));
        LinearLayout root = screen.getContent();

        addEngineCard(root);
        addAppListsCard(root);
        addForegroundCard(root);
        addMediaCard(root);
        addDiagnosticsCard(root);
        refreshStatus();
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshStatus();
        if (engineStatus != null) {
            engineStatus.removeCallbacks(statusTicker);
            engineStatus.postDelayed(statusTicker, 2_000L);
        }
    }

    @Override
    protected void onPause() {
        if (engineStatus != null) engineStatus.removeCallbacks(statusTicker);
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        executor.shutdownNow();
        super.onDestroy();
    }

    private void addEngineCard(LinearLayout parent) {
        LinearLayout card = YViewLayout.card(
                parent,
                getString(R.string.ymg_runtime_title),
                getString(R.string.ymg_runtime_desc));

        engineStatus = YViewLayout.statusLine(this, getString(R.string.ymg_engine_checking));
        card.addView(engineStatus);
        card.addView(YViewLayout.statusLine(this, getString(R.string.ymg_lsposed_scope)));

        addSwitch(card, getString(R.string.ymg_enable), getString(R.string.ymg_enable_desc),
                ConfigKeys.MASTER_ENABLED);
        addSwitch(card, getString(R.string.ymg_hot_reload), getString(R.string.ymg_hot_reload_desc),
                ConfigKeys.ENGINE_AUTO_RELOAD);

        LinearLayout actions = YViewLayout.actionRow(card);
        Button reload = YViewLayout.primaryButton(this, getString(R.string.ymg_reload_now));
        reload.setOnClickListener(v -> {
            if (!GuardApp.isHotReloadAvailable()) {
                EngineStatusProvider.Status heartbeat = GuardApp.getEngineStatus();
                long loadedTarget = GuardApp.getSystemTargetLoadedVersionCode();
                long expected = GuardApp.getExpectedVersionCode();
                int messageRes = heartbeat.startedAt <= 0 || !heartbeat.isFromCurrentBoot()
                        ? (loadedTarget > 0 && loadedTarget != expected
                            ? R.string.ymg_restart_old_bootstrap
                            : R.string.ymg_restart_no_heartbeat)
                        : R.string.ymg_hot_reload_unavailable;
                String detail = messageRes == R.string.ymg_restart_old_bootstrap
                        ? getString(messageRes, loadedTarget, expected)
                        : getString(messageRes);
                new android.app.AlertDialog.Builder(this)
                        .setTitle(R.string.ymg_reboot_title)
                        .setMessage(detail)
                        .setPositiveButton(R.string.ymg_recheck, (dialog, which) -> refreshStatus())
                        .setNegativeButton(android.R.string.ok, null)
                        .show();
                return;
            }

            boolean sent = GuardApp.requestEngineReload();
            Toast.makeText(
                    this,
                    sent ? R.string.ymg_reload_requested : R.string.ymg_reload_failed,
                    Toast.LENGTH_LONG).show();
            if (engineStatus != null) {
                engineStatus.postDelayed(this::refreshStatus, 2500L);
            }
        });
        YViewLayout.addAction(actions, reload);

        Button refresh = YViewLayout.secondaryButton(this, getString(R.string.ymg_recheck));
        refresh.setOnClickListener(v -> refreshStatus());
        YViewLayout.addAction(actions, refresh);
    }

    private void addAppListsCard(LinearLayout parent) {
        LinearLayout card = YViewLayout.card(
                parent,
                getString(R.string.ymg_app_lists_title),
                getString(R.string.ymg_app_lists_desc));

        YViewLayout.navigationRow(
                card,
                getString(R.string.ymg_foreground_title),
                getString(R.string.ymg_foreground_desc),
                v -> {
                    Intent intent = new Intent(this, TargetAppsActivity.class);
                    intent.putExtra(TargetAppsActivity.EXTRA_MODE, TargetAppsActivity.MODE_FOREGROUND);
                    startActivity(intent);
                });

        YViewLayout.navigationRow(
                card,
                getString(R.string.ymg_background_title),
                getString(R.string.ymg_background_desc),
                v -> {
                    Intent intent = new Intent(this, TargetAppsActivity.class);
                    intent.putExtra(TargetAppsActivity.EXTRA_MODE, TargetAppsActivity.MODE_BACKGROUND_PLAYBACK);
                    startActivity(intent);
                });

        YViewLayout.navigationRow(
                card,
                getString(R.string.ymg_support_title),
                getString(R.string.ymg_support_desc),
                v -> {
                    Intent intent = new Intent(this, TargetAppsActivity.class);
                    intent.putExtra(TargetAppsActivity.EXTRA_MODE, TargetAppsActivity.MODE_FORCE_SUPPORT);
                    startActivity(intent);
                });
    }

    private void addForegroundCard(LinearLayout parent) {
        LinearLayout card = YViewLayout.card(
                parent,
                getString(R.string.ymg_protection_title),
                getString(R.string.ymg_protection_desc));

        addSwitch(card, getString(R.string.ymg_keep_top), getString(R.string.ymg_keep_top_desc),
                ConfigKeys.SYSTEM_IMPORTANCE_TOP);
        addSwitch(card, getString(R.string.ymg_has_resumed), getString(R.string.ymg_has_resumed_desc),
                ConfigKeys.SYSTEM_HAS_RESUMED);
        addSwitch(card, getString(R.string.ymg_block_cleanup), getString(R.string.ymg_block_cleanup_desc),
                ConfigKeys.SYSTEM_BLOCK_REMOVE_KILL);
    }

    private void addMediaCard(LinearLayout parent) {
        LinearLayout card = YViewLayout.card(parent,
                getString(R.string.ymg_media_title),
                getString(R.string.ymg_media_desc));
        addSwitch(card,
                getString(R.string.ymg_media_enabled),
                getString(R.string.ymg_media_enabled_desc),
                ConfigKeys.MEDIA_BRIDGE_ENABLED);
        mediaStatus = YViewLayout.statusLine(this, "Checking media listener...");
        card.addView(mediaStatus);
        YViewLayout.navigationRow(card,
                getString(R.string.ymg_media_access_title),
                getString(R.string.ymg_media_access_desc),
                v -> startActivity(new Intent(
                        android.provider.Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)));
    }

    private void addDiagnosticsCard(LinearLayout parent) {
        LinearLayout card = YViewLayout.card(
                parent,
                getString(R.string.ymg_diag_title),
                getString(R.string.ymg_diag_desc));

        diagnosticsStatus = YViewLayout.statusLine(this, getString(R.string.ymg_diag_checking));
        card.addView(diagnosticsStatus);

        LinearLayout actions = YViewLayout.actionRow(card);

        Button start = YViewLayout.primaryButton(this, getString(R.string.ymg_diag_start));
        start.setOnClickListener(v -> {
            DiagnosticsManager.startSession();
            refreshDiagnosticsStatus();
            Toast.makeText(this, R.string.ymg_diag_started, Toast.LENGTH_SHORT).show();
        });
        YViewLayout.addAction(actions, start);

        Button stop = YViewLayout.secondaryButton(this, getString(R.string.ymg_diag_stop));
        stop.setOnClickListener(v -> {
            DiagnosticsManager.stopSession();
            refreshDiagnosticsStatus();
            Toast.makeText(this, R.string.ymg_diag_stopped, Toast.LENGTH_SHORT).show();
        });
        YViewLayout.addAction(actions, stop);

        diagnosticsExport = YViewLayout.secondaryButton(this, getString(R.string.ymg_diag_export));
        diagnosticsExport.setOnClickListener(v -> exportDiagnostics());
        YViewLayout.addAction(actions, diagnosticsExport);
    }

    private void exportDiagnostics() {
        if (com.yagay.yui.YUiCommonBridge.exportDiagnostics(this)) return;
        if (diagnosticsExport != null) diagnosticsExport.setEnabled(false);
        Toast.makeText(this, R.string.ymg_diag_collecting, Toast.LENGTH_SHORT).show();

        executor.execute(() -> {
            DiagnosticsManager.ExportResult result = DiagnosticsManager.export(this);
            runOnUiThread(() -> {
                if (diagnosticsExport != null) diagnosticsExport.setEnabled(true);
                refreshDiagnosticsStatus();

                if (!result.ok()) {
                    Toast.makeText(
                            this,
                            getString(R.string.ymg_diag_export_failed, result.error),
                            Toast.LENGTH_LONG).show();
                    return;
                }

                Toast.makeText(
                        this,
                        getString(R.string.ymg_diag_saved, result.fileName),
                        Toast.LENGTH_LONG).show();
                try {
                    Intent share = new Intent(Intent.ACTION_SEND);
                    share.setType("application/zip");
                    share.putExtra(Intent.EXTRA_STREAM, result.uri);
                    share.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    startActivity(Intent.createChooser(share, getString(R.string.ymg_diag_share)));
                } catch (Throwable ignored) {
                }
            });
        });
    }

    private void refreshStatus() {
        if (engineStatus != null) {
            long expected = GuardApp.getExpectedVersionCode();
            long loaded = GuardApp.getLoadedEngineVersionCode();
            boolean connected = GuardApp.isXposedServiceConnected();
            boolean hasSystem = GuardApp.hasSystemScope();
            boolean active = GuardApp.isSystemEngineActive();
            boolean current = GuardApp.isSystemEngineCurrent();

            if (!connected) {
                YViewLayout.setStatus(engineStatus,
                        getString(R.string.ymg_engine_lsposed_disconnected), YViewStatusTone.Error);
            } else if (!hasSystem) {
                YViewLayout.setStatus(
                        engineStatus,
                        getString(R.string.ymg_engine_scope_missing, GuardApp.getFrameworkScope()),
                        YViewStatusTone.Error);
            } else if (current) {
                YViewLayout.setStatus(
                        engineStatus,
                        getString(
                                R.string.ymg_engine_current,
                                loaded,
                                GuardApp.getBootstrapVersionCode(),
                                GuardApp.getEngineGeneration(),
                                GuardApp.getEngineActiveSessions(),
                                GuardApp.getEngineReloadMessage()),
                        YViewStatusTone.Good);
            } else if (active) {
                YViewLayout.setStatus(
                        engineStatus,
                        getString(R.string.ymg_engine_old, loaded, expected),
                        YViewStatusTone.Warning);
            } else {
                EngineStatusProvider.Status heartbeat = GuardApp.getEngineStatus();
                String reason;
                if (heartbeat.startedAt <= 0) {
                    long loadedTarget = GuardApp.getSystemTargetLoadedVersionCode();
                    reason = loadedTarget > 0 && loadedTarget != expected
                            ? getString(R.string.ymg_restart_old_bootstrap, loadedTarget, expected)
                            : getString(R.string.ymg_engine_no_heartbeat);
                } else if (!heartbeat.isFromCurrentBoot()) {
                    long ageMs = System.currentTimeMillis() - heartbeat.startedAt;
                    reason = getString(R.string.ymg_engine_stale_heartbeat,
                            Math.max(0L, ageMs / 1000L));
                } else if (heartbeat.versionCode <= 0) {
                    reason = getString(R.string.ymg_engine_load_failed,
                            heartbeat.reloadMessage.isEmpty()
                                    ? getString(R.string.ymg_engine_unknown_error)
                                    : heartbeat.reloadMessage);
                } else if (heartbeat.hookCount <= 0) {
                    reason = getString(R.string.ymg_engine_no_hooks);
                } else {
                    reason = getString(R.string.ymg_engine_invalid_heartbeat,
                            heartbeat.pid, heartbeat.versionCode, heartbeat.hookCount);
                }
                YViewLayout.setStatus(engineStatus, reason, YViewStatusTone.Error);
            }
        }
        refreshDiagnosticsStatus();
        if (mediaStatus != null) {
            String status = YMiniMediaBridge.status(this);
            YViewLayout.setStatus(mediaStatus, status,
                    status.startsWith("Media card:") ? YViewStatusTone.Good
                    : status.startsWith("Listener connected") ? YViewStatusTone.Warning
                    : YViewStatusTone.Error);
            YMiniMediaBridge.refresh(this);
        }
    }

    private void refreshDiagnosticsStatus() {
        if (diagnosticsStatus == null) return;

        boolean active = GuardApp.getBoolean(ConfigKeys.DIAGNOSTICS_ACTIVE);
        String started = GuardApp.getString(ConfigKeys.DIAGNOSTICS_STARTED_AT);
        if (active) {
            String startedSuffix = started.isEmpty()
                    ? ""
                    : getString(R.string.ymg_diag_started_at, started);
            YViewLayout.setStatus(
                    diagnosticsStatus,
                    getString(R.string.ymg_diag_running, startedSuffix),
                    YViewStatusTone.Warning);
        } else {
            YViewLayout.setStatus(
                    diagnosticsStatus,
                    getString(R.string.ymg_diag_disabled),
                    YViewStatusTone.Good);
        }
    }

    private void addSwitch(
            LinearLayout parent,
            String title,
            String description,
            String key
    ) {
        YViewLayout.switchRow(
                parent,
                title,
                description,
                GuardApp.getBoolean(key),
                (button, checked) -> GuardApp.putBoolean(key, checked));
    }

}
