"""Regression checks for collision-safe PDF study metadata identifiers."""
from pathlib import Path
import unittest

ROOT = Path(__file__).resolve().parents[1]
SOURCE = (ROOT / "app/src/main/java/com/study/pwjarvis/PdfStudyStorage.java").read_text()


class PdfStudyMetadataKeyIsolation(unittest.TestCase):
    def test_new_keys_use_sha256_not_java_hash_code(self):
        key = SOURCE.split("private static String key(String document)", 1)[1].split(
            "private static String legacyKey", 1)[0]
        self.assertIn('MessageDigest.getInstance("SHA-256")', key)
        self.assertIn("document.getBytes(StandardCharsets.UTF_8)", key)
        self.assertNotIn("document.hashCode()", key)

    def test_legacy_hash_namespace_is_read_only_compatibility_path(self):
        legacy = SOURCE.split("private static String legacyKey", 1)[1].split(
            "private static String bookmarksKey", 1)[0]
        self.assertIn("document.hashCode()", legacy)
        reader = SOURCE.split("private static String readString", 1)[1].split(
            "public static List<Integer> bookmarks", 1)[0]
        self.assertIn("values.containsKey(current) ? values.get(current) : values.get(legacy)", reader)

    def test_legacy_metadata_is_copied_not_deleted_during_move(self):
        move = SOURCE.split("static void move", 1)[1]
        self.assertIn("boolean legacy = false;", move)
        self.assertIn("legacy = true;", move)
        self.assertIn("if (!legacy) update.remove(from);", move)
        self.assertIn("snapshot.containsKey(to)", move)

    def test_invalid_document_and_page_inputs_are_ignored(self):
        self.assertIn("document != null && !document.trim().isEmpty() && page >= 0", SOURCE)
        self.assertIn("if (c == null || !valid(document, page)) return;", SOURCE)\n        self.assertIn("edit.putString(k, note);", SOURCE)\n        self.assertIn("tombstone", SOURCE)
        self.assertIn('if (c == null || !valid(document, page)) return "";', SOURCE)


if __name__ == "__main__":
    unittest.main()
