#!/usr/bin/env python3
"""Source-contract checks for malformed PDF progress recovery."""
from pathlib import Path
import unittest

SOURCE = (Path(__file__).resolve().parents[1] /
          "app/src/main/java/com/study/pwjarvis/PdfReaderSettings.java")


class MalformedProgressRecoveryTest(unittest.TestCase):
    def test_legacy_progress_is_consulted_after_malformed_modern_value(self):
        source = SOURCE.read_text(encoding="utf-8")
        method = source.split("public static int lastPage(", 1)[1]
        method = method.split("public static void savePage(", 1)[0]
        self.assertIn("preferences.getInt(modern, 0)", method)
        self.assertIn("catch (ClassCastException malformedModern)", method)
        self.assertIn("String legacy = legacyPageKey(document)", method)
        self.assertLess(method.index("catch (ClassCastException malformedModern)"),
                        method.index("String legacy = legacyPageKey(document)"))
        self.assertIn("preferences.getInt(legacy, 0)", method)
        self.assertIn("catch (ClassCastException malformedLegacy)", method)
        self.assertIn("return 0;", method)
        self.assertIn("preferences.edit().putInt(modern, page).apply()", method)
        self.assertNotIn("safeInt(preferences, modern, 0)", method)


if __name__ == "__main__":
    unittest.main()
