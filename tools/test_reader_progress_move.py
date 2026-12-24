"""Regression contract for durable PDF reading-progress migration."""
from pathlib import Path
import unittest

ROOT = Path(__file__).resolve().parents[1]
PROGRESS = (ROOT / "app/src/main/java/com/study/pwjarvis/PdfReadingProgress.java").read_text(
    encoding="utf-8"
)
MANAGER = (ROOT / "app/src/main/java/com/study/pwjarvis/PdfManagerActivity.java").read_text(
    encoding="utf-8"
)


class PdfReadingProgressMoveTests(unittest.TestCase):
    def test_missing_source_progress_is_a_safe_noop(self):
        move = PROGRESS.split("public static void move(", 1)[1].split("\n    }\n}", 1)[0]
        self.assertIn("if(!p.contains(oldId))return", move)

    def test_existing_destination_progress_is_not_silently_overwritten(self):
        move = PROGRESS.split("public static void move(", 1)[1].split("\n    }\n}", 1)[0]
        self.assertLess(move.index("if(p.contains(newId))"), move.index("p.edit()"))
        self.assertIn("Destination already has reading progress", move)

    def test_migration_uses_synchronous_commit_and_checks_result(self):
        move = PROGRESS.split("public static void move(", 1)[1].split("\n    }\n}", 1)[0]
        self.assertIn(".remove(oldId).commit()", move)
        self.assertIn("if(!p.edit()", move)
        self.assertIn("Could not persist PDF reading progress migration", move)

    def test_storage_failures_propagate_to_metadata_recovery_boundary(self):
        move = PROGRESS.split("public static void move(", 1)[1].split("\n    }\n}", 1)[0]
        self.assertIn('Log.w("TweakPdfProgress","Could not migrate PDF reading progress",error)', move)
        self.assertIn("throw error", move)
        helper = MANAGER.split("private boolean migrateMetadataStep", 1)[1].split(
            "private boolean moveMetadata", 1
        )[0]
        self.assertIn("catch (RuntimeException unavailable)", helper)
        self.assertIn("return false", helper)

    def test_successful_migration_removes_old_key_only_after_new_value_commit(self):
        move = PROGRESS.split("public static void move(", 1)[1].split("\n    }\n}", 1)[0]
        commit = move.index(".remove(oldId).commit()")
        self.assertLess(move.index("putInt(newId"), commit)
        self.assertIn("throw error", move)


if __name__ == "__main__":
    unittest.main()
