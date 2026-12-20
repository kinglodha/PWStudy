"""Prevent range gestures from acting on a replaced asynchronous document list."""
from pathlib import Path
import unittest

SOURCE = Path(__file__).resolve().parents[1] / "app/src/main/java/com/study/pwjarvis/DocumentList.java"


class DocumentRangeSnapshotTests(unittest.TestCase):
    def test_range_aborts_before_accessing_replaced_rows(self):
        source = SOURCE.read_text(encoding="utf-8")
        method = source.split("void moveRange(MotionEvent e) {", 1)[1].split(
            "void finishRange()", 1)[0]
        guard = method.index("if(snapshot!=cards.getCurrentList())")
        cancel = method.index("finishRange();", guard)
        lookup = method.index("snapshot.get(i).file")
        self.assertLess(guard, lookup)
        self.assertLess(cancel, lookup)
        self.assertIn("return;", method[cancel:lookup])

    def test_finishing_selection_clears_snapshot(self):
        source = SOURCE.read_text(encoding="utf-8")
        method = source.split("void finishRange() {", 1)[1].split(
            "void updateHandle()", 1)[0]
        self.assertIn("anchor=end=-1;", method)
        self.assertIn("snapshot=null;", method)


if __name__ == "__main__":
    unittest.main()
