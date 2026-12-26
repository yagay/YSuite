import json
import unittest
from pathlib import Path
from xml.etree import ElementTree as ET

ROOT = Path(__file__).resolve().parents[2]
HOST = ROOT / "plugin-host"
FEATURE = ROOT / "apps/YNotify/feature/src/main/java/com/yagay/YNotify"
A = "{http://schemas.android.com/apk/res/android}"
T = "{http://schemas.android.com/tools}"

class HostedNotificationsContract(unittest.TestCase):
    def test_only_public_listener_is_registered_in_suite(self):
        app = ET.parse(HOST / "src/main/AndroidManifest.xml").getroot().find("application")
        nodes = {n.get(A + "name"): n for n in app}
        listener = nodes["com.yagay.YNotify.collector.NotificationCaptureService"]
        self.assertEqual(listener.get(A + "permission"), "android.permission.BIND_NOTIFICATION_LISTENER_SERVICE")
        for name in ("service:UiAccessibilityService", "receiver:XposedEventReceiver"):
            _, cls = name.split(":")
            self.assertEqual(nodes["com.yagay.YNotify.collector." + cls].get(T+"node"), "remove")
        for cls in ("MainActivity", "AppHistoryActivity", "EventDetailActivity"):
            self.assertEqual(nodes["com.yagay.YNotify.ui." + cls].get(A+"exported"), "false")

    def test_activity_and_callback_guards_cover_queued_writes(self):
        control = (FEATURE / "YNotifyHostControl.java").read_text()
        self.assertIn("owner.notificationPackAvailable()", control)
        for cls in ("MainActivity", "AppHistoryActivity", "EventDetailActivity"):
            ui = (FEATURE / ("ui/" + cls + ".java")).read_text()
            self.assertIn("YNotifyHostControl.available(this)", ui)
        bridge = (FEATURE / "collector/NotificationListenerBridge.java").read_text()
        self.assertIn("if (!YNotifyHostControl.captureAllowed(host)) return;", bridge)
        self.assertIn("if (YNotifyHostControl.captureAllowed(host))", bridge)
        pack_entries = json.loads((HOST / "file-capability/packs.json").read_text())
        self.assertIn("com.yagay.ynotify.capability", [p["package"] for p in pack_entries])

if __name__ == "__main__":
    unittest.main()
