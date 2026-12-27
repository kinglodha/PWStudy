"""Regression checks for malformed PDF reader state and preference values."""
from pathlib import Path
import re
import unittest


SOURCE = (Path(__file__).resolve().parents[1] /
          "app/src/main/java/com/study/pwjarvis/PdfActivity.java").read_text(encoding="utf-8")


class PdfActivityMalformedStateRecovery(unittest.TestCase):
    def method(self, name):
        match = re.search(
            rf"private (?:int|long|boolean) {name}\\([^)]*\\)\\s*\\{{(.*?)\\n    \\}}",
            SOURCE, re.S)
        self.assertIsNotNone(match, f"Missing guarded reader: {name}")
        return match.group(1)

    def test_saved_page_uses_guarded_integer_read(self):
        self.assertIn('safeSavedInt(state, "page", 0)', SOURCE)
        self.assertNotIn('state.getInt("page", 0)', SOURCE)

    def test_saved_reading_duration_uses_guarded_long_read(self):
        self.assertIn('safeSavedLong(state,"active_reading_ms",0L)', SOURCE)
        body = self.method("safeSavedLong")
        self.assertIn('state.getLong(key, fallback)', body)
        self.assertIn('catch (RuntimeException malformed)', body)
        self.assertIn('return fallback;', body)

    def test_malformed_page_type_falls_back_without_crashing(self):
        body = self.method("safeSavedInt")
        self.assertIn('state.getInt(key, fallback)', body)
        self.assertIn('catch (RuntimeException malformed)', body)
        self.assertIn('return fallback;', body)

    def test_minimal_reader_preference_type_mismatch_is_recovered(self):
        body = self.method("safeMinimalReaderPreference")
        self.assertIn('getPreferences(MODE_PRIVATE).getBoolean("minimal_reader", true)', body)
        self.assertIn('catch (RuntimeException malformed)', body)
        self.assertIn('return true;', body)
        self.assertIn('minimalReader=safeMinimalReaderPreference();', SOURCE)

    def test_recovery_is_logged_with_preference_or_state_key(self):
        self.assertIn('"Ignoring malformed saved integer: " + key', self.method("safeSavedInt"))
        self.assertIn('"Ignoring malformed saved duration: " + key', self.method("safeSavedLong"))
        self.assertIn('"Ignoring malformed reader preference: minimal_reader"', self.method("safeMinimalReaderPreference"))


if __name__ == "__main__":
    unittest.main()
