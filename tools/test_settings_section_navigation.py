"""Regression coverage for Settings section navigation and recovery.

Source-contract checks complement (but do not replace) Android instrumentation.
"""
from pathlib import Path
import re
import unittest

SETTINGS = Path(__file__).resolve().parents[1] / (
    "app/src/main/java/com/study/pwjarvis/SettingsActivity.java"
)


class SettingsSectionNavigationRegression(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.source = SETTINGS.read_text(encoding="utf-8")

    def test_known_sections_are_explicitly_allowlisted(self):
        match = re.search(
            r"private static boolean isKnownSection\(String name\)\s*\{(.*?)\n\s*\}",
            self.source, re.S,
        )
        self.assertIsNotNone(match, "Settings section allowlist missing")
        names = set(re.findall(r'"([^"]+)"\.equals\(name\)', match.group(1)))
        self.assertEqual(
            names, {"appearance", "icon", "home", "pdf", "telegram", "storage", "backup", "video"}
        )

    def test_unknown_or_empty_section_opens_dashboard(self):
        self.assertRegex(
            self.source,
            r"section == null \|\| section\.isEmpty\(\) \|\| !isKnownSection\(section\)",
        )
        self.assertRegex(
            self.source,
            r"section = null;\s*showDashboardSafely\(\);\s*return;",
        )

    def test_malformed_intent_extra_is_caught_without_resetting_preferences(self):
        self.assertIn('getStringExtra("section")', self.source)
        self.assertRegex(
            self.source,
            r"catch \(RuntimeException error\)\s*\{"
            r"[^}]*section = null;",
        )

    def test_section_error_back_returns_to_dashboard(self):
        match = re.search(
            r"private void showSectionError\(RuntimeException error\)\s*\{(.*?)\n    \}",
            self.source, re.S,
        )
        self.assertIsNotNone(match)
        self.assertIn(
            "back.setOnClickListener(v -> returnToDashboard());",
            match.group(1),
        )
        recovery = re.search(
            r"private void returnToDashboard\(\)\s*\{(.*?)\n    \}",
            self.source, re.S,
        )
        self.assertIsNotNone(recovery)
        self.assertIn("section = null;", recovery.group(1))
        self.assertIn('removeExtra("section")', recovery.group(1))
        self.assertIn("showDashboardSafely();", recovery.group(1))

    def test_detail_toolbar_back_returns_to_settings_dashboard(self):
        detail = re.search(
            r"private void buildDetail\(\)\s*\{(.*?)TextView heading = title\(sectionTitle\(\)",
            self.source, re.S,
        )
        self.assertIsNotNone(detail)
        self.assertIn("back.setOnClickListener(v -> returnToDashboard());", detail.group(1))
        recovery = re.search(
            r"private void returnToDashboard\(\)\s*\{(.*?)\n    \}",
            self.source, re.S,
        )
        self.assertIsNotNone(recovery)
        self.assertIn("section = null;", recovery.group(1))
        self.assertIn("showDashboardSafely();", recovery.group(1))

    def test_valid_section_failure_has_recovery_ui(self):
        self.assertIn("try { buildDetail(); } catch (RuntimeException e)", self.source)
        self.assertIn("recoverAfterSectionFailure(e);", self.source)
        recovery = re.search(
            r"private void recoverAfterSectionFailure\\(RuntimeException sectionError\\)\\s*\\{(.*?)\\n    \\}",
            self.source, re.S,
        )
        self.assertIsNotNone(recovery)
        self.assertIn("showSectionError(sectionError);", recovery.group(1))
        self.assertIn("showDashboardSafely();", recovery.group(1))
        self.assertIn("setContentView(fallback);", recovery.group(1))
        self.assertIn('retry.setText("Retry")', self.source)
        self.assertIn('back.setText("Back to settings")', self.source)


if __name__ == "__main__":
    unittest.main()
