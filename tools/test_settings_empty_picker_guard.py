"""Regression contracts for empty Settings option picker inputs."""
from pathlib import Path
import unittest

SOURCE = (Path(__file__).resolve().parents[1] /
          "app/src/main/java/com/study/pwjarvis/SettingsActivity.java").read_text(encoding="utf-8")


class SettingsEmptyPickerRegression(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.method = SOURCE.split("private void addPicker(", 1)[1].split(
            "private TextView addIconChoice(", 1)[0]

    def test_null_parent_returns_before_view_construction(self):
        self.assertLess(self.method.index("if (parent == null) return;"),
                        self.method.index("LinearLayout r = row(parent);"))

    def test_null_or_empty_choices_are_handled_before_indexing(self):
        guard = self.method.index("if (choices == null || choices.length == 0 || action == null)")
        self.assertLess(guard, self.method.index("choices.length - 1"))
        self.assertLess(guard, self.method.index("choices[current[0]]"))
        self.assertIn('addText(parent,', self.method[guard:])

    def test_missing_callback_does_not_create_interactive_picker(self):
        guard = self.method.index("if (choices == null || choices.length == 0 || action == null)")
        self.assertLess(guard, self.method.index("r.setOnClickListener"))
        self.assertIn("Picker unavailable:", self.method[guard:])

    def test_valid_picker_keeps_existing_index_guard(self):
        self.assertIn("if (position < 0 || position >= choices.length)", self.method)
        self.assertLess(self.method.index("if (position < 0 || position >= choices.length)"),
                        self.method.index("action.choose(position)"))


if __name__ == "__main__":
    unittest.main()
