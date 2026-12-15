"""Source-contract checks for reader preset dialog crash containment."""
from pathlib import Path
import unittest

SOURCE = Path(__file__).resolve().parents[1] / "app/src/main/java/com/study/pwjarvis/SettingsActivity.java"


class ReaderPresetDialogRegression(unittest.TestCase):
    def test_invalid_oem_index_is_rejected_before_array_access(self):
        source = SOURCE.read_text(encoding="utf-8")
        method = source.split("private void showPresets()", 1)[1].split("private void chooseBackup(", 1)[0]
        guard = method.index("if (index < 0 || index >= names.length)")
        self.assertLess(guard, method.index("names[index]"))
        self.assertLess(guard, method.index("details[index]"))
        self.assertIn("This reader preset is unavailable.", method)

    def test_both_dialog_stages_have_independent_recovery(self):
        source = SOURCE.read_text(encoding="utf-8")
        method = source.split("private void showPresets()", 1)[1].split("private void chooseBackup(", 1)[0]
        self.assertIn("Reader preset confirmation unavailable", method)
        self.assertIn("Reader preset chooser unavailable", method)
        self.assertIn("Could not open reader presets. Please try again.", method)
        self.assertIn("Could not open the reader preset confirmation.", method)
        self.assertIn("PdfReaderSettings.applyDefaults(this", method)
        self.assertIn("Reader preset could not be applied", method)


if __name__ == "__main__":
    unittest.main()
