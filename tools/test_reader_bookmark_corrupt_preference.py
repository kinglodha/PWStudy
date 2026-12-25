"""Regression checks for corrupt PDF bookmark SharedPreferences value types."""
from pathlib import Path
import unittest

ROOT = Path(__file__).resolve().parents[1]
SOURCE = (ROOT / "app/src/main/java/com/study/pwjarvis/PdfBookmarks.java").read_text(
    encoding="utf-8"
)


class PdfBookmarkCorruptPreferenceTests(unittest.TestCase):
    def test_typed_read_is_guarded(self):
        self.assertIn("private static String readString(", SOURCE)
        self.assertIn("preferences.getString(name, fallback)", SOURCE)
        self.assertIn("catch (ClassCastException corruptValue)", SOURCE)

    def test_bookmark_listing_uses_guarded_read(self):
        listing = SOURCE.split("public static List<Entry> list(", 1)[1].split(
            "/** Adds or renames", 1
        )[0]
        self.assertIn("parse(readString(prefs(context), key(documentUri), null))", listing)
        self.assertNotIn(".getString(", listing)

    def test_move_rejects_corrupt_source_without_deleting_it(self):
        move = SOURCE.split("public static boolean move(", 1)[1].split(
            "/** Copy for the UI", 1
        )[0]
        self.assertIn("String json = readString(p, from, null);", move)
        self.assertIn("if (json == null) return false;", move)
        self.assertLess(move.index("if (json == null) return false;"), move.index("p.edit()"))
        self.assertIn(".remove(from).commit()", move)

    def test_export_returns_safe_empty_backup_for_corrupt_type(self):
        export = SOURCE.split("public static String exportJson(", 1)[1].split(
            "/** Validate complete backup", 1
        )[0]
        self.assertIn('readString(prefs(context), key(documentUri), "[]")', export)
        self.assertNotIn(".getString(", export)

    def test_android_smoke_exercises_corrupt_preference_types(self):
        smoke = (ROOT / "app/src/androidTest/java/com/study/pwjarvis/PdfSmoke.java").read_text(
            encoding="utf-8"
        )
        self.assertIn("testBookmarkCorruptPreference();", smoke)
        method = smoke.split("private void testBookmarkCorruptPreference()", 1)[1].split(
            "private void testCopies", 1
        )[0]
        self.assertIn(".putInt(integerKey,17)", method)
        self.assertIn(".putBoolean(booleanKey,true)", method)
        self.assertIn("PdfBookmarks.list(app,integerId).isEmpty()", method)
        self.assertIn("bookmarks.getInt(integerKey,-1)==17", method)
        self.assertIn("bookmarks.getBoolean(booleanKey,false)", method)

    def test_all_bookmark_string_reads_use_one_guard(self):
        self.assertEqual(SOURCE.count(".getString("), 1)
        self.assertIn("return preferences.getString(name, fallback);", SOURCE)


if __name__ == "__main__":
    unittest.main()
