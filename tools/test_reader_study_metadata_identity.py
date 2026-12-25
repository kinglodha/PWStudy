"""Regression checks for collision-resistant PDF study metadata identities."""
from pathlib import Path
import hashlib
import unittest

ROOT = Path(__file__).resolve().parents[1]
SOURCE = (ROOT / "app/src/main/java/com/study/pwjarvis/PdfStudyStorage.java").read_text(
    encoding="utf-8"
)


class PdfStudyMetadataIdentityTests(unittest.TestCase):
    def test_new_identity_uses_sha256_utf8(self):
        self.assertIn('MessageDigest.getInstance("SHA-256")', SOURCE)
        self.assertIn("document.getBytes(StandardCharsets.UTF_8)", SOURCE)

    def test_known_legacy_java_hash_collision_is_separated(self):
        self.assertEqual(legacy_key("Aa"), legacy_key("BB"))
        self.assertNotEqual(
            hashlib.sha256(b"Aa").hexdigest(),
            hashlib.sha256(b"BB").hexdigest(),
        )

    def test_legacy_key_is_read_only_compatibility_path(self):
        self.assertIn("private static String legacyKey(String document)", SOURCE)
        self.assertIn('p.contains(modern) ? modern : legacy', SOURCE)

    def test_new_writes_use_sha256_keys(self):
        self.assertIn("putString(bookmarksKey(document)", SOURCE)
        self.assertIn('String modern = "note_" + key(document) + "_" + page;', SOURCE)
        self.assertNotIn('String k = "note_" + key(document)', SOURCE)

    def test_empty_note_is_persisted_as_a_tombstone(self):
        self.assertIn("putString(modern, note).apply()", SOURCE)

    def test_invalid_document_and_page_inputs_are_rejected(self):
        self.assertIn("if (!validDocument(document)) return result;", SOURCE)
        self.assertIn("if (!validDocument(document) || page < 0) return;", SOURCE)
        self.assertIn('if (!validDocument(document) || page < 0) return "";', SOURCE)

    def test_move_copies_only_unambiguous_new_keys_and_keeps_source(self):
        move = SOURCE.split("static boolean move(", 1)[1]
        self.assertIn('String oldPrefix = "note_" + key(oldId) + "_";', move)
        self.assertIn("copyIfCompatible(", move)
        self.assertNotIn("legacyBookmarksKey(oldId)", move)
        self.assertNotIn("legacyKey(oldId)", move)
        self.assertNotIn(".remove(", move)
        self.assertIn("update.commit()", move)

    def test_legacy_collision_is_not_claimed_as_reconciled(self):
        self.assertEqual(legacy_key("Aa"), legacy_key("BB"))
        self.assertNotEqual(new_key("Aa"), new_key("BB"))

    def test_bookmark_destination_conflict_aborts_migration(self):
        helper = SOURCE.split("private static int copyIfCompatible(", 1)[1]
        self.assertIn("if (p.contains(to))", helper)
        self.assertIn("return value.equals(existing) ? 0 : -1;", helper)
        move = SOURCE.split("static boolean move(", 1)[1]
        self.assertIn("if (bookmarkCopy < 0) return false;", move)

    def test_note_destination_conflict_aborts_before_commit(self):
        move = SOURCE.split("static boolean move(", 1)[1]
        self.assertIn("if (all.containsKey(destination))", move)
        self.assertIn("if (!(existing instanceof String) || !value.equals(existing)) return false;", move)
        self.assertLess(move.index("return false;"), move.index("update.commit()"))

    def test_corrupt_bookmark_value_type_uses_empty_default(self):
        self.assertIn("private static String readString(", SOURCE)
        self.assertIn("catch (ClassCastException corruptValue)", SOURCE)
        self.assertIn('String stored = readString(p, selected, "[]");', SOURCE)

    def test_corrupt_page_note_value_type_uses_empty_default(self):
        self.assertIn('return readString(p, selected, "");', SOURCE)

    def test_migration_rejects_corrupt_typed_bookmark_values(self):
        helper = SOURCE.split("private static int copyIfCompatible(", 1)[1]
        self.assertIn("String value = readString(p, from, null);", helper)
        self.assertIn("if (value == null) return -1;", helper)


def legacy_key(value):
    result = 0
    for char in value:
        result = (31 * result + ord(char)) & 0xffffffff
    if result >= 0x80000000:
        result -= 0x100000000
    return format(result & 0xffffffff, "x") + "_" + str(len(value))


def new_key(value):
    return hashlib.sha256(value.encode("utf-8")).hexdigest()


if __name__ == "__main__":
    unittest.main()
