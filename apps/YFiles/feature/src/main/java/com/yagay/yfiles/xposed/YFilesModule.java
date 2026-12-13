package com.yagay.yfiles.xposed;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.DocumentsContract;
import android.util.Log;
import androidx.annotation.NonNull;
import com.yagay.suite.api.RuntimeOwnerGate;
import io.github.libxposed.api.XposedModule;
import java.lang.reflect.Method;
import org.json.JSONObject;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/** Patch-first SAF integration. DocumentsUI remains the real picker and URI-grant owner. */
public final class YFilesModule extends XposedModule {
    private static final String TAG = "YFilesXposed";
    private static final String PREFS = "yfiles_patch";
    private static final String DOCUMENTS_UI_AOSP = "com.android.documentsui";
    private static final String DOCUMENTS_UI_GOOGLE = "com.google.android.documentsui";
    private static final Set<String> HARD_EXCLUDED = Set.of(
            "android",
            "com.android.systemui",
            "com.android.providers.media",
            "com.google.android.gms",
            "com.android.vending"
    );
    private final ConcurrentHashMap<String, Boolean> installed = new ConcurrentHashMap<>();

    @Override public void onModuleLoaded(@NonNull ModuleLoadedParam param) {
        runSafely("module-loaded", () -> log(Log.INFO, TAG, "Loaded in " + param.getProcessName()));
    }

    @Override public void onPackageReady(@NonNull PackageReadyParam param) {
        try {
            if (!param.isFirstPackage()) return;
            if (!RuntimeOwnerGate.shouldRun("yfiles", getModuleApplicationInfo())) return;
            String pkg = param.getPackageName();
            if (pkg == null || pkg.startsWith("com.yagay.yfiles")) return;

            if (looksLikeDocumentsUi(pkg) || hasDocumentsUiSortModel(param.getClassLoader())) {
                installed.computeIfAbsent(pkg, ignored -> {
                    installDocumentsUiSortPatch(param.getClassLoader(), pkg);
                    return Boolean.TRUE;
                });
                return;
            }

            if (HARD_EXCLUDED.contains(pkg)) return;
            installed.computeIfAbsent(pkg, ignored -> {
                installPickerIntentPatch(pkg);
                return Boolean.TRUE;
            });
        } catch (Throwable t) {
            log(Log.WARN, TAG, "Package-ready patch skipped safely", t);
        }
    }

    private boolean looksLikeDocumentsUi(String packageName) {
        if (DOCUMENTS_UI_AOSP.equals(packageName) || DOCUMENTS_UI_GOOGLE.equals(packageName)) return true;
        String normalized = packageName.toLowerCase(Locale.ROOT);
        return normalized.contains("documentsui") || normalized.endsWith(".documentsui");
    }

    private boolean hasDocumentsUiSortModel(ClassLoader classLoader) {
        try {
            Class.forName("com.android.documentsui.sorting.SortModel", false, classLoader);
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private void installPickerIntentPatch(String packageName) {
        safeIntentHook("Activity.startActivity(Intent)", method(Activity.class, "startActivity", Intent.class));
        safeIntentHook("Activity.startActivity(Intent,Bundle)", method(Activity.class, "startActivity", Intent.class, Bundle.class));
        safeIntentHook("Activity.startActivityForResult(Intent,int)", method(Activity.class, "startActivityForResult", Intent.class, int.class));
        safeIntentHook("Activity.startActivityForResult(Intent,int,Bundle)", method(Activity.class, "startActivityForResult", Intent.class, int.class, Bundle.class));
        log(Log.INFO, TAG, "SAF picker request patch ready for " + packageName);
    }

    private void installDocumentsUiSortPatch(ClassLoader classLoader, String packageName) {
        try {
            Class<?> sortModel = Class.forName("com.android.documentsui.sorting.SortModel", false, classLoader);
            Method setDefaultDimension = sortModel.getDeclaredMethod("setDefaultDimension", int.class);
            // Optimized DocumentsUI builds inline the framework title resource ID.
            int sortName = readSortConstant(sortModel, "SORT_DIMENSION_ID_TITLE", android.R.id.title);
            int sortDate = sortModel.getField("SORT_DIMENSION_ID_DATE").getInt(null);
            int sortSize = sortModel.getField("SORT_DIMENSION_ID_SIZE").getInt(null);
            int sortType = sortModel.getField("SORT_DIMENSION_ID_FILE_TYPE").getInt(null);
            Method resolveSortId = findDocumentsUiSortIdResolver(classLoader);

            hook(setDefaultDimension).intercept(chain -> {
                int target = 0;
                try {
                    SharedPreferences prefs = remotePreferencesOrNull();
                    if (prefs == null || !hookBoolean(prefs, "enabled", "enabled", true)) return chain.proceed();
                    String selected = hookString(prefs, "default_sort", "defaultSort", "system");
                    target = switch (selected == null ? "system" : selected) {
                        case "name" -> sortName;
                        case "date" -> sortDate;
                        case "size" -> sortSize;
                        case "type" -> sortType;
                        default -> 0;
                    };
                    if (target != 0) {
                        target = resolveDocumentsUiSortId(resolveSortId, target);
                    }
                } catch (Throwable t) {
                    target = 0;
                    log(Log.WARN, TAG, "DocumentsUI sort callback failed; using system behavior", t);
                }
                return target == 0 ? chain.proceed() : chain.proceed(new Object[]{target});
            });
            // SortDimension#getDefaultSortDirection is used by SortModel.sortOnDefault().
            // Preserve the user's manual picker sorting: do not invoke sortByUser here.
            // Unrecognised/OEM implementations simply retain their native behaviour.
            try {
                Class<?> sortDimension = Class.forName(
                        "com.android.documentsui.sorting.SortDimension", false, classLoader);
                Method getDirection = sortDimension.getDeclaredMethod("getDefaultSortDirection");
                Method getId = sortDimension.getDeclaredMethod("getId");
                // The direction flags can also be inlined in retail builds.
                int ascending = readSortConstant(sortDimension, "SORT_DIRECTION_ASCENDING", 1);
                int descending = readSortConstant(sortDimension, "SORT_DIRECTION_DESCENDING", 2);
                hook(getDirection).intercept(chain -> {
                    try {
                        SharedPreferences prefs = remotePreferencesOrNull();
                        if (prefs == null || !hookBoolean(prefs, "enabled", "enabled", true)) {
                            return chain.proceed();
                        }
                        String direction = hookString(
                                prefs, "default_direction", "defaultDirection", "system");
                        if (!"ascending".equals(direction) && !"descending".equals(direction)) {
                            return chain.proceed();
                        }
                        String sort = hookString(prefs, "default_sort", "defaultSort", "system");
                        int selectedId = switch (sort == null ? "system" : sort) {
                            case "name" -> sortName;
                            case "date" -> sortDate;
                            case "size" -> sortSize;
                            case "type" -> sortType;
                            default -> 0;
                        };
                        Object instance = chain.getThisObject();
                        if (selectedId == 0 || instance == null ||
                                !Integer.valueOf(resolveDocumentsUiSortId(resolveSortId, selectedId))
                                        .equals(getId.invoke(instance))) {
                            return chain.proceed();
                        }
                        return "ascending".equals(direction) ? ascending : descending;
                    } catch (Throwable t) {
                        log(Log.WARN, TAG, "DocumentsUI direction patch failed safely", t);
                        return chain.proceed();
                    }
                });
            } catch (Throwable t) {
                log(Log.WARN, TAG, "DocumentsUI direction hook unavailable; keeping system default", t);
            }
            log(Log.INFO, TAG, "DocumentsUI default-sort patch ready for " + packageName);
        } catch (Throwable t) {
            log(Log.WARN, TAG, "DocumentsUI sort patch unavailable for " + packageName, t);
        }
    }

    private static Method findDocumentsUiSortIdResolver(ClassLoader classLoader) {
        try {
            // Material 3 builds remap resource-backed sort dimensions when creating the model.
            Class<?> config = Class.forName(
                    "com.android.documentsui.util.Material3Config", false, classLoader);
            return config.getMethod("getRes", int.class);
        } catch (ClassNotFoundException | NoSuchMethodException ignored) {
            return null;
        }
    }

    private static int resolveDocumentsUiSortId(Method resolver, int id)
            throws ReflectiveOperationException {
        return resolver == null ? id : (int) resolver.invoke(null, id);
    }

    private static int readSortConstant(Class<?> owner, String name, int inlinedValue)
            throws IllegalAccessException {
        try {
            return owner.getField(name).getInt(null);
        } catch (NoSuchFieldException ignored) {
            return inlinedValue;
        }
    }

    private Method method(Class<?> owner, String name, Class<?>... types) {
        try {
            return owner.getDeclaredMethod(name, types);
        } catch (Throwable t) {
            log(Log.DEBUG, TAG, "Method unavailable: " + owner.getName() + "#" + name, t);
            return null;
        }
    }

    private void safeIntentHook(String name, Method method) {
        if (method == null) return;
        try {
            hook(method).intercept(chain -> {
                try {
                    Object arg = chain.getArg(0);
                    if (arg instanceof Intent intent) patchIntent(intent);
                } catch (Throwable t) {
                    log(Log.WARN, TAG, "Picker callback failed; using original intent: " + name, t);
                }
                return chain.proceed();
            });
        } catch (Throwable t) {
            log(Log.WARN, TAG, "Skip hook " + name, t);
        }
    }

    private void patchIntent(Intent intent) {
        SharedPreferences prefs = remotePreferencesOrNull();
        if (prefs == null || !prefs.getBoolean("enabled", true)) return;
        String action = intent.getAction();
        boolean openDocument = Intent.ACTION_OPEN_DOCUMENT.equals(action);
        boolean getContent = Intent.ACTION_GET_CONTENT.equals(action);
        boolean tree = Intent.ACTION_OPEN_DOCUMENT_TREE.equals(action);
        boolean create = Intent.ACTION_CREATE_DOCUMENT.equals(action);
        if (!openDocument && !getContent && !tree && !create) return;

        if (hookBoolean(prefs, "local_only", "localOnly", false)) {
            intent.putExtra(Intent.EXTRA_LOCAL_ONLY, true);
        }
        if ((openDocument || getContent) && hookBoolean(prefs, "allow_multiple", "allowMultiple", false)) {
            intent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        }
        String initialUri = hookString(prefs, "initial_uri", "initialUri", null);
        if ((openDocument || tree || create) && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                && initialUri != null && !initialUri.isBlank()) {
            try {
                Uri uri = Uri.parse(initialUri);
                if ("content".equalsIgnoreCase(uri.getScheme())) {
                    intent.putExtra(DocumentsContract.EXTRA_INITIAL_URI, uri);
                }
            } catch (Throwable t) {
                log(Log.WARN, TAG, "Invalid initial URI; keeping system default", t);
            }
        }
    }

    /** New feature writes one atomic JSON payload; legacy preferences remain readable. */
    private JSONObject featureConfig(SharedPreferences prefs) {
        try {
            return new JSONObject(prefs.getString("config", "{}"));
        } catch (Throwable ignored) {
            return new JSONObject();
        }
    }

    private boolean hookBoolean(SharedPreferences prefs, String legacy, String modern, boolean fallback) {
        JSONObject json = featureConfig(prefs);
        if (json.has(modern)) return json.optBoolean(modern, fallback);
        try { return prefs.getBoolean(legacy, fallback); } catch (Throwable ignored) { return fallback; }
    }

    private String hookString(SharedPreferences prefs, String legacy, String modern, String fallback) {
        JSONObject json = featureConfig(prefs);
        if (json.has(modern)) return json.optString(modern, fallback);
        try { return prefs.getString(legacy, fallback); } catch (Throwable ignored) { return fallback; }
    }

    private SharedPreferences remotePreferencesOrNull() {
        try {
            return getRemotePreferences(PREFS);
        } catch (Throwable t) {
            log(Log.WARN, TAG, "Remote preferences unavailable; patch skipped", t);
            return null;
        }
    }

    private void runSafely(String operation, Runnable action) {
        try {
            action.run();
        } catch (Throwable t) {
            try { log(Log.WARN, TAG, operation + " failed safely", t); } catch (Throwable ignored) { }
        }
    }

    @Override public boolean onHotReloading(@NonNull HotReloadingParam param) { return true; }

    @Override public void onHotReloaded(@NonNull HotReloadedParam param) {
        try {
            param.getOldHookHandles().forEach(handle -> {
                try { handle.unhook(); } catch (Throwable t) {
                    log(Log.WARN, TAG, "Old YFiles hook could not be removed", t);
                }
            });
        } catch (Throwable t) {
            log(Log.WARN, TAG, "YFiles hot-reload cleanup failed safely", t);
        } finally {
            installed.clear();
        }
    }
}
