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
        lookup = method.index("snapshot.get(i)")
        self.assertLess(guard, lookup)
        self.assertLess(cancel, lookup)
        self.assertIn("return;", method[cancel:lookup])

    def test_new_range_clears_stale_anchor_before_looking_up_item(self):
        source = SOURCE.read_text(encoding="utf-8")
        method = source.split("void startRange(Item file,boolean remove) {", 1)[1].split(
            "void moveRange(MotionEvent e)", 1)[0]
        reset = method.index("finishRange();")
        lookup = method.index("List<Row> displayed=cards.getCurrentList();")
        self.assertLess(reset, lookup)
        self.assertIn("if(file==null || file.directory || file.id==null || file.id.isEmpty()) return;", method[reset:lookup])
        self.assertIn("snapshot=displayed;", method[lookup:])
        self.assertIn("anchor=end=i;", method[lookup:])

    def test_missing_item_does_not_capture_snapshot_or_intercept_touch(self):
        source = SOURCE.read_text(encoding="utf-8")
        method = source.split("void startRange(Item file,boolean remove) {", 1)[1].split(
            "void moveRange(MotionEvent e)", 1)[0]
        loop = method.index("for(int i=0;i<displayed.size();i++)")
        self.assertNotIn("snapshot=", method[:loop])
        self.assertIn("snapshot=displayed;", method[loop:])
        self.assertIn("list.requestDisallowInterceptTouchEvent(true);", method[loop:])

    def test_malformed_rows_are_skipped_before_id_comparison(self):
        source = SOURCE.read_text(encoding="utf-8")
        method = source.split("void startRange(Item file,boolean remove) {", 1)[1].split(
            "void moveRange(MotionEvent e)", 1)[0]
        self.assertIn("Row row=displayed.get(i);", method)
        self.assertIn("Item candidate=row==null?null:row.file;", method)
        self.assertLess(method.index("row==null"), method.index("file.id.equals(candidate.id)"))
        self.assertIn("candidate==null || candidate.directory || !file.id.equals(candidate.id)", method)
        self.assertLess(method.index("file.id==null"), method.index("file.id.equals(candidate.id)"))

    def test_move_range_skips_null_and_invalid_items(self):
        source = SOURCE.read_text(encoding="utf-8")
        method = source.split("void moveRange(MotionEvent e) {", 1)[1].split(
            "void finishRange()", 1)[0]
        self.assertIn("Row row=snapshot.get(i);", method)
        self.assertIn("Item item=row==null?null:row.file;", method)
        self.assertIn("item!=null && !item.directory && item.id!=null && !item.id.isEmpty()", method)
        self.assertLess(method.index("item!=null"), method.index("range.add(item)"))

    def test_finishing_selection_clears_snapshot(self):
        source = SOURCE.read_text(encoding="utf-8")
        method = source.split("void finishRange() {", 1)[1].split(
            "void updateHandle()", 1)[0]
        self.assertIn("anchor=end=-1;", method)
        self.assertIn("snapshot=null;", method)


if __name__ == "__main__":
    unittest.main()
