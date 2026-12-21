"""Regression contracts for Settings picker option-source validation."""
from pathlib import Path
import unittest

SOURCE = (Path(__file__).resolve().parents[1] /
          "app/src/main/java/com/study/pwjarvis/SettingsActivity.java").read_text(encoding="utf-8")


class SettingsPickerEmptySourceGuard(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.method = SOURCE.split("private void addPicker(", 1)[1].split(
            "private TextView addIconChoice(", 1)[0]

    def test_null_parent_returns_before_view_creation(self):
        self.assertLess(self.method.index("if (parent == null) return;"),
                        self.method.index("LinearLayout r = row(parent);"))

    def test_missing_choices_or_callback_returns_before_array_indexing(self):
        guard = self.method.index(
            "if (choices == null || choices.length == 0 || action == null)")
        self.assertLess(guard, self.method.index("choices.length - 1"))
        self.assertLess(guard, self.method.index("choices[current[0]]"))

    def test_invalid_source_displays_noninteractive_fallback(self):
        guard = self.method.index(
            "if (choices == null || choices.length == 0 || action == null)")
        self.assertIn('addText(parent, "Picker unavailable: " + heading', self.method[guard:])
        self.assertLess(self.method.index("return;", guard),
                        self.method.index("r.setOnClickListener"))

    def test_valid_picker_retains_oem_index_guard(self):
        self.assertIn("if (position < 0 || position >= choices.length)", self.method)
        self.assertLess(self.method.index("if (position < 0 || position >= choices.length)"),
                        self.method.index("action.choose(position)"))


if __name__ == "__main__":
    unittest.main()
