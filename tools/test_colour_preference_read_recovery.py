"""Regression contract: a damaged colour preference must not crash any screen."""
from pathlib import Path
import unittest

SOURCE = (Path(__file__).resolve().parents[1]
          / "app/src/main/java/com/study/pwjarvis/AdvancedColours.java")


class ColourPreferenceReadRecovery(unittest.TestCase):
    def test_read_failure_returns_default_without_erasing_saved_value(self):
        source = SOURCE.read_text(encoding="utf-8")
        method = source.split("public static int get(Context context, String key) {", 1)[1].split(
            "public static void save(", 1)[0]
        self.assertIn("int fallback = defaultFor(key);", method)
        self.assertIn("catch (RuntimeException error)", method)
        self.assertIn("return fallback;", method)
        self.assertNotIn(".edit()", method)
        self.assertNotIn(".remove(", method)
        self.assertNotIn(".clear()", method)

    def test_unsupported_slots_still_fail_before_read(self):
        source = SOURCE.read_text(encoding="utf-8")
        self.assertIn('if (!isSupported(key)) throw new IllegalArgumentException("Unknown colour slot");', source)
        self.assertIn("int fallback = defaultFor(key);", source)


if __name__ == "__main__":
    unittest.main()
