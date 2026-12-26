"""Confirm independently installed inert packs route to Suite-only screens."""
import argparse
from pathlib import Path
import re
import subprocess
import time
from xml.etree import ElementTree as ET

HOST = "com.yagay.YSuite.plugins"
MAIN = HOST + "/com.yagay.ysuite.plugins.PluginHostActivity"
AVD = "ysuite_capability_packs"
PACKS = [
    ("YFiles", "com.yagay.yfiles.capability", "YFiles · Selected folders", "SuiteFilesCapabilityActivity", "Select folder"),
    ("YNFC", "com.yagay.ynfc.capability", "YNFC · Foreground card reader", "SuiteNfcCapabilityActivity", None),
    ("YDownload", "com.yagay.ydownload.capability", "YDownload · HTTPS downloads", "SuiteDownloadCapabilityActivity", None),
]


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--serial", required=True)
    ap.add_argument("--apks", required=True, type=Path)
    args = ap.parse_args()
    if not re.fullmatch(r"emulator-\d+", args.serial):
        ap.error("Use the isolated capability pack AVD")

    def adb(*command):
        return subprocess.check_output(["adb", "-s", args.serial, *command], text=True, timeout=35).strip()

    if adb("emu", "avd", "name").splitlines()[0] != AVD:
        raise RuntimeError("No action performed: unexpected Android image")

    def nodes():
        adb("shell", "uiautomator", "dump", "/data/local/tmp/ysuite_caps.xml")
        root = ET.fromstring(adb("shell", "cat", "/data/local/tmp/ysuite_caps.xml"))
        return list(root.iter("node"))

    def tap(label):
        for _ in range(10):
            try:
                for node in nodes():
                    if node.get("package") != HOST or label not in (node.get("text"), node.get("content-desc")):
                        continue
                    match = re.fullmatch(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]", node.get("bounds", ""))
                    if match:
                        x1,y1,x2,y2 = map(int,match.groups())
                        if x1<x2 and y1<y2:
                            adb("shell", "input", "tap", str((x1+x2)//2), str((y1+y2)//2))
                            return
            except (ET.ParseError, subprocess.SubprocessError):
                pass
            time.sleep(.5)
        raise AssertionError("Missing Suite control: "+label)

    def focus_owner(expected):
        for _ in range(10):
            current = adb("shell","dumpsys","activity","activities")
            if any(package in line for package in expected
                   for line in current.splitlines() if "topResumedActivity" in line):
                return
            time.sleep(.4)
        raise AssertionError("Expected Android task not focused: "+repr(expected))

    def reopen():
        adb("shell","am","force-stop",HOST)
        assert "Status: ok" in adb("shell","am","start","-W","-n",MAIN)
        focus_owner((HOST,))

    for name,pkg,label,activity,picker in PACKS:
        assert "Success" in adb("install", str(args.apks / f"{name}-capability-debug.apk"))
        reopen()
        tap(label)
        focus_owner((activity,))
        if picker:
            tap(picker)
            focus_owner(("com.android.documentsui","com.google.android.documentsui"))
            adb("shell","input","keyevent","4")
            focus_owner((HOST,))
        assert "Success" in adb("uninstall",pkg)
        reopen()
        assert not any(n.get("text") == label or n.get("content-desc") == label for n in nodes())
        print("PASS", name, "activation, Suite-owned entry, uninstall")


if __name__ == "__main__":
    main()
