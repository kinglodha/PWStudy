"""Source regression contracts for the Settings option picker OEM guard."""
from pathlib import Path
import unittest

SOURCE = Path(__file__).resolve().parents[1] / "app/src/main/java/com/study/pwjarvis/SettingsActivity.java"


class SettingsOptionPickerGuardRegression(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        source = SOURCE.read_text(encoding="utf-8")
        cls.method = source.split("private void addPicker(", 1)[1].split("private TextView addIconChoice(", 1)[0]

    def test_invalid_oem_position_rejected_before_mutation(self):
        method = self.method
        guard = method.index("if (position < 0 || position >= choices.length)")
        self.assertLess(guard, method.index("action.choose(position)"))
        self.assertLess(guard, method.index("choices[position]"))
        self.assertIn("This option is unavailable. Please choose another.", method)

    def test_dialog_creation_and_preference_write_have_recovery(self):
        method = self.method
        self.assertIn('Unable to open picker: ', method)
        self.assertIn("Could not open this setting. Please try again.", method)
        self.assertIn('Unable to save ', method)
        self.assertIn("Could not save this setting", method)
        self.assertIn("current[0] = position;", method)


if __name__ == "__main__":
    unittest.main()
