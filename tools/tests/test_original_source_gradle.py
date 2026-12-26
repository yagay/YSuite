"""Architecture gate for the original plugin-host project mappings."""
from pathlib import Path
import re
import unittest

ROOT = Path(__file__).resolve().parents[2]
HOST = ROOT/"plugin-host"


class OriginalSourceGradle(unittest.TestCase):
    def test_all_gradle9_intermediate_projects_are_mapped(self):
        text = (HOST/"settings.gradle.kts").read_text()
        self.assertIn('path = path.substringBeforeLast(\':\')', text)
        self.assertIn('project(path).projectDir = file("../" + path.removePrefix(":").replace(\':\', \'/\'))', text)
        scope = text.split('listOf(', 1)[1].split(').forEach', 1)[0]
        for module in re.findall(r'"([^"]+:[^"]+)"', scope):
            original = ROOT / "next" / module.replace(":", "/")
            self.assertTrue((original/"build.gradle.kts").is_file(), str(original))
            parent = original.parent
            while parent != ROOT:
                self.assertTrue(parent.is_dir(), str(parent))
                parent = parent.parent

    def test_nfc_transport_uses_variant_sources(self):
        text = (ROOT/"next/feature/ynfc/foreground/build.gradle.kts").read_text()
        self.assertIn("variant.sources.kotlin", text)
        self.assertIn("addStaticSourceDirectory", text)
        self.assertNotIn('sourceSets.named("main") {', text)

    def test_ci_has_a_settings_level_private_login_guard(self):
        text = (HOST/"settings.gradle.kts").read_text()
        self.assertLess(text.index("Private GitHub web login is not allowed in CI"),
                        text.index("dependencyResolutionManagement"))
        self.assertIn('System.getenv("YSUITE_PRIVATE_GITHUB_WEB_LOGIN") == "1"', text)


if __name__ == "__main__":
    unittest.main()
