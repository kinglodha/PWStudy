"""Regression contract: failed named-shade writes must not crash Settings.

Run: python3 -m unittest discover -s tools -p 'test_settings_shade_save.py'
"""
from pathlib import Path
import unittest

SETTINGS = Path(__file__).resolve().parents[1] / (
    "app/src/main/java/com/study/pwjarvis/SettingsActivity.java"
)


class NamedShadeSaveRegression(unittest.TestCase):
    def test_named_accent_write_is_guarded_before_recreate(self):
        source = SETTINGS.read_text(encoding="utf-8")
        start = source.index("private void chooseNamedAccent()")
        end = source.index("private void showPresets()", start)
        section = source[start:end]
        self.assertIn("try {\n                        AppAppearance.setAccentColor", section)
        self.assertIn("catch (RuntimeException error)", section)
        self.assertIn('notifyUser("Could not save this shade.', section)
        self.assertLess(section.index("AppAppearance.setAccentColor"),
                        section.index("recreate();"))
        self.assertLess(section.index("recreate();"),
                        section.index("catch (RuntimeException error)"))


if __name__ == "__main__":
    unittest.main()
