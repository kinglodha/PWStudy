import pathlib
import unittest

ROOT = pathlib.Path(__file__).resolve().parents[1]
COVERS = (ROOT / "app/src/main/java/com/study/pwjarvis/PdfCovers.java").read_text()
MAIN = (ROOT / "app/src/main/java/com/study/pwjarvis/MainActivity.java").read_text()
MANAGER = (ROOT / "app/src/main/java/com/study/pwjarvis/PdfManagerActivity.java").read_text()


def method(source, signature):
    start = source.index(signature)
    brace = source.index("{", start)
    depth = 0
    for index in range(brace, len(source)):
        if source[index] == "{":
            depth += 1
        elif source[index] == "}":
            depth -= 1
            if depth == 0:
                return source[brace + 1:index]
    raise AssertionError("Unclosed method: " + signature)


class PdfNullUriRecoveryTests(unittest.TestCase):
    def test_uri_parser_rejects_null_and_empty_identifiers(self):
        body = method(COVERS, "static Uri uri(")
        self.assertRegex(body, r"id\s*==\s*null\s*\|\|\s*id\.isEmpty\(\)")
        self.assertLess(body.index("id == null"), body.index("id.startsWith"))

    def test_open_returns_io_error_for_missing_uri(self):
        body = method(COVERS, "static ParcelFileDescriptor open(")
        self.assertIn("uri == null", body)
        self.assertLess(body.index("uri == null"), body.index("uri.getScheme()"))

    def test_recent_pdf_loader_skips_missing_uri_before_to_string(self):
        start = MAIN.index("for (String id : PdfRecentHistory.ids(this))")
        body = MAIN[start:MAIN.index("loaded.add(recentItem", start)]
        self.assertIn("uri == null", body)
        self.assertLess(body.index("uri == null"), body.index("uri.toString()"))

    def test_file_manager_share_rejects_missing_uri(self):
        self.assertIn("if(uri==null) throw new SecurityException();", MANAGER)

    def test_file_manager_rename_rejects_missing_uri(self):
        body = method(MANAGER, "private void rename")
        self.assertIn("uri == null", body)
        self.assertLess(body.index("uri == null"), body.index("uri.getScheme()"))


if __name__ == "__main__":
    unittest.main()
