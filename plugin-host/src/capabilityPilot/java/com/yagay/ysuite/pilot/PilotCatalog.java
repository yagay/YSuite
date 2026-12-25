package com.yagay.ysuite.pilot;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import com.yagay.common.sdk.plugin.YCapabilityProtocol;
import com.yagay.common.sdk.plugin.YCapabilityGrantPolicy;
import com.yagay.common.sdk.plugin.YCapabilityGrantPolicy.Decision;
import com.yagay.common.sdk.plugin.YCapabilityGrantPolicy.Identity;
import com.yagay.common.sdk.plugin.YCapabilityGrantPolicy.Revision;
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
    static final String NFC_STATUS_PACKAGE = "com.yagay.YNFC.hostedtest";
    private static final Set<String> STANDARD_UI_PACKAGES = Set.of(
            "com.yagay.yfiles.hostedtest", "com.yagay.ydownload.hostedtest");
    private static final String STANDARD_UI_ONLY = "com.yagay.ysuite.STANDARD_UI_ONLY";
    private static final String NFC_STATUS_ONLY = "com.yagay.ysuite.NFC_STATUS_ONLY";
    private static final String MANAGED_STATUS_ONLY = "com.yagay.ysuite.MANAGED_STATUS_ONLY";
    private static final Set<String> MANAGED_STATUS_PACKAGES = Set.of(
            "com.yagay.YEntryCleaner.hostedtest",
            "com.yagay.YFloat.hostedtest",
            "com.yagay.YMiniGuard.hostedtest",
            "com.yagay.YNotify.hostedtest",
            "com.yagay.ypower.hostedtest");
    static boolean managedStatusOnly(String pkg) { return MANAGED_STATUS_PACKAGES.contains(pkg); }
    static final String ENTRY = "com.yagay.ycommon.CAPABILITY_EXTENSION";
    static final Token OBSERVE = YCapabilityProtocol.parseToken("hook:pilot.observe@1");
    static final Token ROOT_PROBE = YCapabilityProtocol.parseToken("root:pilot.identity@1");
    static final Token YPARAM_TEXT=YCapabilityProtocol.parseToken(YParamTextScale.CAPABILITY);
    static final Token YDIAG_SUMMARY=YCapabilityProtocol.parseToken(YDiagSnapshot.CAPABILITY);
    static final Token YDIAG_RESUME=YCapabilityProtocol.parseToken(YDiagResumeLease.CAPABILITY);
    static final Token YTASK_MEMORY=YCapabilityProtocol.parseToken(YTaskMemory.CAPABILITY);
    private static final Set<Token> SUPPORTED = Set.of(OBSERVE, ROOT_PROBE, YPARAM_TEXT, YDIAG_SUMMARY, YDIAG_RESUME, YTASK_MEMORY);
    private static final Map<Token,YCapabilityRoutePlan.Adapter> YPARAM_ADAPTERS=Map.of(
            YPARAM_TEXT,new YCapabilityRoutePlan.Adapter(YParamTextScale.RESOURCE,YCapabilityRoutePlan.Access.MUTATE));
    private static final String FIXTURE_SAMPLE = "fixture.sample";
    private static final Map<Token,YCapabilityRoutePlan.Adapter> HOOK_ADAPTERS = Map.of(
            OBSERVE,new YCapabilityRoutePlan.Adapter(FIXTURE_SAMPLE,YCapabilityRoutePlan.Access.OBSERVE));
    private static final Object GRANT_LOCK = new Object();
    record Plugin(String pkg,String label,Revision revision,String version,Set<Token> declares) {}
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
                var info=pm.getPackageInfo(a.packageName,PackageManager.GET_SIGNING_CERTIFICATES);
                var signers=info.signingInfo==null?null:info.signingInfo.getApkContentsSigners();
                if(signers==null||signers.length!=1)continue;
                var identity=new Identity(a.packageName,sha256(signers[0].toByteArray()),info.firstInstallTime);
                var revision=new Revision(identity,info.getLongVersionCode(),info.lastUpdateTime);
                var metadata=pm.getApplicationInfo(a.packageName,PackageManager.GET_META_DATA).metaData;
                if (metadata==null) continue;
                boolean uiOnly = STANDARD_UI_PACKAGES.contains(a.packageName) && metadata.getBoolean(STANDARD_UI_ONLY)
                        && (a.packageName + ".HostedCapabilityEntry").equals(a.name)
                        && (context.getPackageName() + ".OBSERVE").equals(a.permission)
                        && !metadata.containsKey(YCapabilityProtocol.DECLARATION);
                Set<Token> declarations = uiOnly ? Set.of()
                        : YCapabilityProtocol.parse(metadata.getString(YCapabilityProtocol.DECLARATION));
                var latest=pm.getPackageInfo(a.packageName,0);
                if(latest.firstInstallTime!=info.firstInstallTime||latest.getLongVersionCode()!=info.getLongVersionCode()
                        ||latest.lastUpdateTime!=info.lastUpdateTime)continue;
                accepted.add(new Plugin(a.packageName,a.loadLabel(pm).toString(),revision,info.versionName,declarations));
            } catch (IllegalArgumentException | PackageManager.NameNotFoundException ignored) { /* fail closed */ }
        }
        var statusPackages = new HashSet<>(MANAGED_STATUS_PACKAGES);
        statusPackages.add(NFC_STATUS_PACKAGE);
        for (String pkg : statusPackages) {
            var status = statusOnly(pkg);
            if (status != null && accepted.stream().noneMatch(p -> pkg.equals(p.pkg()))) accepted.add(status);
        }
        accepted.sort(Comparator.comparing(Plugin::pkg));
        return List.copyOf(accepted);
    }
    /** The optional status-only trial has no Activity, launcher, Hook declaration or Root grant. */
    private Plugin statusOnly(String pkg) {
        if (!com.yagay.common.sdk.plugin.YManagedPageWire.available(context, pkg)) return null;
        try {
            var provider = pm.resolveContentProvider(pkg + ".ycommon.managed-page", 0);
            var permission = context.getPackageName() + ".OBSERVE";
            if (provider == null || !permission.equals(provider.readPermission) ||
                    !permission.equals(provider.writePermission)) return null;
            var info = pm.getPackageInfo(pkg, PackageManager.GET_SIGNING_CERTIFICATES);
            var signers = info.signingInfo == null ? null : info.signingInfo.getApkContentsSigners();
            var app = pm.getApplicationInfo(pkg, PackageManager.GET_META_DATA);
            if (signers == null || signers.length != 1 || !app.enabled || app.metaData == null
                    || !app.metaData.getBoolean(NFC_STATUS_PACKAGE.equals(pkg) ? NFC_STATUS_ONLY : MANAGED_STATUS_ONLY)
                    || app.metaData.containsKey(YCapabilityProtocol.DECLARATION)) return null;
            var revision = new Revision(new Identity(pkg, sha256(signers[0].toByteArray()), info.firstInstallTime),
                    info.getLongVersionCode(), info.lastUpdateTime);
            return new Plugin(pkg, app.loadLabel(pm).toString(), revision, info.versionName, Set.of());
        } catch (PackageManager.NameNotFoundException | RuntimeException ignored) { return null; }
    }
    private static String sha256(byte[] cert) {
        try {
            byte[] bytes=java.security.MessageDigest.getInstance("SHA-256").digest(cert);
            StringBuilder out=new StringBuilder(64);
            for(byte b:bytes) out.append(Character.forDigit((b&0xf0)>>>4,16)).append(Character.forDigit(b&0xf,16));
            return out.toString();
        } catch(java.security.NoSuchAlgorithmException impossible) { throw new IllegalStateException(impossible); }
    }

    private String key(Plugin p) {
        Identity id=p.revision().identity();
        return "grant.v2:" + id.packageName() + ":" + id.firstInstalledMs() + ":" + id.approvedSigner();
    }
    private Decision stored(Plugin plugin) {
        String key=key(plugin);
        long version=prefs.getLong(key+".version",0), updated=prefs.getLong(key+".updated",0);
        if(version==0 || updated<plugin.revision().identity().firstInstalledMs())return null;
        Set<Token> approved=new HashSet<>();
        for(var wire:prefs.getStringSet(key,Set.of())) {
            try { approved.add(YCapabilityProtocol.parseToken(wire)); } catch(IllegalArgumentException ignored) {}
        }
        return new Decision(true,new Revision(plugin.revision().identity(),version,updated),approved);
    }
    private void store(Plugin p,Decision d) {
        var wire=new HashSet<String>();
        for (Token cap:d.approved())wire.add(cap.wire());
        String key=key(p);
        prefs.edit().putStringSet(key,wire).putLong(key+".version",d.revision().versionCode())
                .putLong(key+".updated",d.revision().lastUpdatedMs()).apply();
    }
    private Set<Token> eligible(Plugin p) {
        var out=new HashSet<>(p.declares());
        out.retainAll(SUPPORTED);
        if (!YDiagSnapshot.PKG.equals(p.pkg())) {
            out.remove(YDIAG_SUMMARY);
            out.remove(YDIAG_RESUME);
        }
        if(!YTaskMemory.PACKAGE.equals(p.pkg()))out.remove(YTASK_MEMORY);
        return out;
    }
    private Decision reconcile(Plugin p) {
        Decision previous=stored(p);
        Decision next=YCapabilityGrantPolicy.reconcile(previous,p.revision(),eligible(p));
        if(next.accepted()&&!next.equals(previous))store(p,next);
        return next;
    }
    Selection selection(Plugin plugin) {
        synchronized(GRANT_LOCK) {
            return YCapabilityProtocol.partition(plugin.declares,eligible(plugin),reconcile(plugin).approved());
        }
    }
    void grant(Revision expected,Token token,boolean enabled) {
        synchronized(GRANT_LOCK) {
            for (var plugin:installed()) {
                if (!plugin.revision().equals(expected))continue;
                Decision next=YCapabilityGrantPolicy.setApproved(reconcile(plugin),plugin.revision(),eligible(plugin),token,enabled);
                if(next.accepted())store(plugin,next);
                return;
            }
        }
    }
    boolean rootAllowed(Revision expected) {
        return installed().stream().anyMatch(p->p.revision().equals(expected) && selection(p).enabled().contains(ROOT_PROBE));
    }
    boolean diagAllowed(Revision expected) {
        return diagAllowed(expected,YDIAG_SUMMARY);
    }
    boolean diagAllowed(Revision expected,Token token) {
        return (YDIAG_SUMMARY.equals(token) || YDIAG_RESUME.equals(token)) &&
                YDiagSnapshot.PKG.equals(expected.identity().packageName()) &&
                installed().stream().anyMatch(p -> p.revision().equals(expected)
                        && selection(p).enabled().contains(token));
    }
    Revision taskMemoryRevision() {
        try{pm.getApplicationInfo(YTaskMemory.LEGACY,0);return null;}
        catch(PackageManager.NameNotFoundException absent){ /* Old entry is not installed. */ }
        catch(RuntimeException unknown){return null;}
        return installed().stream().filter(p->YTaskMemory.PACKAGE.equals(p.pkg())
                &&selection(p).enabled().contains(YTASK_MEMORY)).map(Plugin::revision).findFirst().orElse(null);
    }
    boolean taskMemoryAllowed(Revision expected) {
        return expected!=null&&expected.equals(taskMemoryRevision());
    }
    private YCapabilityRoutePlan.Route fontRoute(List<Plugin> plugins) {
        var leases=new ArrayList<YCapabilityRoutePlan.Lease>();
        for(var p:plugins)if(selection(p).enabled().contains(YPARAM_TEXT))
            leases.add(new YCapabilityRoutePlan.Lease(p.pkg(),YPARAM_TEXT));
        return YCapabilityRoutePlan.compile(YPARAM_ADAPTERS,leases).routes().get(YParamTextScale.RESOURCE);
    }
    private String fontKey(Plugin p) {
        return key(p)+".font:"+p.revision().versionCode()+":"+p.revision().lastUpdatedMs();
    }
    boolean changeFontScale(String caller,int percent) {
        if(YParamTextScale.parse(percent)<0)return false;
        synchronized(GRANT_LOCK) {
            var plugins=installed();
            var route=fontRoute(plugins);
            if(route==null||route.writer()==null||!route.writer().installation().equals(caller))return false;
            for(var p:plugins)if(p.pkg().equals(caller)) {
                prefs.edit().putInt(fontKey(p),percent).apply();
                return true;
            }
            return false;
        }
    }
    int currentFontScale() {
        synchronized(GRANT_LOCK) {
            var plugins=installed();
            var route=fontRoute(plugins);
            if(route==null||route.writer()==null)return 0;
            for(var p:plugins)if(p.pkg().equals(route.writer().installation())) {
                int percent=YParamTextScale.parse(prefs.getInt(fontKey(p),0));
                return percent<0?0:percent;
            }
            return 0;
        }
    }
    int currentRealYParamScale() {
        synchronized(GRANT_LOCK) {
            var plugins=installed();
            var route=fontRoute(plugins);
            if(route==null||route.writer()==null||!PilotProvider.YPARAM.equals(route.writer().installation()))return 0;
            for(var p:plugins)if(p.pkg().equals(PilotProvider.YPARAM)) {
                return Math.max(0,YParamTextScale.parse(prefs.getInt(fontKey(p),0)));
            }
            return 0;
        }
    }
    boolean hasFontConflict(){
        synchronized(GRANT_LOCK) {
            var route=fontRoute(installed());
            return route!=null&&!route.blockedWriters().isEmpty();
        }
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
