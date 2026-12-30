"""Source-level regression checks for safe Recent PDF identifiers."""
from pathlib import Path
import unittest

SOURCE = (Path(__file__).resolve().parents[1] /
          "app/src/main/java/com/study/pwjarvis/PdfRecentHistory.java").read_text()
VIEWPORT = (Path(__file__).resolve().parents[1] /
            "app/src/main/java/com/study/pwjarvis/PdfViewport.java").read_text()

SMOKE = (Path(__file__).resolve().parents[1] /
         "app/src/androidTest/java/com/study/pwjarvis/PdfSmoke.java").read_text()


class RecentPdfIdentifierSafety(unittest.TestCase):
    def test_identifier_length_is_bounded_before_uri_decoding(self):
        validator = SOURCE.split("private static boolean validId(String id)", 1)[1].split(
            "/** Shared guard", 1)[0]
        self.assertIn("MAX_ID_LENGTH = 8192", SOURCE)
        self.assertIn("id.length() > MAX_ID_LENGTH", validator)
        self.assertLess(validator.index("id.length() > MAX_ID_LENGTH"),
                        validator.index("Uri.decode(decoded)"))

    def test_viewport_metadata_reuses_recent_identifier_validation(self):
        self.assertIn("PdfRecentHistory.isValidId(id)", VIEWPORT)
        self.assertIn("PdfRecentHistory.isValidId(oldId)", VIEWPORT)
        self.assertIn("PdfRecentHistory.isValidId(newId)", VIEWPORT)
        self.assertIn("PdfRecentHistory.isValidId(id)", VIEWPORT.split("static void opened", 1)[1])

    def test_device_smoke_covers_oversized_history_and_viewport_ids(self):
        self.assertIn("String oversizedId = oversizedBuilder.toString();", SMOKE)
        self.assertIn("Oversized Recent PDF identifier was accepted", SMOKE)
        self.assertIn("Oversized viewport identifier was read", SMOKE)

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

    def test_content_uri_directory_suffix_is_rejected_after_decoding(self):
        branch = SOURCE.split('if ("content".equalsIgnoreCase(scheme))', 1)[1].split(
            'if ("file".equalsIgnoreCase(scheme))', 1)[0]
        self.assertIn('path = Uri.decode(path);', branch)
        self.assertIn('!path.endsWith("/")', branch)
        self.assertIn('!path.startsWith("//")', branch)
        self.assertLess(branch.index('Uri.decode(path)'), branch.index('!path.endsWith("/")'))

    def test_content_uri_path_validation_ignores_query_suffix(self):
        branch = SOURCE.split('if ("content".equalsIgnoreCase(scheme))', 1)[1].split(
            'if ("file".equalsIgnoreCase(scheme))', 1)[0]
        self.assertLess(branch.index('String path = uri.getPath();'),
                        branch.index('Uri.decode(path)'))
        self.assertIn('uri.getAuthority() != null && !uri.getAuthority().isEmpty()', branch)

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

    def test_history_reads_and_writes_share_validation(self):
        self.assertIn("if (validId(id)) uniqueIds.add(id)", SOURCE)
        self.assertIn("if (!validId(id)) return;", SOURCE)
        self.assertIn("if (!validId(oldId) || !validId(newId)) return;", SOURCE)

    def test_malformed_recovery_history_is_preserved_during_normal_record_and_rename(self):
        self.assertIn('String malformedRecovery="legacy-recovery-damaged";', SMOKE)
        self.assertIn('Recording replaced malformed recovery history', SMOKE)
        self.assertIn('Renaming replaced malformed recovery history', SMOKE)
        self.assertIn('Rename lost valid normal history beside malformed recovery data', SMOKE)

    def test_malformed_normal_history_is_preserved_in_recovery_set(self):
        record = SOURCE.split("public static synchronized void record", 1)[1].split(
            "/** Remove only this document", 1)[0]
        self.assertIn('boolean recover = raw != null && !(raw instanceof Set<?>);', record)
        self.assertIn('String key = recover ? "recent_recovery" : "recent";', record)
        self.assertIn('if (storedValue != null && !(storedValue instanceof Set<?>))', record)
        self.assertIn('history.edit().putString("recent","legacy-damaged")', SMOKE)
        self.assertIn('Recording replaced malformed normal history', SMOKE)
        self.assertIn('Rename did not preserve the recovery entry', SMOKE)


    def test_recent_ids_merges_normal_and_recovery_sets_without_duplicates(self):
        ids = SOURCE.split("public static List<String> ids(Context c)", 1)[1].split(
            "private static long timestamp", 1)[0]
        self.assertIn('Object recent = saved.get("recent");', ids)
        self.assertIn('Object recovered = saved.get("recent_recovery");', ids)
        self.assertIn("new Object[]{recent, recovered}", ids)
        self.assertIn("if (validId(id)) uniqueIds.add(id)", ids)
        self.assertIn("new ArrayList<>(uniqueIds)", ids)

    def test_recent_ids_sort_uses_one_snapshot_and_stable_tie_break(self):
        ids = SOURCE.split("public static List<String> ids(Context c)", 1)[1].split(
            "private static long timestamp", 1)[0]
        self.assertIn('saved.get("recent:" + a)', ids)
        self.assertIn('saved.get("recent:" + b)', ids)
        self.assertIn("Long.compare(tb, ta)", ids)
        self.assertIn("a.compareTo(b)", ids)
        self.assertNotIn("prefs(c).getLong", ids)

    def test_recent_ids_null_snapshot_returns_without_mutating_history(self):
        ids = SOURCE.split("public static List<String> ids(Context c)", 1)[1].split(
            "private static long timestamp", 1)[0]
        guard = ids.index("if (saved == null)")
        self.assertLess(guard, ids.index('saved.get("recent")'))
        self.assertIn("return new ArrayList<>();", ids[guard:])
        self.assertNotIn(".edit()", ids)

    def test_recent_ids_read_failure_is_non_destructive(self):
        ids = SOURCE.split("public static List<String> ids(Context c)", 1)[1].split(
            "private static long timestamp", 1)[0]
        self.assertIn("catch (RuntimeException error)", ids)
        self.assertIn("return new ArrayList<>();", ids)
        self.assertNotIn(".edit()", ids)


    def test_record_returns_on_null_snapshot_before_reading_history(self):
        record = SOURCE.split("public static synchronized void record", 1)[1].split(
            "/** Remove only this document", 1)[0]
        guard = record.index("if (snapshot == null)")
        self.assertLess(record.index("p.getAll()"), guard)
        self.assertLess(guard, record.index('snapshot.get("recent")'))
        self.assertIn("return;", record[guard:record.index('snapshot.get("recent")')])

    def test_time_returns_zero_for_null_snapshot(self):
        method = SOURCE.split("public static long time", 1)[1].split(
            "public static String name", 1)[0]
        self.assertIn("Map<String, ?> snapshot = prefs(c).getAll();", method)
        self.assertIn("snapshot == null ? 0L", method)
        self.assertIn("catch (RuntimeException error)", method)

    def test_time_rejects_invalid_identifier_before_preference_access(self):
        method = SOURCE.split("public static long time", 1)[1].split(
            "public static String name", 1)[0]
        self.assertIn("if (!validId(id)) return 0L;", method)
        self.assertLess(method.index("if (!validId(id))"),
                        method.index("prefs(c).getAll()"))

    def test_forget_removes_history_metadata_without_deleting_pdf(self):
        method = SMOKE.split("private void testRecentHistory(File original)", 1)[1].split(
            "private void testSettingsRecovery()", 1)[0]
        self.assertIn("PdfRecentHistory.forget(isolated,path);", method)
        self.assertIn('!history.getStringSet("recent",java.util.Collections.emptySet()).contains(path)', method)
        self.assertIn('!history.getStringSet("recent_recovery",java.util.Collections.emptySet()).contains(path)', method)
        self.assertIn('!history.contains("recent:"+path) && !history.contains("recent_name:"+path)', method)
        self.assertIn('check(original.isFile(),"Forget deleted the user\'s PDF file");', method)

        self.assertIn('PdfRecentHistory.rename(isolated,path,lateUri,"Late callback");', method)
        self.assertIn("Late rename callback resurrected a forgotten PDF", method)
        flow = SMOKE.split("public void onStart()", 1)[1].split("private AccessibilityNodeInfo waitForAppWindow", 1)[0]
        self.assertIn("testRecentHistory(file);", flow)





    def test_forget_returns_on_null_snapshot_before_creating_editor(self):
        method = SOURCE.split("static synchronized void forget", 1)[1].split(
            "public static synchronized void rename", 1)[0]
        guard = method.index("if (snapshot == null)")
        self.assertLess(method.index("p.getAll()"), guard)
        self.assertLess(guard, method.index("p.edit()"))
        self.assertIn("return;", method[guard:method.index("p.edit()")])
        self.assertIn("catch (RuntimeException error)", method)

    def test_rename_returns_on_null_snapshot_before_any_history_write(self):
        method = SOURCE.split("public static synchronized void rename", 1)[1]
        guard = method.index("if (snapshot == null)")
        self.assertLess(method.index("p.getAll()"), guard)
        self.assertLess(guard, method.index("p.edit()"))
        self.assertIn("return;", method[guard:method.index("p.edit()")])
        self.assertIn("catch (RuntimeException error)", method)


    def test_name_rejects_invalid_identifier_before_preference_access(self):
        method = SOURCE.split("public static String name", 1)[1].split(
            "public static synchronized void record", 1)[0]
        self.assertIn('if (!validId(id)) return "PDF";', method)
        self.assertLess(method.index("if (!validId(id))"),
                        method.index("prefs(c).getAll()"))
        self.assertIn('if (snapshot == null) return "PDF";', method)
        self.assertIn('snapshot.get("recent_name:" + id)', method)


    def test_viewport_smoke_uses_an_identifier_accepted_by_recent_history(self):
        self.assertIn(
            'final String id="content://com.study.tweek.ci/document/ci-viewport-malformed-state.pdf";',
            SMOKE,
        )
        self.assertNotIn('final String id="ci-viewport-malformed-state";', SMOKE)

    def test_display_names_are_bounded_and_control_free(self):
        self.assertIn("MAX_DISPLAY_NAME_LENGTH = 512", SOURCE)
        helper = SOURCE.split("static String safeDisplayName", 1)[1].split(
            "/** Accept device-local paths", 1)[0]
        self.assertIn("value.codePointAt(offset)", helper)
        self.assertIn("Character.MIN_SURROGATE", helper)
        self.assertIn("Character.MAX_SURROGATE", helper)
        self.assertIn("Character.isISOControl(codePoint)", helper)
        self.assertIn("cleaned.length() + width > MAX_DISPLAY_NAME_LENGTH", helper)
        self.assertIn("safeDisplayName((String) value)", SOURCE)
        record = SOURCE.split("public static synchronized void record", 1)[1].split(
            "/** Remove only this document", 1)[0]
        self.assertIn("String displayName = safeDisplayName(name);", record)
        rename = SOURCE.split("public static synchronized void rename", 1)[1]
        self.assertIn("String displayName = safeDisplayName(name);", rename)
        self.assertIn("safeDisplayName((String) current)", rename)

    def test_android_smoke_covers_provider_and_legacy_display_names(self):
        self.assertIn("Recent PDF display name retained provider control characters", SMOKE)
        self.assertIn("Recent PDF display name was not bounded", SMOKE)
        self.assertIn("Recent PDF display name retained isolated UTF-16 surrogates", SMOKE)
        self.assertIn("new char[]{'A', (char) 0xD800, 'B', (char) 0xDC00, 'C'}", SMOKE)
        self.assertIn("Unsafe legacy display name was not sanitized on read", SMOKE)
        self.assertIn("Renamed Recent PDF title retained provider control characters", SMOKE)

    def test_identifier_validation_rejects_unpaired_surrogates_and_keeps_pairs(self):
        validator = SOURCE.split("private static boolean validId(String id)", 1)[1].split(
            "/** Shared guard", 1)[0]
        self.assertIn("Character.isHighSurrogate(ch)", validator)
        self.assertIn("Character.isLowSurrogate(id.charAt(i + 1))", validator)
        self.assertIn("else if (Character.isLowSurrogate(ch))", validator)
        self.assertIn("i++;", validator)
        self.assertIn("Recent PDF identifier retained an isolated UTF-16 surrogate", SMOKE)
        self.assertIn("Valid supplementary Recent PDF identifier was rejected", SMOKE)


if __name__ == "__main__":
    unittest.main()
