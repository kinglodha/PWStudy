"""Source-contract regression for Settings system Back navigation.

This does not replace Android device/instrumentation testing.
"""
from pathlib import Path
import re
import unittest

SOURCE = (Path(__file__).resolve().parents[1] /
          "app/src/main/java/com/study/pwjarvis/SettingsActivity.java")


class SettingsSystemBackRegression(unittest.TestCase):
    def test_detail_system_back_uses_dashboard_recovery(self):
        source = SOURCE.read_text(encoding="utf-8")
        match = re.search(
            r"@Override\s+public void onBackPressed\(\)\s*\{(.*?)\n    \}",
            source, re.S)
        self.assertIsNotNone(match, "System Back handler missing")
        body = match.group(1)
        self.assertRegex(body, r"if \(section != null\)\s*\{\s*returnToDashboard\(\);")
        self.assertRegex(body, r"else\s*\{\s*super\.onBackPressed\(\);")

    def test_dashboard_survives_activity_recreation(self):
        source = SOURCE.read_text(encoding="utf-8")
        match = re.search(
            r"private void returnToDashboard\(\)\s*\{(.*?)\n    \}",
            source, re.S)
        self.assertIsNotNone(match, "Dashboard transition missing")
        body = match.group(1)
        self.assertIn('getIntent().removeExtra("section")', body)
        self.assertLess(body.index('removeExtra("section")'),
                        body.index("showDashboardSafely()"))

    def test_toolbar_back_uses_same_recovery(self):
        source = SOURCE.read_text(encoding="utf-8")
        self.assertIn("back.setOnClickListener(v -> returnToDashboard());", source)


if __name__ == "__main__":
    unittest.main()
