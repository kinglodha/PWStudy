"""Source-level regression guard: a Settings refresh crash must not undo a successful restore."""
from pathlib import Path
import unittest

SOURCE = Path(__file__).resolve().parents[1] / "app/src/main/java/com/study/pwjarvis/SettingsActivity.java"


class ReaderBackupRestoreRefreshTest(unittest.TestCase):
    def test_restore_success_is_not_caught_as_invalid_backup(self):
        source = SOURCE.read_text(encoding="utf-8")
        start = source.index('setPositiveButton("Restore"')
        end = source.index('}).show();', start)
        block = source[start:end]
        restore = block.index("PdfReaderSettings.importDefaults(this, settings)")
        restore_catch = block.index('notifyUser("Could not restore reader preferences.")')
        success = block.index('notifyUser("Reader preferences restored.")')
        refresh = block.index("recreate();")
        refresh_catch = block.index('notifyUser("Preferences restored. Reopen Settings to refresh.")')
        self.assertLess(restore, restore_catch)
        self.assertLess(restore_catch, success)
        self.assertLess(success, refresh)
        self.assertLess(refresh, refresh_catch)
        self.assertIn("catch (RuntimeException error)", block)
        self.assertIn("return;", block[restore_catch:success])


if __name__ == "__main__":
    unittest.main()
