#!/usr/bin/env python3
"""Verify the standalone manager does not embed Xposed or legacy shared runtime modules."""
import json
import re
import xml.etree.ElementTree as ET
from pathlib import Path
root = Path(__file__).resolve().parent.parent
host = root / "plugin-host"
assert not (host / "src/main/assets/plugins.json").exists(), "fixed plugin catalog is forbidden"
ns = "{http://schemas.android.com/apk/res/android}"
manifest = ET.parse(host / "src/main/AndroidManifest.xml").getroot()
assert {p.get(ns+"name") for p in manifest.findall("queries/package")} == {"com.yagay.YBrowser", "com.yagay.yfiles.capability", "com.yagay.ydownload.capability", "com.yagay.ynotify.capability", "com.yagay.ynfc.capability", "com.yagay.yfiles.embeddingtest"}, "Only the optional browser and known capability packs are explicitly queried"
assert any(a.get(ns+"name") == "com.yagay.ycommon.PLUGIN_ENTRY" for a in manifest.findall("queries/intent/action"))
assert any(a.get(ns+"name") == "com.yagay.ycommon.MANAGER_ENTRY" for a in manifest.findall("application/activity/intent-filter/action"))
assert {p.get(ns+"name") for p in manifest.findall("uses-permission")}=={
    "android.permission.INTERNET", "android.permission.REQUEST_INSTALL_PACKAGES", "android.permission.REQUEST_DELETE_PACKAGES", "android.permission.POST_NOTIFICATIONS",
    "android.permission.FOREGROUND_SERVICE", "android.permission.FOREGROUND_SERVICE_DATA_SYNC",
    "${applicationId}.MANAGED_PAGE", "android.permission.QUERY_ALL_PACKAGES",
}, "only selected installer permissions and the manager's signed page permission"
assert [(p.get(ns+"name"),p.get(ns+"protectionLevel")) for p in manifest.findall("permission")]==[
    ("${applicationId}.MANAGED_PAGE","signature")
]

assert any(m.get(ns+"name")=="com.yagay.ycommon.LOCALE_HOST" and m.get(ns+"value")=="true" for m in manifest.findall("application/meta-data"))
services={s.get(ns+"name"):s for s in manifest.findall("application/service")
          if s.get("{http://schemas.android.com/tools}node") != "remove"}
listener = services.pop("com.yagay.YNotify.collector.NotificationCaptureService")
assert listener.get(ns+"permission") == "android.permission.BIND_NOTIFICATION_LISTENER_SERVICE"
assert listener.get(ns+"exported") == "true"
assert set(services)=={".hub.HubDownloadService","com.yagay.YagaYHub.ArtifactDownloadService"}
assert all(s.get(ns+"exported")=="false" and s.get(ns+"foregroundServiceType")=="dataSync" for s in services.values())
providers = {p.get(ns+"name"):p for p in manifest.findall("application/provider")
             if p.get("{http://schemas.android.com/tools}node")!="remove"}
assert len(providers)==2
installer=providers["androidx.core.content.FileProvider"]
assert installer.get(ns+"exported")=="false" and installer.get(ns+"grantUriPermissions")=="true"
paths=ET.parse(host / "src/main/res/xml/hub_apk_paths.xml").getroot()
assert [(p.tag,p.get("path")) for p in paths]==[("files-path","hub-artifacts/installer/")]
provider=providers["com.yagay.common.sdk.locale.YLocaleHostProvider"]
assert provider.get(ns+"name")=="com.yagay.common.sdk.locale.YLocaleHostProvider"
assert provider.get(ns+"authorities")=="${applicationId}.ycommon.locale"
assert provider.get(ns+"exported")=="true" and provider.get(ns+"grantUriPermissions")=="false"
standalone = ET.parse(root / "standalone/host/src/main/AndroidManifest.xml").getroot()
entries = standalone.findall("application/activity")
assert any(a.get(ns+"name")=="com.yagay.ycommon.PLUGIN_ENTRY" for entry in entries for a in entry.findall("intent-filter/action"))
assert not list((host / "src/main").rglob("java_init.list"))
gradle = (host / "build.gradle.kts").read_text()
assert set(re.findall(r'implementation\(project\("([^"]+)"\)\)', gradle))=={
    ":next:feature:yfiles:impl", ":next:feature:ydownload:impl", ":ynotify-original", ":next:feature:ynfc:foreground", ":next:core:platform:api", ":next:core:ui", ":next:core:logging:api", ":next:core:logging:android", ":ui"
}, "Only reviewed original feature modules may be added to the host"
tools = "{http://schemas.android.com/tools}"
assert all(n.get(tools+"node")=="remove" for n in manifest.findall("application/receiver"))
assert any(p.get(ns+"name")=="android.permission.QUERY_ALL_PACKAGES" and p.get(tools+"node")=="remove"
           for p in manifest.findall("uses-permission"))
assert gradle.count("libxposed")==2 and 'if (capabilityPilot) add("debugCompileOnly","io.github.libxposed:api:102.0.0")' in gradle
settings_gradle = (host / "settings.gradle.kts").read_text()
assert re.search(r'exclusiveContent\s*\{.*?filter\s*\{\s*includeGroup\("com\.yagay\.ycommon"\)', settings_gradle, re.S), "Pinned YCommon must resolve only from the SDK repository"
lock = json.loads((host / "ycommon.lock.json").read_text())
assert re.fullmatch("[0-9a-f]{40}",lock["commit"])
assert re.fullmatch(r"[0-9]+\.[0-9]+\.[0-9]+", lock["version"])
assert 'file("ycommon.lock.json")' in gradle and 'common-bom:$commonVersion' in gradle
source=(host/"src/main/java/com/yagay/ysuite/plugins/PluginHostActivity.kt").read_text()
assert "YWindowInsets.install(window,root)" in source
assert "setOnApplyWindowInsetsListener" not in source
assert "discoverDeclared()" in source and "discover(known)" not in source and 'assets.open("plugins.json")' not in source
assert "planDiscovered(discovered)" in source and "readProcessStatus(plugin)" in source
settings = source.split("            3 -> {", 1)[1].split("    private fun languageLabel", 1)[0]
card = source.split("    private fun row(", 1)[1].split("    private fun open(", 1)[0]
assert re.search(r"val card = ui\.card\(content\)\s+card\.addView\(ui\.actionRow\(getString\(R\.string\.plugin_desktop_icon\)", settings), "Settings must expose desktop icon management even when no plugin supports it"
assert "showLauncherIconList()" in settings and "launcherIcons" not in card, "Replace per-card toggles with a single manager entry"
assert "CheckBox(this)" in source and "R.string.plugin_icon_unavailable" in source and "R.string.plugin_icon_empty" in source
assert re.search(r"isChecked = !shown\b",source), "Checked means hidden, not shown"
assert "val requestedShown = !isChecked" in source and "requestLauncherIcon(pkg,shown,requestedShown)" in source
home = source.split("        when(page) {",1)[1].split("            1 -> {",1)[0]
assert "0 -> renderHome()" in home, "Home should have a layout distinct from plugin management"
assert 'prefs.getString("home_layout","grid")' in source and '.putString("home_layout",choice)' in source
assert 'R.string.home_layout_grid' in source and 'R.string.home_layout_list' in source
assert "installed.chunked(2)" in source and "setOnClickListener { open(plugin) }" in source
assert "YPluginLauncherIcons.manageable" in source and "YPluginLauncherIcons.request" in source
assert "common-services" in gradle and "common-hook" not in gradle and "common-dexkit" not in gradle
print("Plugin-only host contracts passed: declaration discovery, no project catalog, no Hook runtime")

def locale_inventory(path):
    result = {}
    for item in ET.parse(path).getroot().findall("string"):
        name = item.attrib["name"]
        value = "".join(item.itertext()).strip()
        assert name not in result and value, (path, name)
        result[name] = sorted(re.findall(r"%[0-9]+\$[sd]", value))
    return result
res=host / "src/main/res"
default=locale_inventory(res/"values/strings.xml")
for locale in ("b+zh+Hans","b+zh+Hant","zh-rCN","ja","ko","de","fr","es","pt","ru"):
    assert locale_inventory(res/("values-"+locale)/"strings.xml")==default, locale
print(f"Host localization coverage: {len(default)} keys in 10 languages")

# New GitHub screens have English fallback wherever no translation is shipped.
hub_default=locale_inventory(res/"values/hub_strings.xml")
for locale in ("b+zh+Hans","b+zh+Hant","zh-rCN"):
    assert locale_inventory(res/("values-"+locale)/"hub_strings.xml")==hub_default, locale
# The internal Hub uses Compose, but still exposes no launcher of its own.
assert gradle.count('id("org.jetbrains.kotlin.plugin.compose")') == 1
notify_routes = {"com.yagay.YNotify.ui." + cls for cls in ("MainActivity", "AppHistoryActivity", "EventDetailActivity")}
activities={a.get(ns+"name"):a for a in manifest.findall("application/activity") if a.get(tools+"node")!="remove"}
assert set(activities)=={".PluginHostActivity",".ManagedPluginPageActivity",".ManagedFilesActivity",".SuiteFilesCapabilityActivity",".SuiteDownloadCapabilityActivity",".SuiteNfcCapabilityActivity",".FilesEmbeddingActivity",".hub.HubWebReturnActivity","com.yagay.YagaYHub.HubActivity"} | notify_routes
for route_name in (".ManagedPluginPageActivity", ".ManagedFilesActivity", ".SuiteFilesCapabilityActivity", ".SuiteDownloadCapabilityActivity", ".SuiteNfcCapabilityActivity", ".FilesEmbeddingActivity", "com.yagay.YagaYHub.HubActivity", *notify_routes):
    assert activities[route_name].get(ns+"exported")=="false"
    assert not activities[route_name].findall("intent-filter")

callback=activities[".hub.HubWebReturnActivity"]
assert callback.get(ns+"enabled")=="${ysuitePrivateWebLogin}" and callback.get(ns+"noHistory")=="true"
route=callback.find("intent-filter/data")
assert route is not None and route.get(ns+"scheme")=="ysuite-private-github" and route.get(ns+"path")=="/complete"
assert 'manifestPlaceholders["ysuitePrivateWebLogin"] = privateWebLogin.toString()' in gradle
assert '"Private GitHub web login is not allowed in CI"' in gradle
assert sum(1 for item in activities.values() if any(n.get(ns+"name")=="android.intent.category.LAUNCHER" for n in item.findall("intent-filter/category"))) == 1
lifecycle_default=locale_inventory(res/"values/lifecycle_strings.xml")
for locale in ("b+zh+Hans","b+zh+Hant","zh-rCN"):
    assert locale_inventory(res/("values-"+locale)/"lifecycle_strings.xml")==lifecycle_default, locale
print(f"Native Hub strings: {len(hub_default)} mapped keys; one Suite launcher")

hub_pages = (host / "src/main/java/com/yagay/ysuite/plugins/hub/HubPages.kt").read_text()
project_details = hub_pages.split("    private fun details(",1)[1].split("    private fun chooseTarget(",1)[0]
assert "projectDialog(repo,body)" in project_details, "Project actions must use the themed dialog shell"
assert "setTitle(repo).setView(scroll)" not in project_details, "Do not wrap Common cards in the raw platform dialog shell"
shell = hub_pages.split("    private fun projectDialog(",1)[1].split("    private fun chooseTarget(",1)[0]
assert "theme.card(" in shell and "theme.label(" in shell and "theme.action(" in shell
assert "body.setPadding" in shell and "ScrollView(" in shell


# The pilot never modifies the regular host APK or exposes a Root method to plugins.
pilot = host / "src/capabilityPilot"
pilot_manifest=ET.parse(pilot/"AndroidManifest.xml").getroot()
assert all(activity.get(ns+"exported")=="false" for activity in pilot_manifest.findall("application/activity"))
assert set((pilot/"resources/META-INF/xposed/scope.list").read_text().splitlines())=={
    "com.yagay.ysuite.capabilityfixture.alpha","com.yagay.ysuite.capabilityfixture.beta"
}
broker_dir=pilot/"java/com/yagay/ysuite/pilot"
provider=(broker_dir/"PilotProvider.java").read_text()
root_action=(broker_dir/"PilotActivity.java").read_text()
assert '"active".equals(method)' in provider and '"observed".equals(method)' in provider
assert "Binder.getCallingUid()" in provider and "ProcessBuilder" not in provider
assert root_action.count('new ProcessBuilder("su","-c","id -u")')==1
assert "catalog.rootAllowed(" in root_action and "confirmProbe(" in root_action

scoped_app=(broker_dir/"PilotScopeService.java").read_text()
assert ".getScope()" in scoped_app and ".requestScope(" not in scoped_app and ".removeScope(" not in scoped_app
assert "FLAG_SYSTEM" in scoped_app and "legacyInstalled" in scoped_app
