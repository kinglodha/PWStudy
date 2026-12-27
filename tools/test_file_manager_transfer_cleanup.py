"""Regression checks for incomplete PDF copy/move destination cleanup and identity safety."""
from pathlib import Path
import unittest

ROOT = Path(__file__).resolve().parents[1]
SOURCE = (ROOT / "app/src/main/java/com/study/pwjarvis/PdfFileOps.java").read_text()
MERGE_SOURCE = (ROOT / "app/src/main/java/com/study/pwjarvis/PdfMerge.java").read_text()
MANAGER_SOURCE = (ROOT / "app/src/main/java/com/study/pwjarvis/PdfManagerActivity.java").read_text()
TRANSFER = SOURCE.split("String transfer(Item file,DocumentFile folder,boolean move)", 1)[1].split(
    "List<List<Item>> duplicates", 1)[0]
IDENTITY = MERGE_SOURCE.split("static String identity(Uri uri)", 1)[1].split(
    "static void write(", 1)[0]


class PdfTransferCleanup(unittest.TestCase):
    def test_failed_copy_removes_only_the_new_incomplete_destination(self):
        cleanup = TRANSFER.split("} catch(Exception failure) {", 1)[1].split(
            "throw failure;", 1)[0]
        self.assertIn("created.exists()", cleanup)
        self.assertIn("created.delete()", cleanup)
        self.assertIn("failure.addSuppressed", cleanup)
        self.assertNotIn("delete(file)", cleanup)

    def test_copy_is_verified_before_move_can_delete_source(self):
        self.assertLess(TRANSFER.index("Readback failed"), TRANSFER.index("if(move)"))
        self.assertLess(TRANSFER.index("File changed"), TRANSFER.index("delete(file)"))
        self.assertIn("MessageDigest.isEqual(copied,stream(out,file.size,null))", TRANSFER)

    def test_move_failure_keeps_verified_destination(self):
        copy_guard = TRANSFER.split("} catch(Exception failure) {", 1)[1].split(
            "throw failure;", 1)[0]
        move_phase = TRANSFER.split("if(move)", 1)[1]
        self.assertNotIn("created.delete()", move_phase)
        self.assertIn("delete(file)", move_phase)
        self.assertNotIn("delete(file)", copy_guard)

    def test_all_destination_setup_checks_are_inside_cleanup_guard(self):
        create = TRANSFER.index('DocumentFile created=folder.createFile')
        guard = TRANSFER.index("try {", create)
        cleanup = TRANSFER.index("} catch(Exception failure) {", guard)
        protected = TRANSFER[guard:cleanup]
        self.assertLess(create, guard)
        self.assertIn("created.isFile()", protected)
        self.assertIn("PdfMerge.identity(out)", protected)
        self.assertIn("openInputStream(out)", protected)
        self.assertIn("openOutputStream(out", protected)
        self.assertIn("created.delete()", TRANSFER[cleanup:])
        self.assertLess(cleanup, TRANSFER.index("if(move)"))

    def test_cleanup_rechecks_source_and_destination_identity_before_delete(self):
        cleanup = TRANSFER.split("} catch(Exception failure) {", 1)[1].split(
            "throw failure;", 1)[0]
        recheck = cleanup.index("PdfMerge.identity(created.getUri())")
        source_check = cleanup.index("PdfMerge.identity(source)", recheck)
        delete = cleanup.index("created.delete()", source_check)
        self.assertLess(recheck, source_check)
        self.assertLess(source_check, delete)
        self.assertIn("!cleanupKey.equals(cleanupSourceKey)", cleanup)
        self.assertIn("cleanup skipped to protect source", cleanup)

    def test_provider_alias_never_deletes_the_source_as_cleanup(self):
        identity_guard = TRANSFER.index('if(key.equals(sourceKey))')
        proven = TRANSFER.index('destinationProvenDistinct=true')
        cleanup = TRANSFER.index('if(destinationProvenDistinct)')
        self.assertLess(identity_guard, proven)
        self.assertLess(proven, cleanup)
        self.assertIn('if(key==null || sourceKey==null)', TRANSFER)
        self.assertIn('cleanup skipped to protect source', TRANSFER)
        self.assertNotIn('created.delete()', TRANSFER[identity_guard:proven])

    def test_unknown_cleanup_identity_never_reaches_delete(self):
        cleanup = TRANSFER.split("} catch(Exception failure) {", 1)[1].split(
            "throw failure;", 1)[0]
        condition = cleanup.split("if(cleanupKey!=null", 1)[1].split("{", 1)[0]
        self.assertIn("cleanupSourceKey!=null", condition)
        self.assertIn("!cleanupKey.equals(cleanupSourceKey)", condition)
        self.assertIn("else {", cleanup)
        self.assertIn("Destination identity changed or became unknown", cleanup)

    def test_identity_revalidation_failure_is_reported_without_source_delete(self):
        cleanup = TRANSFER.split("} catch(Exception failure) {", 1)[1].split(
            "throw failure;", 1)[0]
        self.assertIn('failure.addSuppressed(new IOException(', cleanup)
        self.assertIn("cleanup skipped to protect source", cleanup)
        self.assertNotIn("delete(file)", cleanup)
        self.assertLess(cleanup.index("cleanupSourceKey!=null"), cleanup.index("created.delete()"))

    def test_provider_cannot_alias_a_preexisting_child_after_name_preflight(self):
        snapshot = TRANSFER.index("buildChildDocumentsUriUsingTree")
        query = TRANSFER.index("getContentResolver().query(childrenUri")
        create = TRANSFER.index("folder.createFile")
        identity = TRANSFER.index("existingChildren.contains(key)")
        proven = TRANSFER.index("destinationProvenDistinct=true")
        cleanup = TRANSFER.index("if(destinationProvenDistinct)")
        self.assertLess(snapshot, query)
        self.assertLess(query, create)
        self.assertNotIn("folder.listFiles()", TRANSFER)
        self.assertLess(create, identity)
        self.assertLess(identity, proven)
        self.assertLess(proven, cleanup)
        self.assertIn("Provider returned an existing destination", TRANSFER)
        self.assertNotIn("created.delete()", TRANSFER[identity:proven])

    def test_primary_document_and_file_uri_share_canonical_identity(self):
        self.assertIn("new File(Environment.getExternalStorageDirectory(), id.substring(8))", IDENTITY)
        self.assertIn("new File(path).getCanonicalPath()", IDENTITY)
        self.assertIn("getCanonicalPath()", IDENTITY)
        self.assertIn("if (uri == null) return null", MERGE_SOURCE)
        self.assertIn("if (outputId == null)", MERGE_SOURCE)
        self.assertIn("? null : uri.toString()", IDENTITY)
        self.assertIn("opaque providers (including FileProvider)", IDENTITY)

    def test_unresolvable_identity_fails_closed(self):
        self.assertIn("catch (IOException | RuntimeException unavailable)", IDENTITY)
        self.assertIn("return null;", IDENTITY)
        self.assertIn("Cannot verify output document identity", MERGE_SOURCE)


    def test_null_or_malformed_item_is_rejected_before_field_access(self):
        validate = SOURCE.split("private void validate(Item item)", 1)[1].split(
            "private byte[] stream", 1
        )[0]
        guard = validate.index("if(item==null || item.name==null || item.name.length()<4")
        self.assertLess(guard, validate.index("item.directory"))
        self.assertLess(guard, validate.index("PdfIndex.pdf(item.name)"))
        self.assertIn('throw new IOException("Expected one PDF")', validate)

    def test_null_uri_is_rejected_before_scheme_access(self):
        validate = SOURCE.split("private void validate(Item item)", 1)[1].split(
            "private byte[] stream", 1
        )[0]
        guard = validate.index("if(uri==null)")
        self.assertLess(guard, validate.index('uri.getScheme()'))
        self.assertIn('throw new IOException("Invalid PDF identifier")', validate)

    def test_delete_and_transfer_validate_before_mutation(self):
        delete = SOURCE.split("void delete(Item file)", 1)[1].split(
            "String transfer(", 1
        )[0]
        self.assertLess(delete.index("validate(file)"), delete.index(".delete()"))
        self.assertLess(TRANSFER.index("validate(file)"), TRANSFER.index("folder.createFile"))



    def test_stream_rejects_null_uri_before_opening_provider(self):
        stream = SOURCE.split("private byte[] stream(Uri uri", 1)[1].split(
            "void delete(Item file)", 1
        )[0]
        self.assertLess(stream.index("if(uri==null)"), stream.index("openInputStream(uri)"))
        self.assertIn('throw new IOException("Invalid PDF URI")', stream)

    def test_duplicate_scan_skips_null_and_unusable_items(self):
        duplicates = SOURCE.split("List<List<Item>> duplicates(PdfIndex source)", 1)[1]
        guard = duplicates[duplicates.index("if(item==null"):duplicates.index("continue;", duplicates.index("if(item==null"))]
        for condition in ("item.directory", "item.size<=0", "item.id==null", "item.id.isEmpty()",
                          "item.name==null", "item.name.length()<4", "!PdfIndex.pdf(item.name)"):
            self.assertIn(condition, guard)
        self.assertLess(duplicates.index("if(item==null"), duplicates.index("if(!sizes.containsKey"))

    def test_duplicate_scan_ignores_non_pdf_and_malformed_names(self):
        duplicates = SOURCE.split("List<List<Item>> duplicates(PdfIndex source)", 1)[1]
        guard = duplicates.index("item.name==null")
        continue_at = duplicates.index("continue;", guard)
        hash_at = duplicates.index("String hash=", continue_at)
        self.assertLess(guard, continue_at)
        self.assertLess(continue_at, hash_at)
        self.assertIn("item.name.length()<4 || !PdfIndex.pdf(item.name)", duplicates)

    def test_duplicate_scan_recovers_from_unchecked_provider_failures(self):
        duplicates = SOURCE.split("List<List<Item>> duplicates(PdfIndex source)", 1)[1]
        self.assertIn("catch(IOException | RuntimeException unavailable)", duplicates)
        self.assertIn("An unreadable or failing provider is never a match", duplicates)


ACTIVITY_SOURCE = (ROOT / "app/src/main/java/com/study/pwjarvis/PdfManagerActivity.java").read_text()
RENAME = ACTIVITY_SOURCE.split("private void rename(Item file)", 1)[1].split(
    "private void migrateSet(", 1
)[0]


class PdfRenameUriSafety(unittest.TestCase):
    def test_invalid_pdf_entries_are_rejected_before_dialog_access(self):
        guard = RENAME.split("EditText input", 1)[0]
        for condition in ("file == null", "file.id == null", "file.id.isEmpty()",
                          "file.name == null", "!PdfIndex.pdf(file.name)"):
            self.assertIn(condition, guard)

    def test_null_uri_is_rejected_before_scheme_access(self):
        uri_guard = RENAME.index("if (uri == null)")
        scheme_access = RENAME.index('uri.getScheme()', uri_guard)
        self.assertLess(uri_guard, scheme_access)

    def test_only_local_files_or_document_content_uris_can_be_renamed(self):
        content_guard = RENAME.index('"content".equals(uri.getScheme())')
        document_guard = RENAME.index("DocumentsContract.isDocumentUri(this, uri)", content_guard)
        fallback = RENAME.index('throw new java.io.IOException("Unsupported document URI")')
        self.assertLess(content_guard, document_guard)
        self.assertLess(document_guard, fallback)
        self.assertIn('if ("file".equals(uri.getScheme()))', RENAME)

    def test_metadata_migration_and_refresh_follow_successful_rename(self):
        rename = RENAME.index("moveMetadata(file,newId,newName)")
        refresh = RENAME.index("readRecents(); resumeCards(); refresh();", rename)
        self.assertLess(rename, refresh)

class PdfManagerIntegerPreferenceRecovery(unittest.TestCase):
    def test_integer_preference_catches_runtime_failures_and_logs_fallback(self):
        method = MANAGER_SOURCE.split("private int safeInt(", 1)[1].split(
            "private void initScreen()", 1
        )[0]
        self.assertIn("catch(RuntimeException ex)", method)
        self.assertIn("Could not read PDF manager number: \"+key", method)
        self.assertIn("return fallback;", method)
        self.assertNotIn("catch(ClassCastException", method)

    def test_integer_preference_failure_does_not_write_or_reset_preferences(self):
        method = MANAGER_SOURCE.split("private int safeInt(", 1)[1].split(
            "private void initScreen()", 1
        )[0]
        self.assertNotIn(".edit()", method)
        self.assertNotIn(".clear()", method)



INDEX_SOURCE = (ROOT / "app/src/main/java/com/study/pwjarvis/PdfIndex.java").read_text()


class PdfIndexFilenameSafety(unittest.TestCase):
    def test_pdf_name_helper_rejects_null_and_short_names_before_region_match(self):
        helper = INDEX_SOURCE.split("static boolean pdf(String name)", 1)[1].split(
            "static boolean excluded", 1
        )[0]
        null_guard = helper.index("name != null")
        length_guard = helper.index("name.length() >= 4")
        region_match = helper.index("name.regionMatches")
        self.assertLess(null_guard, length_guard)
        self.assertLess(length_guard, region_match)

    def test_pdf_name_helper_preserves_case_insensitive_extension(self):
        helper = INDEX_SOURCE.split("static boolean pdf(String name)", 1)[1].split(
            "static boolean excluded", 1
        )[0]
        self.assertIn('".pdf"', helper)
        self.assertIn("true", helper)


class PdfIndexAddSafety(unittest.TestCase):
    def test_add_rejects_null_or_malformed_items_before_map_access(self):
        add = INDEX_SOURCE.split("boolean add(Item item)", 1)[1].split(
            "boolean under(", 1
        )[0]
        guard = add.index("if (item == null || item.id == null || item.id.isEmpty() || item.name == null)")
        map_access = add.index("items.containsKey(item.id)")
        self.assertLess(guard, map_access)
        self.assertIn("return false", add[guard:map_access])

    def test_add_validation_precedes_all_index_counters(self):
        add = INDEX_SOURCE.split("boolean add(Item item)", 1)[1].split(
            "boolean under(", 1
        )[0]
        guard = add.index("if (item == null")
        self.assertLess(guard, add.index("items.put(item.id, item)"))
        self.assertLess(guard, add.index("fileCount++"))
        self.assertLess(guard, add.index("folderCount++"))


ACTIVITY_SOURCE = (ROOT / "app/src/main/java/com/study/pwjarvis/PdfManagerActivity.java").read_text()
METADATA = ACTIVITY_SOURCE.split("private boolean migrateMetadataStep", 1)[1].split(
    "private void updateIds(", 1
)[0]


class PdfRenameMetadataResilience(unittest.TestCase):
    def test_each_metadata_store_is_migrated_independently(self):
        for label in ("reading options", "annotations", "recent history", "reading progress",
                      "reader page settings", "viewport", "study data", "bookmarks"):
            self.assertIn('complete &= migrateMetadataStep("' + label + '"', METADATA)

    def test_one_runtime_failure_is_logged_and_reported_without_aborting_other_steps(self):
        helper = ACTIVITY_SOURCE.split("private boolean migrateMetadataStep", 1)[1].split(
            "private boolean moveMetadata", 1
        )[0]
        self.assertIn("catch (RuntimeException unavailable)", helper)
        self.assertIn('Log.w("PdfManager", "Could not migrate " + label', helper)
        self.assertIn("return false", helper)
        self.assertIn("complete &= migrateMetadataStep", METADATA)

    def test_incomplete_bookmark_migration_is_reported_as_partial(self):
        self.assertIn("if (!PdfBookmarks.move(this,file.id,newId))", METADATA)
        self.assertIn('throw new IllegalStateException("Bookmark migration was incomplete")', METADATA)

    def test_renamed_file_is_refreshed_and_partial_metadata_is_disclosed(self):
        rename = ACTIVITY_SOURCE.split("private void rename(Item file)", 1)[1].split(
            "private void migrateSet(", 1
        )[0]
        self.assertIn("boolean metadataComplete = moveMetadata(file,newId,newName)", rename)
        self.assertIn("updateIds(file.id,newId)", rename)
        self.assertIn("readRecents(); resumeCards(); refresh();", rename)
        self.assertIn('metadataComplete ? "Renamed" :', rename)
        self.assertIn("some reading data could not be moved", rename)


class PdfMoveMetadataReporting(unittest.TestCase):
    def test_move_counts_metadata_failures_separately_from_transfer_failures(self):
        transfer = ACTIVITY_SOURCE.split("private void runFiles(", 1)[1].split(
            "private boolean migrateMetadataStep", 1
        )[0]
        self.assertIn("int metadataFailures=0", transfer)
        self.assertIn("if(move && !moveMetadata(file,newId,file.name)) metadataFailures++", transfer)
        self.assertIn("int skipped=files.size()-success.size()", transfer)

    def test_move_report_discloses_incomplete_reading_data_migration(self):
        transfer = ACTIVITY_SOURCE.split("private void runFiles(", 1)[1].split(
            "private boolean migrateMetadataStep", 1
        )[0]
        self.assertIn('metadataFailureCount>0?" · "+metadataFailureCount+" moved file(s) have incomplete reading-data migration."', transfer)
        self.assertLess(transfer.index("metadataFailureCount>0"), transfer.index("owner.message(report)"))

    def test_copy_and_trash_reports_do_not_claim_metadata_migration(self):
        transfer = ACTIVITY_SOURCE.split("private void runFiles(", 1)[1].split(
            "private boolean migrateMetadataStep", 1
        )[0]
        self.assertIn("if(move && !moveMetadata", transfer)
        self.assertNotIn("if(!move) metadataFailures", transfer)
        self.assertIn('String action=target==null?"moved to recycle bin":move?"moved":"copied"', transfer)

    def test_move_metadata_counter_is_captured_as_final_before_ui_lambda(self):
        transfer = ACTIVITY_SOURCE.split("private void runFiles(", 1)[1].split(
            "private boolean migrateMetadataStep", 1
        )[0]
        capture = transfer.index("final int metadataFailureCount = metadataFailures")
        callback = transfer.index("runOnUiThread", capture)
        self.assertLess(capture, callback)
        self.assertIn("metadataFailureCount>0", transfer[callback:])
        self.assertNotIn("metadataFailures>0", transfer[callback:])




class PdfManagerPreferenceRecovery(unittest.TestCase):
    def test_saved_sets_handle_null_and_runtime_read_failures(self):
        stored = ACTIVITY_SOURCE.split("private Set<String> stored(String key)", 1)[1].split(
            "private boolean safeBoolean", 1
        )[0]
        self.assertIn("value==null?new HashSet<>():new HashSet<>(value)", stored)
        self.assertIn("catch(RuntimeException e)", stored)
        self.assertIn("return new HashSet<>()", stored)

    def test_scalar_preferences_fall_back_on_runtime_read_failures(self):
        for method, next_method, fallback in (
            ("private boolean safeBoolean", "private String safeString", "return fallback"),
            ("private String safeString", "private void save", "return fallback"),
            ("private int safeInt", "private void initScreen", "return fallback"),
        ):
            section = ACTIVITY_SOURCE.split(method, 1)[1].split(next_method, 1)[0]
            self.assertIn("catch(RuntimeException", section)
            self.assertIn(fallback, section)

    def test_preference_write_failure_does_not_escape_file_manager(self):
        save = ACTIVITY_SOURCE.split("private void save(", 1)[1].split(
            "@Override public void onCreate", 1
        )[0]
        self.assertIn("catch(RuntimeException", save)
        self.assertIn("TweakPdfManager", save)


    def test_recent_timestamp_read_failure_keeps_ids_and_does_not_crash(self):
        read = ACTIVITY_SOURCE.split("private void readRecents()", 1)[1].split(
            "@Override protected void onPause()", 1
        )[0]
        ids = read.index("recent.addAll(PdfRecentHistory.ids(this))")
        clear = read.index("opened.clear()")
        get_all = read.index("prefs().getAll()")
        recovery = read.index("catch(RuntimeException unavailable)")
        fallback = read.index("return;", recovery)
        timestamp = read.index('data.get("recent:"+id)')
        self.assertLess(ids, clear)
        self.assertLess(clear, get_all)
        self.assertLess(get_all, recovery)
        self.assertLess(recovery, fallback)
        self.assertLess(fallback, timestamp)
        self.assertIn('android.util.Log.w("PdfManager","Could not read Recent PDF timestamps"', read)

    def test_null_recent_timestamp_map_returns_before_iteration(self):
        read = ACTIVITY_SOURCE.split("private void readRecents()", 1)[1].split(
            "@Override protected void onPause()", 1
        )[0]
        null_guard = read.index("if(data==null)")
        warning = read.index("Recent PDF timestamp preferences returned no data", null_guard)
        fallback = read.index("return;", null_guard)
        iteration = read.index('for(String id:recent)', fallback)
        self.assertLess(null_guard, warning)
        self.assertLess(warning, fallback)
        self.assertLess(fallback, iteration)
        self.assertIn("recent.addAll(PdfRecentHistory.ids(this))", read)
        self.assertIn("opened.clear()", read)




class PdfManagerLifecycleSafety(unittest.TestCase):
    def test_destroy_invalidates_pending_scan_and_index_generations(self):
        destroy = ACTIVITY_SOURCE.split("@Override protected void onDestroy()", 1)[1]
        self.assertLess(destroy.index("closed = true;"), destroy.index("scanGeneration++;"))
        self.assertLess(destroy.index("scanGeneration++;"), destroy.index("indexGeneration++;"))
        self.assertIn("indexGeneration++;", destroy)

    def test_destroy_cancels_worker_queues_and_closes_scan_scope(self):
        destroy = ACTIVITY_SOURCE.split("@Override protected void onDestroy()", 1)[1]
        for cleanup in ("results.shutdownNow();", "indexing.shutdownNow();",
                        "io.close();", "actionsIo.shutdown();"):
            self.assertIn(cleanup, destroy)
        self.assertLess(destroy.index("closed = true;"), destroy.index("results.shutdownNow();"))
        self.assertLess(destroy.index("io.close();"), destroy.index("super.onDestroy();"))

    def test_destroy_removes_pending_search_callbacks(self):
        destroy = ACTIVITY_SOURCE.split("@Override protected void onDestroy()", 1)[1]
        self.assertIn("search.removeCallbacks(debounce)", destroy)
        self.assertIn("search.removeCallbacks(saveQuery)", destroy)
        self.assertLess(destroy.index("search.removeCallbacks(debounce)"),
                        destroy.index("super.onDestroy();"))


if __name__ == "__main__":
    unittest.main()
