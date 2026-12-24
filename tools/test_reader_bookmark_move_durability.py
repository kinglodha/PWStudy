#!/usr/bin/env python3
"""Regression contract for safe, durable PDF bookmark identity migration."""
from pathlib import Path
import unittest

SOURCE = (
    Path(__file__).resolve().parents[1]
    / "app/src/main/java/com/study/pwjarvis/PdfBookmarks.java"
)


class BookmarkMoveDurabilityTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        text = SOURCE.read_text(encoding="utf-8")
        cls.move = text.split(
            "public static boolean move(Context context, String oldUri, String newUri) {",
            1,
        )[1].split(
            "/** Copy for the UI", 1
        )[0]

    def test_identical_document_identity_is_a_safe_noop(self):
        self.assertIn("if (from.equals(to)) return true;", self.move)

    def test_missing_source_bookmarks_are_a_safe_noop(self):
        self.assertIn("if (!p.contains(from)) return true;", self.move)

    def test_existing_destination_bookmarks_are_never_overwritten(self):
        collision = self.move.index("if (p.contains(to)) return false;")
        write = self.move.index(".putString(to, json)")
        self.assertLess(collision, write)

    def test_missing_source_payload_is_reported_as_incomplete(self):
        self.assertIn("if (json == null) return false;", self.move)

    def test_malformed_json_is_rejected_before_source_removal(self):
        validation = self.move.index("new JSONArray(json)")
        removal = self.move.index(".remove(from)")
        self.assertLess(validation, removal)
        self.assertIn("catch (JSONException invalid)", self.move)
        self.assertIn("return false;", self.move[validation:removal])

    def test_move_is_durable_and_removes_source_only_in_same_commit(self):
        self.assertIn("p.edit().putString(to, json).remove(from).commit()", self.move)
        self.assertNotIn(".remove(from).apply()", self.move)


if __name__ == "__main__":
    unittest.main()
