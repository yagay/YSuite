"""Exercise real candidate APKs on the isolated ysuite_page_smoke Android AVD."""
import argparse
import re
import subprocess
import time
from xml.etree import ElementTree as ET

HOST = "com.yagay.YSuite.capabilitypilot"


def matching_center(tree, names):
    for node in tree.iter("node"):
        if node.get("package") != HOST:
            continue
        if node.get("text") not in names and node.get("content-desc") not in names:
            continue
        b = re.fullmatch(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]", node.get("bounds", ""))
        if b:
            x1, y1, x2, y2 = map(int, b.groups())
            if x1 < x2 and y1 < y2:
                return (x1+x2)//2, (y1+y2)//2
    return None


def matches_row_value(tree, labels, values):
    # Common lays out each field's title and value as sibling TextViews.
    # Don't accept a matching value from another row or another package.
    for parent in tree.iter("node"):
        if parent.get("package") != HOST:
            continue
        text = {child.get("text") for child in parent.findall("node")
                if child.get("package") == HOST}
        if text.intersection(labels) and text.intersection(values):
            return True
    return False


FIXTURES = {
    "YEntryCleaner": ("com.yagay.YEntryCleaner.hostedtest", "rules_local",
        '<set name="components"><string>fixture.one</string><string>fixture.two</string></set>',
        ("2",)),
    "YFloat": ("com.yagay.YFloat.hostedtest", "yfloat_float",
        '<boolean name="edge_snap_enabled" value="false"/>', ("Off", "关闭")),
    "YMiniGuard": ("com.yagay.YMiniGuard.hostedtest", "guard_local",
        '<boolean name="media_bridge_enabled" value="false"/>', ("Off", "关闭")),
    "YNotify": ("com.yagay.YNotify.hostedtest", "capture_policy",
        '<set name="ignored_packages"><string>fixture.one</string></set>', ("1",)),
    "YPower": ("com.yagay.ypower.hostedtest", "ypower_local",
        '<string name="enabledPackages">["fixture.one","fixture.two","fixture.two","fixture.three"]</string>',
        ("3",)),
}


def main():
    p = argparse.ArgumentParser()
    p.add_argument("--serial", required=True)
    args = p.parse_args()
    if not re.fullmatch(r"emulator-\d+", args.serial):
        p.error("This smoke test supports only the isolated Android emulator.")

    def adb(*cmd):
        return subprocess.check_output(["adb", "-s", args.serial, *cmd], text=True, timeout=25).strip()

    if adb("emu", "avd", "name").splitlines()[0] != "ysuite_page_smoke":
        raise RuntimeError("Unexpected emulator. No actions taken.")

    # This command writes only the known independent debug fixtures on the
    # fresh AVD verified above. Do not read or contact an installed user app.
    for pkg, pref, fields, _ in FIXTURES.values():
        adb("shell", "run-as", pkg, "mkdir", "-p", "shared_prefs")
        subprocess.run(["adb", "-s", args.serial, "shell", "-T",
            f"run-as {pkg} sh -c 'cat > shared_prefs/{pref}.xml'"],
            input='<?xml version="1.0" encoding="utf-8"?><map>'+fields+'</map>',
            text=True, check=True, timeout=25)

    def wait_label(names, scroll=False, values=None):
        observed = set()
        packages = set()
        for i in range(15 if scroll else 8):
            try:
                adb("shell", "uiautomator", "dump", "/data/local/tmp/ysuite_page_smoke.xml")
                tree = ET.fromstring(adb("shell", "cat", "/data/local/tmp/ysuite_page_smoke.xml"))
                for node in tree.iter("node"):
                    owner = node.get("package", "")
                    if owner:
                        packages.add(owner)
                    if owner == HOST:
                        label = node.get("text") or node.get("content-desc")
                        if label:
                            observed.add(label[:100])
                center = matching_center(tree, names)
                if center and (values is None or matches_row_value(tree, names, values)):
                    return center
            except (ET.ParseError, subprocess.CalledProcessError) as error:
                print(f"UI hierarchy unavailable: {error}", flush=True)
            if scroll and i > 0:
                adb("shell", "input", "swipe", "300", "1340", "300", "460", "350")
            time.sleep(.4)
        focus = [line.strip() for line in adb("shell", "dumpsys", "window").splitlines()
                 if "mCurrentFocus=" in line or "mFocusedApp=" in line]
        print(f"Focus: {focus}; UI packages: {sorted(packages)}; YSuite labels: {sorted(observed)[:40]}", flush=True)
        print(adb("logcat", "-d", "-b", "crash", "-t", "100"), flush=True)
        raise AssertionError(f"YSuite did not render {names!r} with value {values!r}")

    def tap(*names, scroll=False):
        x, y = wait_label(names, scroll)
        adb("shell", "input", "tap", str(x), str(y))

    def enter_pilot():
        adb("shell", "am", "force-stop", HOST)
        launch = adb("shell", "am", "start", "-W", "-n", HOST + "/com.yagay.ysuite.plugins.PluginHostActivity")
        print(launch, flush=True)
        if "Status: ok" not in launch:
            raise AssertionError("Android did not start the YSuite pilot host")
        tap("Settings", "设置")
        tap("Capability pilot", "插件能力试验", scroll=True)
        wait_label(("Plugin capabilities (pilot only)", "插件能力试验（仅测试包）"))

    cases = [
        (("Open settings in YSuite", "在 YSuite 内打开设置"),
         ("Download over Wi-Fi only", "仅 Wi-Fi 下载")),
        (("Open download queue in YSuite", "在 YSuite 内查看下载队列"),
         ("No downloads on this page", "此页没有下载任务")),
        (("View folder access in YSuite", "在 YSuite 内查看文件夹授权"),
         ("Saved folders", "已添加的文件夹")),
        (("View NFC status in YSuite", "在 YSuite 内查看 NFC 状态"),
         ("NFC status", "NFC 状态")),
        (("View YEntryCleaner overview", "查看 YEntryCleaner 概况"),
         ("Saved rules", "已保存规则")),
        (("View YFloat overview", "查看 YFloat 概况"),
         ("Snap to edge", "边缘吸附")),
        (("View YMiniGuard overview", "查看 YMiniGuard 概况"),
         ("Media bridge setting", "媒体桥接设置")),
        (("View YNotify overview", "查看 YNotify 概况"),
         ("Ignored apps", "已忽略应用数")),
        (("View YPower overview", "查看 YPower 概况"),
         ("Enabled profiles", "已启用的配置数")),
    ]
    for entry, evidence in cases:
        enter_pilot()
        tap(*entry, scroll=True)
        key = entry[0].split()[1]
        fixture = FIXTURES.get(key)
        wait_label(evidence, values=fixture[3] if fixture else None)
        print(f"PASS inside YSuite: {entry[0]}" + (" · saved fixture value" if fixture else ""), flush=True)

    if adb("uninstall", FIXTURES["YFloat"][0]) != "Success":
        raise AssertionError("Isolated YFloat extension did not uninstall cleanly")
    enter_pilot()
    tap("View YNotify overview", "查看 YNotify 概况", scroll=True)
    wait_label(("Ignored apps", "已忽略应用数"), values=("1",))
    print("PASS independent uninstall: YNotify still reads its saved data after YFloat uninstall", flush=True)


if __name__ == "__main__":
    main()
