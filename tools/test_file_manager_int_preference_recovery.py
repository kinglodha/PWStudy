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

    def safe_int_method(self):
        match = re.search(
            r"private int safeInt\(String key,int fallback\)\s*\{\s*"
            r"try\s*\{(.*?)\}\s*catch\(RuntimeException ex\)\s*\{(.*?)\}",
            self.source,
            re.DOTALL)
        self.assertIsNotNone(match, "Expected guarded integer preference reader")
        return match.group(1), match.group(2), match.span()

    def test_integer_reader_returns_fallback_on_runtime_type_mismatch(self):
        read_body, recovery_body, _ = self.safe_int_method()
        self.assertIn("prefs().getInt(key,fallback)", read_body)
        self.assertIn("return fallback", recovery_body)
        self.assertIn("Log.w", recovery_body)

    def test_integer_preference_reads_are_confined_to_guarded_reader(self):
        _, _, span = self.safe_int_method()
        source_without_guarded_reader = self.source[:span[0]] + self.source[span[1]:]
        self.assertNotRegex(source_without_guarded_reader, r"prefs\(\)\.getInt\s*\(")


if __name__ == "__main__":
    unittest.main()
