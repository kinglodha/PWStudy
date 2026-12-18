"""Regression guard for nested percent-encoded control characters in Recent PDFs."""
from pathlib import Path
import unittest

SOURCE = (Path(__file__).resolve().parents[1] /
          "app/src/main/java/com/study/pwjarvis/PdfRecentHistory.java")


class RecentPdfNestedEncodingTest(unittest.TestCase):
    def test_encoded_authority_style_local_paths_are_rejected(self):
        source = SOURCE.read_text(encoding="utf-8")
        block = source.split("private static boolean validId(String id)", 1)[1].split(
            "public static List<String> ids(", 1)[0]
        self.assertIn('if (decoded.startsWith("//")) return false;', block)
        self.assertLess(block.index('if (decoded.startsWith("//")) return false;'),
                        block.index('if (id.startsWith("/"))'))
        self.assertLess(block.index("String next = Uri.decode(decoded);"),
                        block.index('if (decoded.startsWith("//")) return false;'))

    def test_bounded_repeated_decode_precedes_uri_handling(self):
        source = SOURCE.read_text(encoding="utf-8")
        start = source.index("private static boolean validId(String id)")
        end = source.index("public static List<String> ids(", start)
        block = source[start:end]
        self.assertIn("for (int depth = 0; depth < 4; depth++)", block)
        self.assertIn("String next = Uri.decode(decoded);", block)
        self.assertIn("if (ch < 0x20 || ch == 0x7f) return false;", block)
        self.assertLess(block.index("String next = Uri.decode(decoded);"),
                        block.index("Uri uri = Uri.parse(id);"))
        self.assertIn("if (next.equals(decoded)) break;", block)


if __name__ == "__main__":
    unittest.main()
