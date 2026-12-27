import pathlib
import re
import unittest


ROOT = pathlib.Path(__file__).resolve().parents[1]
SOURCE = ROOT / "app/src/main/java/com/study/pwjarvis/PdfManagerActivity.java"


class FileManagerIntegerPreferenceRecoveryTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.source = SOURCE.read_text(encoding="utf-8")

    def test_integer_preferences_use_the_guarded_reader(self):
        direct_reads = re.findall(r"prefs\(\)\.getInt\s*\(", self.source)
        self.assertEqual([], direct_reads,
                         "Use safeInt so a wrong-typed stored preference cannot crash the manager.")

    def test_guarded_reader_catches_runtime_type_mismatches(self):
        match = re.search(
            r"private int safeInt\(String key,int fallback\)\s*\{(.*?)\n    \}",
            self.source, re.S)
        self.assertIsNotNone(match, "The file manager must retain its safe integer preference reader.")
        body = match.group(1)
        self.assertRegex(body, r"prefs\(\)\.getInt\(key,fallback\)")
        self.assertRegex(body, r"catch\s*\(RuntimeException\s+\w+\)")
        self.assertRegex(body, r"return fallback\s*;")

    def test_integer_preference_failure_is_logged_with_key_context(self):
        match = re.search(
            r"private int safeInt\(String key,int fallback\)\s*\{(.*?)\n    \}",
            self.source, re.S)
        self.assertIsNotNone(match)
        self.assertIn("TweakPdfManager", match.group(1))
        self.assertIn("Could not read PDF manager number:", match.group(1))
        self.assertIn("+key", match.group(1))


if __name__ == "__main__":
    unittest.main()
