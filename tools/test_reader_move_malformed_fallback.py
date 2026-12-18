#!/usr/bin/env python3
"""Regression contract: rename migration recovers valid legacy progress."""
from pathlib import Path
import unittest

SOURCE = (Path(__file__).resolve().parents[1] /
          "app/src/main/java/com/study/pwjarvis/PdfReaderSettings.java")


class MoveMalformedFallbackTest(unittest.TestCase):
    def test_migration_falls_back_to_legacy_without_fabricating_zero(self):
        source = SOURCE.read_text(encoding="utf-8")
        method = source.split("public static void movePage(", 1)[1]
        method = method.split("public static void flushPage(", 1)[0]
        self.assertIn("if (preferences.contains(destination)) return;", method)
        self.assertIn("catch (ClassCastException malformedModern)", method)
        self.assertIn("if (!preferences.contains(legacySource)) return;", method)
        self.assertIn("page = preferences.getInt(legacySource, 0);", method)
        self.assertIn("catch (ClassCastException malformedLegacy)", method)
        self.assertLess(method.index("catch (ClassCastException malformedModern)"),
                        method.index("if (!preferences.contains(legacySource)) return;"))
        self.assertIn(".remove(source).commit()", method)
        self.assertNotIn("safeInt(preferences, source, 0)", method)


if __name__ == "__main__":
    unittest.main()
