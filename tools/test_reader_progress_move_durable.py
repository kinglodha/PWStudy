#!/usr/bin/env python3
"""Source-contract regression for durable PDF progress migration."""
from pathlib import Path
import unittest

SOURCE = (Path(__file__).resolve().parents[1] /
          "app/src/main/java/com/study/pwjarvis/PdfReaderSettings.java")


class MovePageDurabilityTest(unittest.TestCase):
    def test_migration_uses_synchronous_commit(self):
        text = SOURCE.read_text(encoding="utf-8")
        method = text.split("public static void movePage(", 1)[1]
        method = method.split("public static void flushPage(", 1)[0]
        self.assertIn("preferences.contains(destination)", method)
        self.assertIn("catch (ClassCastException malformedModern)", method)
        self.assertIn("catch (ClassCastException malformedLegacy)", method)
        self.assertIn("preferences.getInt(legacySource, 0)", method)
        self.assertIn(".putInt(destination, Math.max(0, page))", method)
        self.assertIn(".remove(source).commit()", method)
        self.assertIn("if (!preferences.edit()", method)
        self.assertNotIn(".remove(source).apply()", method)
        self.assertIn("Saved-page migration was not persisted", method)


if __name__ == "__main__":
    unittest.main()
