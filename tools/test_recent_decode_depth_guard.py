"""Source regression contract for bounded Recent PDF URI decoding.

Run: python3 -m unittest discover -s tools -p 'test_recent_decode_depth_guard.py'
Device/provider behavior still requires Android integration testing.
"""
from pathlib import Path
import unittest

SOURCE = Path(__file__).resolve().parents[1] / "app/src/main/java/com/study/pwjarvis/PdfRecentHistory.java"


class RecentDecodeDepthGuard(unittest.TestCase):
    def test_uninspected_nested_escape_is_rejected(self):
        source = SOURCE.read_text(encoding="utf-8")
        method = source[source.index("private static boolean validId("):
                        source.index("/** Ignore malformed historical entries", source.index("private static boolean validId("))]
        self.assertIn("for (int depth = 0; depth < 4; depth++)", method)
        self.assertIn("if (!Uri.decode(decoded).equals(decoded)) return false;", method)
        self.assertLess(method.index("for (int depth = 0; depth < 4; depth++)"),
                        method.index("if (!Uri.decode(decoded).equals(decoded)) return false;"))
        self.assertLess(method.index("if (!Uri.decode(decoded).equals(decoded)) return false;"),
                        method.index('if (decoded.startsWith("//")) return false;'))


if __name__ == "__main__":
    unittest.main()
