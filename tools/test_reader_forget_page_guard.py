#!/usr/bin/env python3
"""Source regression guard for best-effort PDF progress deletion."""
from pathlib import Path
import re
import unittest

SOURCE = Path(__file__).resolve().parents[1] / "app/src/main/java/com/study/pwjarvis/PdfReaderSettings.java"

class ForgetPageSafetyTest(unittest.TestCase):
    def test_forget_page_does_not_crash_settings_on_storage_failure(self):
        source = SOURCE.read_text(encoding="utf-8")
        method = source.split("public static boolean forgetPage(Context c, String document)", 1)[1]
        method = method.split("public static void reset(", 1)[0]
        self.assertIn("if (document == null || document.isEmpty()) return false;", method)
        self.assertIn("catch (RuntimeException error)", method)
        self.assertRegex(method, r"catch \(RuntimeException error\)\s*\{[^}]*return false;")
        self.assertIn(".commit()", method)
        self.assertIn(".remove(pageKey(document))", method)
        self.assertIn(".remove(legacyPageKey(document))", method)

if __name__ == "__main__":
    unittest.main()
