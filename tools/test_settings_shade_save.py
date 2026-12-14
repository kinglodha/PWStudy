"""Regression contracts for safe named-shade selection in Settings."""
from pathlib import Path
import unittest

SETTINGS = Path(__file__).resolve().parents[1] / (
    "app/src/main/java/com/study/pwjarvis/SettingsActivity.java"
)


class NamedShadeSaveRegression(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        source = SETTINGS.read_text(encoding="utf-8")
        start = source.index("private void chooseNamedAccent()")
        end = source.index("private void showPresets()", start)
        cls.section = source[start:end]

    def test_invalid_palette_index_is_rejected_before_access(self):
        section = self.section
        self.assertIn("index < 0 || index >= palette.colours.length", section)
        self.assertLess(section.index("index < 0"), section.index("palette.colours[index]"))

    def test_save_failure_does_not_dismiss_dialog_or_refresh(self):
        section = self.section
        self.assertIn("AppAppearance.setAccentColor(this, palette.colours[index]);", section)
        self.assertIn('notifyUser("Could not save this shade. Please try again.");', section)
        self.assertLess(section.index("setAccentColor(this"), section.index("dialog.dismiss();"))
        self.assertLess(section.index("dialog.dismiss();"), section.index("recreate();"))

    def test_refresh_failure_does_not_claim_save_failure(self):
        section = self.section
        self.assertIn('"Unable to refresh after shade change"', section)
        self.assertIn("Shade saved. Reopen Settings to refresh its appearance.", section)
        self.assertEqual(section.count("catch (RuntimeException error)"), 3)

    def test_dialog_creation_failure_preserves_settings_screen(self):
        section = self.section
        self.assertIn('Named-shade picker could not open', section)
        self.assertIn('Could not open named shades. Try the colour wheel in Appearance.', section)
        self.assertLess(section.index('try {\n            new AlertDialog.Builder(this)'),
                        section.index('catch (RuntimeException error) {\n            android.util.Log.e("TweakSettings", "Named-shade picker'))


if __name__ == "__main__":
    unittest.main()
