import unittest
from pathlib import Path


SOURCE = Path("app/src/main/java/com/study/pwjarvis/PdfStudyStorage.java")


class PdfStudyMetadataKeyTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.source = SOURCE.read_text(encoding="utf-8")

    def test_new_document_keys_use_sha256(self):
        self.assertIn('MessageDigest.getInstance("SHA-256")', self.source)
        self.assertIn('document.getBytes(StandardCharsets.UTF_8)', self.source)
        self.assertIn('String.format(Locale.ROOT, "%02x"', self.source)

    def test_legacy_hash_is_read_only_compatibility_path(self):
        self.assertIn("private static String legacyKey(String document)", self.source)
        self.assertIn('p.getString(legacyBookmarksKey(document), "[]")', self.source)
        self.assertIn('"note_" + legacyKey(document) + "_" + page', self.source)
        self.assertNotIn('putString(legacyBookmarksKey(', self.source)

    def test_empty_note_is_tombstone_not_legacy_fallback(self):
        self.assertIn("if (p.contains(current)) return p.getString(current, \"\");", self.source)
        self.assertIn("putString(k, note).apply()", self.source)

    def test_move_copies_old_keys_without_deleting_source(self):
        self.assertIn("legacyNotePrefix(oldId)", self.source)
        self.assertIn("legacyBookmarksKey(oldId)", self.source)
        self.assertIn("update.putString(target, (String) entry.getValue())", self.source)
        self.assertIn("Old keys are deliberately retained", self.source)
        self.assertNotIn("update.remove(from)", self.source)

    def test_known_java_hash_collision_no_longer_defines_new_key(self):
        self.assertEqual(hash_java("Aa"), hash_java("BB"))
        self.assertEqual(len("Aa"), len("BB"))
        self.assertIn('MessageDigest.getInstance("SHA-256")', self.source)


def hash_java(value):
    result = 0
    for char in value:
        result = (31 * result + ord(char)) & 0xffffffff
    return result if result < 0x80000000 else result - 0x100000000


if __name__ == "__main__":
    unittest.main()
