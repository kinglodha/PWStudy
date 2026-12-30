"""Regression checks for explicit Settings reader-reset confirmation."""
from pathlib import Path
import unittest

ROOT = Path(__file__).resolve().parents[1]
SETTINGS = (ROOT / "app/src/main/java/com/study/pwjarvis/SettingsActivity.java").read_text(
    encoding="utf-8"
)


class SettingsResetConfirmationTests(unittest.TestCase):
    def test_full_reader_reset_requires_explicit_confirmation(self):
        action = SETTINGS.split('addAction(pdfSection, "Reset PDF preferences"', 1)[1].split(
            'addAction(pdfSection, "Reset reader defaults', 1
        )[0]
        self.assertIn('setTitle("Reset PDF preferences?")', action)
        self.assertIn('.setNegativeButton("Cancel", null)', action)
        self.assertIn('.setPositiveButton("Reset"', action)
        self.assertIn("resetReaderSettingsSafely(true)", action)

    def test_defaults_only_reset_explains_that_progress_is_preserved(self):
        action = SETTINGS.split('addAction(pdfSection, "Reset reader defaults (keep progress)"', 1)[1].split(
            '\n        }', 1
        )[0]
        self.assertIn('setTitle("Reset reader defaults?")', action)
        self.assertIn("Saved reading positions, files and toolbar layouts are kept.", action)
        self.assertIn('.setNegativeButton("Cancel", null)', action)
        self.assertIn('.setPositiveButton("Reset"', action)
        self.assertIn("resetReaderSettingsSafely(false)", action)

    def test_reset_modes_remain_distinct(self):
        reset = SETTINGS.split("private void resetReaderSettingsSafely", 1)[1].split(
            "private void chooseBackup", 1
        )[0]
        self.assertIn("if (clearReadingProgress)", reset)
        self.assertIn("PdfReaderSettings.reset(this)", reset)
        self.assertIn("PdfReaderSettings.resetDefaults(this)", reset)


if __name__ == "__main__":
    unittest.main()
