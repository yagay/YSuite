"""Drive the real host and Android picker on the isolated YFiles AVD only."""
import argparse
import re
import subprocess
import time
from xml.etree import ElementTree as ET

HOST = "com.yagay.YSuite.plugins"
PLUGIN = "com.yagay.yfiles"
PICKER = ("com.google.android.documentsui", "com.android.documentsui")
FIXTURE = "YSuiteParityFixture"
CREATED = "SuiteSmokeNew"
RENAMED = "SuiteSmokeRenamed"
PATH = f"/sdcard/Download/{FIXTURE}"

def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--serial", required=True)
    serial = parser.parse_args().serial
    if not re.fullmatch(r"emulator-\d+", serial):
        parser.error("Use only the isolated file-parity AVD.")

    def adb(*cmd):
        return subprocess.check_output(["adb", "-s", serial, *cmd], text=True, timeout=30).strip()

    if adb("emu", "avd", "name").splitlines()[0] != "ysuite_files_parity":
        raise RuntimeError("Wrong Android image; no action attempted.")

    def find(owner, *labels, last=False):
        owners = (owner,) if isinstance(owner, str) else owner
        expected = {s.casefold() for s in labels}
        visible = []
        for _ in range(10):
            try:
                adb("shell", "uiautomator", "dump", "/data/local/tmp/ysuite_files_smoke.xml")
                root = ET.fromstring(adb("shell", "cat", "/data/local/tmp/ysuite_files_smoke.xml"))
                nodes = [n for n in root.iter("node") if n.get("package") in owners]
                visible = [n.get("text") or n.get("content-desc") for n in nodes]
                for n in reversed(nodes) if last else nodes:
                    if not expected.intersection((n.get(k) or "").casefold() for k in ("text", "content-desc")):
                        continue
                    bounds = re.fullmatch(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]", n.get("bounds", ""))
                    if bounds and n.get("enabled") != "false":
                        x1, y1, x2, y2 = map(int, bounds.groups())
                        if x1 < x2 and y1 < y2:
                            return (x1 + x2) // 2, (y1 + y2) // 2
            except (ET.ParseError, subprocess.SubprocessError):
                pass
            time.sleep(.3)
        raise AssertionError(f"{owner}: {labels} not in {visible}")

    def tap(owner, *labels, last=False):
        x, y = find(owner, *labels, last=last)
        adb("shell", "input", "tap", str(x), str(y))

    def host():
        adb("shell", "am", "force-stop", HOST)
        started = adb("shell", "am", "start", "-W", "-n", HOST + "/com.yagay.ysuite.plugins.PluginHostActivity")
        assert "Status: ok" in started, started
        tap(HOST, "Plugins")
        find(HOST, "Manage plugins")
        tap(HOST, "YFiles")

    adb("shell", "mkdir", "-p", PATH)
    host()
    tap(HOST, "Allow selected-folder management")
    tap(PLUGIN, "Cancel")
    find(HOST, "Allow selected-folder management")
    print("PASS cancel leaves document access ungranted")
    tap(HOST, "Allow selected-folder management")
    tap(PLUGIN, "OK")
    tap(HOST, "Add folder")
    # This AVD opens the internal-storage root directly in tree picker mode.
    tap(PICKER, "Download")
    tap(PICKER, FIXTURE)
    tap(PICKER, "Use this folder")
    tap(PICKER, "Allow")
    tap(HOST, FIXTURE)
    tap(HOST, "New folder")
    adb("shell", "input", "text", CREATED)
    tap(HOST, "OK")
    find(HOST, CREATED)
    assert adb("shell", "ls", PATH + "/" + CREATED) == ""
    tap(HOST, "Rename: " + CREATED)
    adb("shell", "input", "keycombination", "113", "29")  # Ctrl+A in the rename field.
    adb("shell", "input", "text", RENAMED)
    tap(HOST, "OK")
    find(HOST, RENAMED)
    assert adb("shell", "ls", PATH + "/" + RENAMED) == ""
    print("PASS Android picker, browse, create and rename inside YSuite")
    host()
    tap(HOST, FIXTURE)
    find(HOST, RENAMED)
    print("PASS grant and selected folder retained after host restart")
    tap(HOST, "Parent folder")
    tap(HOST, "Revoke folder-management access")
    tap(HOST, "OK")
    find(HOST, "Allow selected-folder management")
    print("PASS revoke closes managed file access")

if __name__ == "__main__":
    main()
