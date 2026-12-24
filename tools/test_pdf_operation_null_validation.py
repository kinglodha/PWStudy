import pathlib
import re
import unittest

ROOT = pathlib.Path(__file__).resolve().parents[1]
MERGE = (ROOT / "app/src/main/java/com/study/pwjarvis/PdfMerge.java").read_text()
COPY = (ROOT / "app/src/main/java/com/study/pwjarvis/PdfCopyTools.java").read_text()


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


class PdfOperationNullValidationTests(unittest.TestCase):
    def test_merge_rejects_null_destination_before_scheme_access(self):
        body = method(MERGE, "static void write(")
        self.assertRegex(body, r"destination\s*==\s*null\s*\|\|")
        self.assertLess(body.index("destination == null"), body.index("destination.getScheme()"))

    def test_merge_rejects_null_selection_and_items(self):
        body = method(MERGE, "static void write(")
        self.assertIn("files == null", body)
        self.assertIn("item == null", body)
        self.assertLess(body.index("item == null"), body.index("item.id"))

    def test_publish_rejects_null_or_missing_result_and_destination(self):
        body = method(MERGE, "static void publish(")
        self.assertIn("result == null || destination == null", body)
        self.assertIn("!result.isFile()", body)

    def test_copy_destination_requires_verifiable_distinct_identities(self):
        body = method(COPY, "private static void checkDestination(")
        for guard in ("source==null", "dest==null", "sourceIdentity==null",
                      "destinationIdentity==null", "sourceIdentity.equals(destinationIdentity)"):
            self.assertIn(guard, body)

    def test_protect_rejects_null_password_before_string_methods(self):
        body = method(COPY, "static void protect(")
        self.assertIn("password==null || password.isEmpty()", body)
        self.assertLess(body.index("password==null"), body.index("password.getBytes"))

    def test_image_conversion_rejects_null_list_and_elements(self):
        body = method(COPY, "static void images(")
        self.assertIn("sources==null", body)
        self.assertIn("dest==null", body)
        self.assertIn("uri==null", body)
        self.assertLess(body.index("uri==null"), body.index("uri.toString()"))


if __name__ == "__main__":
    unittest.main()
