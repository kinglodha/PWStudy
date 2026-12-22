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

    def test_missing_or_empty_picker_inputs_are_rejected_before_indexing(self):
        method = self.method
        parent_guard = method.index("if (parent == null)")
        options_guard = method.index("if (choices == null || choices.length == 0)")
        action_guard = method.index("if (action == null)")
        first_ui = method.index("LinearLayout r = row(parent)")
        index_math = method.index("choices.length - 1")
        self.assertLess(parent_guard, first_ui)
        self.assertLess(options_guard, index_math)
        self.assertLess(action_guard, first_ui)
        self.assertIn("No options are available for this setting.", method)
        self.assertIn("This setting is temporarily unavailable.", method)

    def test_null_or_blank_option_labels_are_rejected(self):
        method = self.method
        self.assertIn("for (String choice : choices)", method)
        self.assertIn("choice == null || choice.trim().isEmpty()", method)
        self.assertIn("This setting contains an unavailable option.", method)

    def test_dialog_creation_and_preference_write_have_recovery(self):
        method = self.method
        self.assertIn('Unable to open picker: ', method)
        self.assertIn("Could not open this setting. Please try again.", method)
        self.assertIn('Unable to save ', method)
        self.assertIn("Could not save this setting", method)
        self.assertIn("current[0] = position;", method)


if __name__ == "__main__":
    unittest.main()
