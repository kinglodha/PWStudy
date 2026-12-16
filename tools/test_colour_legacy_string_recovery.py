"""Source regression checks for non-destructive legacy colour recovery."""
from pathlib import Path
import unittest

SOURCE = (Path(__file__).resolve().parents[1] /
          "app/src/main/java/com/study/pwjarvis/AdvancedColours.java")


class LegacyColourRecovery(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.source = SOURCE.read_text(encoding="utf-8")
        cls.getter = cls.source.split("public static int get(Context context, String key) {", 1)[1].split(
            "public static void save(", 1)[0]

    def test_int_read_remains_primary_and_unsupported_slots_are_rejected(self):
        self.assertIn("int fallback = defaultFor(key);", self.getter)
        self.assertIn("return prefs(context).getInt(key, fallback);", self.getter)

    def test_legacy_hex_only_on_type_mismatch(self):
        self.assertIn("catch (ClassCastException legacyType)", self.getter)
        self.assertIn("Object stored = prefs(context).getAll().get(key);", self.getter)
        self.assertIn("stored instanceof String", self.getter)
        self.assertIn('hex.matches("#[0-9a-fA-F]{6}([0-9a-fA-F]{2})?")', self.getter)
        self.assertIn("return parseHex(hex);", self.getter)

    def test_malformed_or_unavailable_preferences_keep_safe_default(self):
        self.assertIn("catch (RuntimeException readError)", self.getter)
        self.assertIn("catch (RuntimeException error)", self.getter)
        self.assertGreaterEqual(self.getter.count("return fallback;"), 2)

    def test_read_never_rewrites_or_discards_saved_values(self):
        for forbidden in (".edit()", ".remove(", ".clear()", ".putInt(", ".putString("):
            self.assertNotIn(forbidden, self.getter)


if __name__ == "__main__":
    unittest.main()
