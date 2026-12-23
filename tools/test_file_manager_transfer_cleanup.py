"""Regression checks for incomplete PDF copy/move destination cleanup."""
from pathlib import Path
import unittest

SOURCE = (Path(__file__).resolve().parents[1] /
          "app/src/main/java/com/study/pwjarvis/PdfFileOps.java").read_text()
TRANSFER = SOURCE.split("String transfer(Item file,DocumentFile folder,boolean move)", 1)[1].split(
    "List<List<Item>> duplicates", 1)[0]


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


if __name__ == "__main__":
    unittest.main()
