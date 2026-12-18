"""Source contract for reader preset crash isolation in Settings."""
from pathlib import Path
import unittest

SOURCE = Path(__file__).resolve().parents[1] / "app/src/main/java/com/study/pwjarvis/SettingsActivity.java"


class ReaderPresetSafetyTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.source = SOURCE.read_text(encoding="utf-8")

    def test_apply_failure_is_caught_before_recreate(self):
        section = self.source.split("private void showPresets()", 1)[1].split("private void chooseBackup(", 1)[0]
        apply_at = section.index("PdfReaderSettings.applyDefaults(")
        catch_at = section.index('Reader preset could not be applied')
        refresh_at = section.index("recreate();")
        self.assertLess(apply_at, catch_at)
        self.assertLess(catch_at, refresh_at)
        self.assertIn('Could not apply this reader preset.', section)

    def test_refresh_failure_is_handled_separately(self):
        section = self.source.split("private void showPresets()", 1)[1].split("private void chooseBackup(", 1)[0]
        self.assertIn('Reader preset refresh failed', section)
        self.assertIn('Preset saved. Reopen Settings to refresh.', section)


if __name__ == "__main__":
    unittest.main()
