"""Exercise cancellation, persistence, edit and revocation on a fresh CI Android AVD."""
import argparse
import re
import subprocess
import time
from xml.etree import ElementTree as ET

HOST = "com.yagay.YSuite.plugins"
PLUGIN = "com.yagay.yparam"

def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--serial", required=True)
    args = parser.parse_args()
    if not re.fullmatch(r"emulator-\d+", args.serial):
        parser.error("Use only the disposable consent AVD.")

    def adb(*cmd):
        return subprocess.check_output(["adb", "-s", args.serial, *cmd], text=True, timeout=30).strip()

    if adb("emu", "avd", "name").splitlines()[0] != "ysuite_consent_smoke":
        raise RuntimeError("Wrong Android image; no action attempted.")

    def tree():
        adb("shell", "uiautomator", "dump", "/data/local/tmp/ysuite_consent.xml")
        return ET.fromstring(adb("shell", "cat", "/data/local/tmp/ysuite_consent.xml"))

    def find(owner, *labels, value=None):
        visible = []
        requested = {x.casefold() for x in labels}
        for _ in range(10):
            try:
                root = tree()
                owned = [n for n in root.iter("node") if n.get("package") == owner]
                visible = [n.get("text") or n.get("content-desc") for n in owned]
                if value is not None and not any(
                    requested.intersection((c.get("text") or "").casefold() for c in group.iter("node"))
                    and any((c.get("text") or "").casefold() == value.casefold() for c in group.iter("node"))
                    for group in owned if len(group.findall("node")) <= 4 and group.get("clickable") == "true"
                ):
                    continue
                for node in owned:
                    label = (node.get("text") or node.get("content-desc") or "").casefold()
                    if label not in requested:
                        continue
                    bounds = re.fullmatch(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]", node.get("bounds", ""))
                    if bounds:
                        x1, y1, x2, y2 = map(int, bounds.groups())
                        if x1 < x2 and y1 < y2:
                            return (x1+x2)//2, (y1+y2)//2
            except (ET.ParseError, subprocess.SubprocessError):
                pass
            time.sleep(.4)
        print("visible:", visible)
        print(adb("logcat", "-d", "-b", "crash", "-t", "75"))
        raise AssertionError(f"{owner}: missing {labels}, value={value}")

    def tap(owner, *labels):
        x, y = find(owner, *labels)
        adb("shell", "input", "tap", str(x), str(y))

    def start_host():
        adb("shell", "am", "force-stop", HOST)
        out = adb("shell", "am", "start", "-W", "-n", HOST + "/com.yagay.ysuite.plugins.PluginHostActivity")
        assert "Status: ok" in out, out
        # Use the installed-plugin management list, independent of the home grid layout.
        tap(HOST, "Plugins")
        find(HOST, "Manage plugins")
        tap(HOST, "YParam")

    start_host()
    tap(HOST, "Open approval")
    tap(PLUGIN, "Cancel")
    find(HOST, "Open approval")
    print("PASS cancel: denied without grant")
    tap(HOST, "Open approval")
    tap(PLUGIN, "Allow settings access")
    find(HOST, "Show system apps", value="Off")
    start_host()
    find(HOST, "Show system apps", value="Off")
    print("PASS persisted after host restart")
    tap(HOST, "Show system apps")
    tap(HOST, "On")
    find(HOST, "Show system apps", value="On")
    print("PASS authorized edit")
    tap(HOST, "Revoke access")
    tap(HOST, "Revoke access")
    find(HOST, "Open approval")
    print("PASS revoked: approval required again")

if __name__ == "__main__":
    main()
