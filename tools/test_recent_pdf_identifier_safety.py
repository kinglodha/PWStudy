"""Source-level regression checks for safe Recent PDF identifiers."""
from pathlib import Path
import unittest

SOURCE = (Path(__file__).resolve().parents[1] /
          "app/src/main/java/com/study/pwjarvis/PdfRecentHistory.java").read_text()


class RecentPdfIdentifierSafety(unittest.TestCase):
    def test_rejects_control_characters_before_local_path_acceptance(self):
        validator = SOURCE.split("private static boolean validId(String id)", 1)[1].split(
            "/** Ignore malformed historical entries", 1)[0]
        self.assertIn("ch < 0x20 || ch == 0x7f", validator)
        self.assertLess(validator.index("ch < 0x20"), validator.index('id.startsWith("/")'))

    def test_rejects_ambiguous_double_slash_paths(self):
        validator = SOURCE.split("private static boolean validId(String id)", 1)[1].split(
            "/** Ignore malformed historical entries", 1)[0]
        self.assertLess(validator.index('id.startsWith("//")'),
                        validator.index('id.startsWith("/")'))

    def test_encoded_controls_are_rejected_before_provider_access(self):
        validator = SOURCE.split("private static boolean validId(String id)", 1)[1].split(
            "/** Ignore malformed historical entries", 1)[0]
        self.assertIn("String decoded = id;", validator)
        self.assertIn("String next = Uri.decode(decoded);", validator)
        self.assertIn("for (int depth = 0; depth < 4; depth++)", validator)
        self.assertIn("next.charAt(i)", validator)
        self.assertLess(validator.index("Uri.decode(decoded)"), validator.index("Uri.parse(id)"))
        self.assertLess(validator.index("next.charAt(i)"), validator.index("uri.getAuthority()"))

    def test_content_uri_requires_document_path(self):
        validator = SOURCE.split("private static boolean validId(String id)", 1)[1].split(
            "/** Ignore malformed historical entries", 1)[0]
        self.assertIn("String path = uri.getPath();", validator)
        self.assertIn('path != null && !path.isEmpty() && !"/".equals(path)', validator)
        self.assertLess(validator.index('if ("content".equalsIgnoreCase(scheme))'),
                        validator.index('if ("file".equalsIgnoreCase(scheme))'))

    def test_content_uri_directory_suffix_is_rejected_independent_of_query(self):
        validator = SOURCE.split('if ("content".equalsIgnoreCase(scheme))', 1)[1].split(
            'if ("file".equalsIgnoreCase(scheme))', 1)[0]
        self.assertIn('String path = uri.getPath();', validator)
        self.assertIn('path = Uri.decode(path);', validator)
        self.assertIn('!path.endsWith("/")', validator)
        self.assertLess(validator.index('uri.getPath()'), validator.index('Uri.decode(path)'))
        self.assertLess(validator.index('Uri.decode(path)'), validator.index('!path.endsWith("/")'))

    def test_content_uri_rejects_decoded_authority_style_path(self):
        branch = SOURCE.split('if ("content".equalsIgnoreCase(scheme))', 1)[1].split(
            'if ("file".equalsIgnoreCase(scheme))', 1)[0]
        self.assertIn('!path.startsWith("//")', branch)
        self.assertLess(branch.index('Uri.decode(path)'),
                        branch.index('!path.startsWith("//")'))

    def test_encoded_controls_are_checked_for_absolute_local_paths(self):
        validator = SOURCE.split("private static boolean validId(String id)", 1)[1].split(
            "/** Ignore malformed historical entries", 1)[0]
        local = validator.index('if (id.startsWith("/"))')
        self.assertLess(validator.index("Uri.decode(decoded)"), local)
        self.assertLess(validator.index("next.charAt(i)"), local)

    def test_filesystem_roots_cannot_enter_recent_pdf_history(self):
        validator = SOURCE.split("private static boolean validId(String id)", 1)[1].split(
            "/** Ignore malformed historical entries", 1)[0]
        self.assertIn('id.startsWith("/")) return id.length() > 1', validator)
        self.assertIn('path.startsWith("/") && path.length() > 1', validator)

    def test_encoded_directory_suffix_is_rejected_for_local_history(self):
        local = SOURCE.split('if (id.startsWith("/"))', 1)[1].split('Uri uri = Uri.parse(id)', 1)[0]
        self.assertIn('!decoded.endsWith("/")', local)

    def test_file_uri_directory_path_with_query_is_rejected(self):
        # A query can hide a trailing slash, or end in a slash itself.
        branch = SOURCE.split('if ("file".equalsIgnoreCase(scheme))', 1)[1].split(
            '/** Ignore malformed historical entries', 1)[0]
        self.assertIn('Uri.decode(path)', branch)
        self.assertIn('!path.endsWith("/")', branch)
        self.assertLess(branch.index('uri.getPath()'), branch.index('Uri.decode(path)'))
        self.assertLess(branch.index('Uri.decode(path)'), branch.index('!path.endsWith("/")'))

    def test_legacy_non_string_title_falls_back_to_filename(self):
        name_reader = SOURCE.split("public static String name(Context c, String id)", 1)[1].split(
            "// Serialize in-process history updates", 1)[0]
        self.assertIn('prefs(c).getAll().get("recent_name:" + id)', name_reader)
        self.assertIn("value instanceof String", name_reader)
        self.assertIn("Uri.parse(id).getLastPathSegment()", name_reader)

    def test_corrupt_preferences_do_not_hide_uri_filename(self):
        name_reader = SOURCE.split("public static String name(Context c, String id)", 1)[1].split(
            "// Serialize in-process history updates", 1)[0]
        self.assertIn('prefs(c).getAll().get("recent_name:" + id)', name_reader)
        self.assertIn('Uri.parse(id).getLastPathSegment()', name_reader)
        # Filename extraction must run after the preferences exception handler,
        # not inside a try block whose catch returns a generic "PDF" label.
        self.assertLess(name_reader.index('catch (RuntimeException error)'),
                        name_reader.index('Uri.parse(id).getLastPathSegment()'))
        self.assertIn('Could not read saved PDF display name', name_reader)

    def test_history_reads_and_writes_share_validation(self):
        self.assertIn("if (validId(id)) uniqueIds.add(id)", SOURCE)
        self.assertIn("if (!validId(id)) return;", SOURCE)
        self.assertIn("if (!validId(oldId) || !validId(newId)) return;", SOURCE)


if __name__ == "__main__":
    unittest.main()
