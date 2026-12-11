"""Source-level regression contracts for guarded PDF preference resets."""
import pathlib
import re
import unittest

ROOT = pathlib.Path(__file__).resolve().parents[1]
SOURCE = ROOT / "app/src/main/java/com/study/pwjarvis/SettingsActivity.java"


class SettingsResetGuardTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.source = SOURCE.read_text(encoding="utf-8")
        cls.helper = cls.source.split("private void resetReaderSettingsSafely(boolean clearReadingProgress)", 1)[1].split(
            "@Override protected void onActivityResult", 1
        )[0]

    def test_both_confirmed_reset_actions_use_guard(self):
        self.assertEqual(self.source.count("resetReaderSettingsSafely(true)"), 1)
        self.assertEqual(self.source.count("resetReaderSettingsSafely(false)"), 1)
        self.assertIn('.setNegativeButton("Cancel", null)', self.source)

    def test_reset_failure_prevents_recreate(self):
        self.assertRegex(self.helper, r"catch \(RuntimeException error\) \{[\s\S]*?notifyUser\(\"Could not reset reader settings\.[\s\S]*?return;")
        self.assertLess(self.helper.index("return;"), self.helper.index("recreate();"))

    def test_progress_preserving_reset_is_distinct(self):
        self.assertIn("if (clearReadingProgress)", self.helper)
        self.assertIn("PdfReaderSettings.reset(this);", self.helper)
        self.assertIn("PdfReaderSettings.resetDefaults(this);", self.helper)

    def test_refresh_failure_is_caught(self):
        self.assertRegex(self.helper, r"try \{\s*recreate\(\);\s*\} catch \(RuntimeException error\)")
        self.assertIn("Reopen Settings to refresh.", self.helper)


if __name__ == "__main__":
    unittest.main()
