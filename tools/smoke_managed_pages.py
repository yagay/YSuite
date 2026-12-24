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

    def wait_label(names, scroll=False):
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
                if center:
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
        raise AssertionError(f"YSuite did not render {names!r}")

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
        wait_label(evidence)
        print(f"PASS inside YSuite: {entry[0]}", flush=True)


if __name__ == "__main__":
    main()
