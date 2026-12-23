package com.yagay.ysuite.pilot;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import com.yagay.common.sdk.plugin.YCapabilityProtocol;
import com.yagay.common.sdk.plugin.YCapabilityRoutePlan;
import com.yagay.common.sdk.plugin.YCapabilityProtocol.Selection;
import com.yagay.common.sdk.plugin.YCapabilityProtocol.Token;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Same-signed pilot extensions only. No fixed extension-discovery package list. */
final class PilotCatalog {
    static final String ENTRY = "com.yagay.ycommon.CAPABILITY_EXTENSION";
    static final Token OBSERVE = YCapabilityProtocol.parseToken("hook:pilot.observe@1");
    static final Token ROOT_PROBE = YCapabilityProtocol.parseToken("root:pilot.identity@1");
    private static final Set<Token> SUPPORTED = Set.of(OBSERVE,ROOT_PROBE);
    private static final String FIXTURE_SAMPLE = "fixture.sample";
    private static final Map<Token,YCapabilityRoutePlan.Adapter> HOOK_ADAPTERS = Map.of(
            OBSERVE,new YCapabilityRoutePlan.Adapter(FIXTURE_SAMPLE,YCapabilityRoutePlan.Access.OBSERVE));
    record Plugin(String pkg, String label, long installedAt, String version, Set<Token> declares) {}
    private final Context context;
    private final PackageManager pm;
    private final SharedPreferences prefs;

    PilotCatalog(Context c) {
        context=c.getApplicationContext(); pm=context.getPackageManager();
        prefs=context.getSharedPreferences("capability_pilot",Context.MODE_PRIVATE);
    }
    List<Plugin> installed() {
        var accepted = new ArrayList<Plugin>();
        var seen = new HashSet<String>();
        for (var entry : pm.queryIntentActivities(new Intent(ENTRY),PackageManager.MATCH_DEFAULT_ONLY)) {
            var a=entry.activityInfo;
            if (a==null || !a.enabled || !a.exported || a.applicationInfo==null || !a.applicationInfo.enabled ||
                    !seen.add(a.packageName) || context.getPackageName().equals(a.packageName) ||
                    pm.checkSignatures(context.getPackageName(),a.packageName)!=PackageManager.SIGNATURE_MATCH) continue;
            try {
                var info=pm.getPackageInfo(a.packageName,0);
                var metadata=pm.getApplicationInfo(a.packageName,PackageManager.GET_META_DATA).metaData;
                if (metadata==null) continue;
                var declarations=YCapabilityProtocol.parse(metadata.getString(YCapabilityProtocol.DECLARATION));
                accepted.add(new Plugin(a.packageName,a.loadLabel(pm).toString(),info.firstInstallTime,info.versionName,declarations));
            } catch (IllegalArgumentException | PackageManager.NameNotFoundException ignored) { /* fail closed */ }
        }
        accepted.sort(Comparator.comparing(Plugin::pkg));
        return List.copyOf(accepted);
    }
    private String key(Plugin plugin) { return "grant:" + plugin.pkg + ":" + plugin.installedAt; }
    Selection selection(Plugin plugin) {
        Set<Token> approved=new HashSet<>();
        for(var wire:prefs.getStringSet(key(plugin),Set.of())) {
            try { approved.add(YCapabilityProtocol.parseToken(wire)); } catch(IllegalArgumentException ignored) {}
        }
        return YCapabilityProtocol.partition(plugin.declares,SUPPORTED,approved);
    }
    synchronized void grant(String pkg, long installedAt, Token token, boolean enabled) {
        for (var plugin:installed()) {
            if (!plugin.pkg.equals(pkg) || plugin.installedAt!=installedAt || !SUPPORTED.contains(token)
                    || !plugin.declares.contains(token)) continue;
            String key=key(plugin);
            var approvals=new HashSet<>(prefs.getStringSet(key,Set.of()));
            if(enabled) approvals.add(token.wire()); else approvals.remove(token.wire());
            prefs.edit().putStringSet(key,approvals).apply();
            return;
        }
    }
    boolean rootAllowed(String pkg,long installedAt) {
        return installed().stream().anyMatch(p->p.pkg.equals(pkg) && p.installedAt==installedAt
                && selection(p).enabled().contains(ROOT_PROBE));
    }
    List<String> observers() {
        var active = new ArrayList<YCapabilityRoutePlan.Lease>();
        for (var plugin:installed()) {
            if (selection(plugin).enabled().contains(OBSERVE)) {
                active.add(new YCapabilityRoutePlan.Lease(plugin.pkg(),OBSERVE));
            }
        }
        var route=YCapabilityRoutePlan.compile(HOOK_ADAPTERS,active).routes().get(FIXTURE_SAMPLE);
        return route==null?java.util.Collections.emptyList():route.observers().stream()
                .map(YCapabilityRoutePlan.Lease::installation).collect(java.util.stream.Collectors.toList());
    }
}
