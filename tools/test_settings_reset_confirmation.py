"""Regression checks for explicit Settings reader-reset confirmation."""
from pathlib import Path
import unittest

ROOT = Path(__file__).resolve().parents[1]
SETTINGS = (ROOT / "app/src/main/java/com/study/pwjarvis/SettingsActivity.java").read_text(
    encoding="utf-8"
)
PDF_SETTINGS = (ROOT / "app/src/main/java/com/study/pwjarvis/PdfReaderSettings.java").read_text(
    encoding="utf-8"
)


class SettingsResetConfirmationTests(unittest.TestCase):
    def test_full_reader_reset_requires_explicit_confirmation(self):
        action = SETTINGS.split('addAction(pdfSection, "Reset PDF preferences"', 1)[1].split(
            'addAction(pdfSection, "Reset reader defaults', 1
        )[0]
        self.assertIn('setTitle("Reset PDF settings?")', action)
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

    def test_defaults_only_reset_does_not_clear_saved_reading_progress(self):
        reset_defaults = PDF_SETTINGS.split("public static void resetDefaults", 1)[1].split(
            "public static org.json.JSONObject exportDefaults", 1
        )[0]
        self.assertIn("editDefaults(c, 0, false, true, true, false, 4)", reset_defaults)
        self.assertIn(".remove(TAP_EDGES).apply()", reset_defaults)
        self.assertNotIn(".clear()", reset_defaults)

    def test_full_reset_clears_progress_only_in_explicit_full_reset_method(self):
        full_reset = PDF_SETTINGS.split("public static void reset(Context c)", 1)[1].split(
            "/** Explicitly discard progress", 1
        )[0]
        defaults_reset = PDF_SETTINGS.split("public static void resetDefaults", 1)[1].split(
            "public static org.json.JSONObject exportDefaults", 1
        )[0]
        self.assertIn("p(c).edit().clear().apply()", full_reset)
        self.assertNotIn(".clear()", defaults_reset)


    def test_backup_import_validates_before_writing_preferences(self):
        importer = PDF_SETTINGS.split("public static void importDefaults", 1)[1].split(
            "/**", 1
        )[0]
        self.assertLess(importer.index("validateDefaults(data)"), importer.index("editDefaults(c,"))
        self.assertIn(".putBoolean(TAP_EDGES, data.optBoolean(TAP_EDGES, false)).apply()", importer)

    def test_backup_import_does_not_clear_saved_reading_progress(self):
        importer = PDF_SETTINGS.split("public static void importDefaults", 1)[1].split(
            "/**", 1
        )[0]
        self.assertNotIn(".clear()", importer)
        self.assertNotIn("reset(c)", importer)

    def test_backup_import_does_not_remove_page_or_viewport_records(self):
        importer = PDF_SETTINGS.split("public static void importDefaults", 1)[1].split(
            "/**", 1
        )[0]
        self.assertNotIn(".remove(", importer)
        self.assertNotIn("forgetPage(", importer)
        self.assertNotIn("last_page_", importer)
        self.assertNotIn("viewport:", importer)


if __name__ == "__main__":
    unittest.main()
