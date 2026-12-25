#!/usr/bin/env python3
"""Regression contract for copy-before-cleanup PDF study metadata migration."""
from pathlib import Path
import unittest

SOURCE = (
    Path(__file__).resolve().parents[1]
    / "app/src/main/java/com/study/pwjarvis/PdfStudyStorage.java"
)


class StudyMetadataMoveDurabilityTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        text = SOURCE.read_text(encoding="utf-8")
        cls.move = text.split(
            "static boolean move(Context context, String oldId, String newId) {",
            1,
        )[1].split("\n    }\n}", 1)[0]

    def test_same_document_identity_is_a_safe_noop(self):
        self.assertIn("if (oldId.equals(newId)) return true;", self.move)

    def test_invalid_identifiers_are_rejected_before_preferences_access(self):
        guard = self.move.index("if (context == null")
        access = self.move.index("SharedPreferences p = prefs(context);")
        self.assertLess(guard, access)

    def test_destination_conflict_is_detected_before_copy(self):
        conflict = self.move.index("snapshot.containsKey(to)")
        copy = self.move.index("SharedPreferences.Editor copy = p.edit();")
        self.assertLess(conflict, copy)
        self.assertIn("return false;", self.move[conflict:copy])

    def test_copy_is_committed_before_source_cleanup_is_prepared(self):
        copy_commit = self.move.index("if (!copy.commit()) return false;")
        cleanup_editor = self.move.index("SharedPreferences.Editor cleanup = p.edit();")
        self.assertLess(copy_commit, cleanup_editor)

    def test_source_keys_are_removed_only_after_destination_readback(self):
        readback = self.move.index("Map<String, ?> copied = p.getAll();")
        removal = self.move.index("cleanup.remove(from);")
        cleanup_commit = self.move.index("cleanup.commit()")
        self.assertLess(readback, removal)
        self.assertLess(removal, cleanup_commit)

    def test_copy_failure_returns_without_source_cleanup(self):
        failure = self.move.index("if (!copy.commit()) return false;")
        cleanup = self.move.index("SharedPreferences.Editor cleanup = p.edit();")
        self.assertLess(failure, cleanup)

    def test_metadata_key_collisions_are_not_moved_over_themselves(self):
        self.assertIn("if (from.equals(to)) return false;", self.move)

    def test_existing_destination_values_are_never_overwritten(self):
        self.assertIn("if (!snapshot.containsKey(to))", self.move)

    def test_manager_reports_study_storage_migration_failure(self):
        manager = (
            Path(__file__).resolve().parents[1]
            / "app/src/main/java/com/study/pwjarvis/PdfManagerActivity.java"
        ).read_text(encoding="utf-8")
        self.assertIn("if (!PdfStudyStorage.move(this,file.id,newId))", manager)
        self.assertIn("Study metadata migration was incomplete", manager)


if __name__ == "__main__":
    unittest.main()
