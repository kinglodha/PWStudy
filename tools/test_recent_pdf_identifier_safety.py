"""Source-level regression checks for safe Recent PDF identifiers."""
from pathlib import Path
import unittest

SOURCE = (Path(__file__).resolve().parents[1] /
          "app/src/main/java/com/study/pwjarvis/PdfRecentHistory.java").read_text()


class RecentPdfIdentifierSafety(unittest.TestCase):
    def validator(self):
        return SOURCE.split("private static boolean validId(String id)", 1)[1].split(
            "/** Ignore malformed historical entries", 1)[0]

    def test_rejects_control_characters_before_local_path_acceptance(self):
        validator = self.validator()
        self.assertIn("ch < 0x20 || ch == 0x7f", validator)
        self.assertLess(validator.index("ch < 0x20"), validator.index('id.startsWith("/")'))

    def test_rejects_ambiguous_double_slash_paths(self):
        validator = self.validator()
        self.assertLess(validator.index('id.startsWith("//")'),
                        validator.index('id.startsWith("/")'))

    def test_encoded_controls_are_rejected_before_provider_access(self):
        validator = self.validator()
        self.assertIn("String decoded = id;", validator)
        self.assertIn("String next = Uri.decode(decoded);", validator)
        self.assertIn("for (int depth = 0; depth < 4; depth++)", validator)
        self.assertIn("next.charAt(i)", validator)
        self.assertLess(validator.index("Uri.decode(decoded)"), validator.index("Uri.parse(id)"))
        self.assertLess(validator.index("next.charAt(i)"), validator.index("uri.getAuthority()"))

    def test_content_uri_requires_document_path_and_authority(self):
        validator = self.validator()
        self.assertIn("String path = uri.getPath();", validator)
        self.assertIn('path == null || path.isEmpty()', validator)
        self.assertIn('uri.getAuthority() == null || uri.getAuthority().isEmpty()', validator)
        self.assertLess(validator.index('if ("content".equalsIgnoreCase(scheme))'),
                        validator.index('if ("file".equalsIgnoreCase(scheme))'))

    def test_content_uri_directory_suffix_is_rejected_after_bounded_decoding(self):
        validator = self.validator()
        content = validator.split('if ("content".equalsIgnoreCase(scheme))', 1)[1].split(
            'if ("file".equalsIgnoreCase(scheme))', 1)[0]
        self.assertIn("for (int depth = 1; depth < 4 && path.indexOf('%') >= 0; depth++)", content)
        self.assertIn("path = Uri.decode(path);", content)
        self.assertIn('!path.endsWith("/")', content)
        self.assertIn('!path.startsWith("//")', content)

    def test_file_uri_directory_path_with_query_is_rejected(self):
        branch = self.validator().split('if ("file".equalsIgnoreCase(scheme))', 1)[1]
        self.assertIn("Uri.decode(path)", branch)
        self.assertIn("!path.endsWith(\"/\")", branch)
        self.assertLess(branch.index("uri.getPath()"), branch.index("Uri.decode(path)"))

    def test_history_reads_and_writes_share_validation(self):
        self.assertIn("if (validId(id)) uniqueIds.add(id)", SOURCE)
        self.assertIn("if (!validId(id)) return;", SOURCE)
        self.assertIn("if (!validId(oldId) || !validId(newId)) return;", SOURCE)


if __name__ == "__main__":
    unittest.main()
