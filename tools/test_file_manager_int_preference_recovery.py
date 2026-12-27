import pathlib
import re
import unittest


ROOT = pathlib.Path(__file__).resolve().parents[1]
SOURCE = ROOT / "app/src/main/java/com/study/pwjarvis/PdfManagerActivity.java"


class FileManagerPreferenceRecoveryTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.source = SOURCE.read_text(encoding="utf-8")

    def method_body(self, signature):
        match = re.search(
            re.escape(signature) + r"\s*\{([^\n]*)\}",
            self.source)
        self.assertIsNotNone(match, "Expected guarded preference helper: " + signature)
        return match.group(1)

    def test_string_set_reader_recovers_from_runtime_type_mismatch(self):
        body = self.method_body("private Set<String> stored(String key)")
        self.assertIn("prefs().getStringSet(key,Collections.emptySet())", body)
        self.assertIn("catch(RuntimeException e)", body)
        self.assertIn("value==null?new HashSet<>():new HashSet<>(value)", body)

    def test_boolean_reader_returns_caller_fallback_on_mismatch(self):
        body = self.method_body("private boolean safeBoolean(String key,boolean fallback)")
        self.assertIn("prefs().getBoolean(key,fallback)", body)
        self.assertIn("catch(RuntimeException e)", body)
        self.assertIn("return fallback", body)

    def test_string_reader_handles_wrong_type_and_null_values(self):
        body = self.method_body("private String safeString(String key,String fallback)")
        self.assertIn("prefs().getString(key,fallback)", body)
        self.assertIn("value==null?fallback:value", body)
        self.assertIn("catch(RuntimeException e)", body)
        self.assertIn("return fallback", body)

    def test_file_manager_does_not_use_unhandled_integer_preference_reads(self):
        self.assertNotRegex(self.source, r"prefs\(\)\.getInt\s*\(")


if __name__ == "__main__":
    unittest.main()
