"""Regression contract for shared PDF document-ID validation in reading progress."""
from pathlib import Path
import unittest

ROOT = Path(__file__).resolve().parents[1]
SOURCE = (ROOT / "app/src/main/java/com/study/pwjarvis/PdfReadingProgress.java").read_text(
    encoding="utf-8"
)


class PdfReadingProgressIdentifierTests(unittest.TestCase):
    def method(self, signature, next_signature):
        return SOURCE.split(signature, 1)[1].split(next_signature, 1)[0]

    def test_record_rejects_invalid_ids_before_preference_access(self):
        body = self.method("public static void record(", "public static int percent(")
        guard = body.index("!PdfRecentHistory.isValidId(id)")
        self.assertLess(guard, body.index("prefs(c)"))

    def test_percent_does_not_read_invalid_preference_keys(self):
        body = self.method("public static int percent(", "public static void move(")
        guard = body.index("!PdfRecentHistory.isValidId(id)")
        self.assertLess(guard, body.index("prefs(c)"))

    def test_move_validates_both_ids_before_mutation(self):
        body = SOURCE.split("public static void move(", 1)[1].split("\n    }\n}", 1)[0]
        guard = body.index("!PdfRecentHistory.isValidId(oldId)")
        self.assertIn("!PdfRecentHistory.isValidId(newId)", body)
        self.assertLess(guard, body.index("prefs(c)"))
        self.assertLess(guard, body.index("p.edit()"))

    def test_existing_collision_and_durable_commit_guards_remain(self):
        body = SOURCE.split("public static void move(", 1)[1].split("\n    }\n}", 1)[0]
        self.assertIn("Destination already has reading progress", body)
        self.assertIn(".remove(oldId).commit()", body)
        self.assertIn("Could not persist PDF reading progress migration", body)


if __name__ == "__main__":
    unittest.main()
