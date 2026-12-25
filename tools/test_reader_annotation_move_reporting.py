#!/usr/bin/env python3
"""Regression contract for PDF annotation directory migration reporting."""
from pathlib import Path
import unittest

SOURCE = (Path(__file__).resolve().parents[1] /
          "app/src/main/java/com/study/pwjarvis/PdfInk.java")


class AnnotationMoveReportingTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        text = SOURCE.read_text(encoding="utf-8")
        cls.move = text.split(
            "static synchronized boolean move(Context app,String from,String to) {",
            1,
        )[1].split("    static boolean annotated", 1)[0]

    def test_same_document_identity_is_a_safe_noop(self):
        self.assertIn("if(Objects.equals(from,to)) return true;", self.move)
        self.assertLess(self.move.index("if(Objects.equals(from,to))"), self.move.index("destination.exists()"))

    def test_missing_source_is_a_safe_noop(self):
        self.assertIn("if(!folder.exists()) return true;", self.move)

    def test_non_directory_source_is_reported(self):
        self.assertIn("if(!folder.isDirectory())", self.move)
        self.assertIn("Source annotation path is not a directory", self.move)

    def test_existing_destination_is_not_overwritten(self):
        collision = self.move.index("if(destination.exists())")
        rename = self.move.index("folder.renameTo(destination)")
        self.assertLess(collision, rename)
        self.assertIn("Destination annotations already exist", self.move)

    def test_success_is_explicit(self):
        self.assertIn("if(folder.renameTo(destination)) return true;", self.move)


    def test_pdf_manager_propagates_annotation_move_failure(self):
        manager = (SOURCE.parent / "PdfManagerActivity.java").read_text(encoding="utf-8")
        self.assertIn('migrateMetadataStep("annotations", () -> {', manager)
        self.assertIn('if (!PdfInk.move(this,file.id,newId))', manager)
        self.assertIn('Annotation migration was incomplete', manager)

    def test_failed_rename_is_reported_to_caller_and_diagnostics(self):
        self.assertIn("return false;", self.move)
        self.assertIn("Could not move annotation directory", self.move)
        self.assertIn("PdfDiagnostics.failure", self.move)

    def test_file_move_rekeys_library_state_only_after_complete_metadata_migration(self):
        manager = (SOURCE.parent / "PdfManagerActivity.java").read_text(encoding="utf-8")
        run_files = manager.split("private void runFiles(", 1)[1].split(
            "private boolean migrateMetadataStep", 1
        )[0]
        self.assertIn("Map<String,Boolean> metadataMoved=new HashMap<>();", run_files)
        self.assertIn("metadataMoved.put(file.id,complete);", run_files)
        self.assertIn("else if(move && Boolean.TRUE.equals(metadataMoved.get(oldId)))", run_files)
        self.assertIn("old library associations were retained", run_files)

    def test_incomplete_metadata_migration_does_not_rekey_library_state(self):
        manager = (SOURCE.parent / "PdfManagerActivity.java").read_text(encoding="utf-8")
        rename = manager.split("private void rename(Item file) {", 1)[1].split(
            "private void migrateSet", 1
        )[0]
        self.assertLess(rename.index("if (metadataComplete) {"), rename.index("updateIds(file.id,newId);"))
        self.assertIn("Previous library metadata was retained", rename)


if __name__ == "__main__":
    unittest.main()
