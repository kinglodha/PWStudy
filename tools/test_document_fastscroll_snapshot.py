"""Source regression for the DocumentList fast-scroll async-diff safety contract."""
from pathlib import Path
import re
import unittest

SOURCE = Path(__file__).resolve().parents[1] / "app/src/main/java/com/study/pwjarvis/DocumentList.java"


class FastScrollSnapshotTests(unittest.TestCase):
    def test_bubble_position_uses_one_displayed_snapshot(self):
        source = SOURCE.read_text(encoding="utf-8")
        jump = source.split("boolean jump(View v,MotionEvent e) {", 1)[1].split(
            "void empty(boolean show", 1)[0]
        self.assertIn("List<Row> displayed=cards.getCurrentList();", jump)
        self.assertIn("int count=displayed.size();", jump)
        self.assertIn("displayed.get(pos)", jump)
        self.assertNotIn("cards.getItemCount()", jump)
        self.assertNotIn("cards.getCurrentList().get(pos)", jump)
        self.assertIn("if(count==0) {", jump)
        self.assertIn("bubble.setVisibility(GONE);", jump)


    def test_null_catalog_rows_do_not_reach_bubble_callback(self):
        source = SOURCE.read_text(encoding="utf-8")
        jump = source.split("boolean jump(View v,MotionEvent e) {", 1)[1].split(
            "void empty(boolean show", 1)[0]
        self.assertIn("Row selected=displayed.get(pos);", jump)
        self.assertIn("selected==null?null:listener.bubble(selected)", jump)
        self.assertIn("label==null || label.isEmpty()?GONE:VISIBLE", jump)
        self.assertNotIn("listener.bubble(displayed.get(pos))", jump)


    def test_empty_state_requires_a_nonempty_action_and_callback(self):
        source = SOURCE.read_text(encoding="utf-8")
        empty = source.split("void empty(boolean show", 1)[1]
        self.assertIn("action!=null && !action.isEmpty() && click!=null", empty)
        self.assertIn("retry.setText(action==null?\"\":action);", empty)
        self.assertIn("retry.setVisibility(canRetry?VISIBLE:GONE);", empty)
        self.assertIn("retry.setOnClickListener(canRetry?v->click.run():null);", empty)
        self.assertNotIn("retry.setOnClickListener(v->click.run());", empty)


    def test_hiding_empty_state_releases_recovery_callback(self):
        source = SOURCE.read_text(encoding="utf-8")
        empty = source.split("void empty(boolean show", 1)[1]
        hidden = empty.split("if(!show) {", 1)[1].split("return;", 1)[0]
        self.assertIn("retry.setOnClickListener(null);", hidden)
        self.assertIn("retry.setVisibility(GONE);", hidden)
        self.assertLess(hidden.index("retry.setOnClickListener(null);"),
                        hidden.index("retry.setVisibility(GONE);"))


if __name__ == "__main__":
    unittest.main()
