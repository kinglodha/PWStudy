"""Regression contract for PDF reader preference read recovery."""
from pathlib import Path
import unittest

SOURCE = (Path(__file__).resolve().parents[1] /
          "app/src/main/java/com/study/pwjarvis/PdfReaderSettings.java").read_text(
              encoding="utf-8")


class PdfReaderPreferenceRecovery(unittest.TestCase):
    def test_integer_preference_read_failure_returns_default(self):
        helper = SOURCE.split("private static int safeInt(", 1)[1].split(
            "private static boolean safeBoolean(", 1)[0]
        self.assertIn("catch (RuntimeException error)", helper)
        self.assertIn("return fallback;", helper)
        self.assertIn("TweakPdfSettings", helper)

    def test_boolean_preference_read_failure_returns_default(self):
        helper = SOURCE.split("private static boolean safeBoolean(", 1)[1].split(
            "public static int theme(", 1)[0]
        self.assertIn("catch (RuntimeException error)", helper)
        self.assertIn("return fallback;", helper)
        self.assertIn("TweakPdfSettings", helper)

    def test_reader_defaults_remain_bounded_after_recovery(self):
        self.assertIn("Math.max(0, Math.min(2, safeInt(p(c), \"theme\", 0)))", SOURCE)
        self.assertIn('validDelay(value) ? value : 4', SOURCE)


if __name__ == "__main__":
    unittest.main()
