package com.yagay.YTaskManager.managed;

import com.yagay.YTaskManager.data.SettingsRepository;
import com.yagay.common.sdk.plugin.YManagedPage;
import com.yagay.common.sdk.plugin.YManagedPageProvider;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Only display preferences, backed by the same store as the standalone activity. */
public class TaskDisplayManagedProvider extends YManagedPageProvider {
    @Override protected boolean acceptsManager(String caller) {
        return "com.yagay.YSuite.plugins".equals(caller);
    }

    @Override protected YManagedPage readPage(String page) {
        var context = getContext();
        if (context == null || !"settings".equals(page)) return null;
        boolean zh = "zh".equals(context.getResources().getConfiguration().getLocales().get(0).getLanguage());
        var values = new SettingsRepository(context).managedDisplaySnapshot();
        var flags = List.of(new YManagedPage.Choice("off", zh ? "关闭" : "Off"),
            new YManagedPage.Choice("on", zh ? "开启" : "On"));
        String current = values.get("refresh_interval");
        var intervals = new ArrayList<YManagedPage.Choice>();
        if ("on".equals(values.get("auto_refresh"))) {
            for (long interval : SettingsRepository.SUPPORTED_REFRESH_INTERVALS) {
                intervals.add(new YManagedPage.Choice("ms" + interval, interval + " ms"));
            }
            // Preserve previously stored in-range custom values; only standard intervals are writable.
            if (intervals.stream().noneMatch(option -> option.id().equals(current))) {
                intervals.add(new YManagedPage.Choice(current, current.substring(2) + " ms"));
            }
        }
        return new YManagedPage(page, zh ? "任务管理器 · 列表显示" : "Task Manager · List display", List.of(
            field(values, "auto_refresh", zh ? "自动刷新列表" : "Auto-refresh list", flags),
            field(values, "system_apps", zh ? "显示系统应用" : "Show system apps", flags),
            field(values, "user_apps", zh ? "显示用户应用" : "Show user apps", flags),
            field(values, "linux_processes", zh ? "显示 Linux 进程" : "Show Linux processes", flags),
            new YManagedPage.Field("refresh_interval", zh ? "刷新间隔" : "Refresh interval",
                intervals.isEmpty() ? current.substring(2) + " ms" : current, intervals)));
    }

    @Override protected boolean writeChoice(String page, String field, String expected, String value) {
        var context = getContext();
        return context != null && "settings".equals(page) &&
            new SettingsRepository(context).compareAndSetManagedDisplay(field, expected, value);
    }

    private static YManagedPage.Field field(Map<String, String> values, String field, String title,
                                            List<YManagedPage.Choice> choices) {
        return new YManagedPage.Field(field, title, values.get(field), choices);
    }
}
