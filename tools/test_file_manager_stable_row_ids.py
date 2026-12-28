"""Regression checks for collision-safe stable File Manager ListView identity."""
from pathlib import Path
import unittest

SOURCE = (Path(__file__).resolve().parents[1] /
          "app/src/main/java/com/study/pwjarvis/FileManagerActivity.java").read_text()


class FileManagerStableRowIds(unittest.TestCase):
    def test_adapter_declares_stable_ids(self):
        self.assertIn("public boolean hasStableIds() { return true; }", SOURCE)

    def test_row_identity_comes_from_document_uri_not_position(self):
        self.assertIn(
            "return stableItemId(getItem(position).doc.getUri());", SOURCE
        )
        self.assertNotIn("public long getItemId(int position) { return position; }", SOURCE)

    def test_uri_identity_uses_a_deterministic_64_bit_hash(self):
        body = SOURCE.split("private long stableItemId(Uri uri)", 1)[1].split(
            "@Override protected void onCreate", 1
        )[0]
        self.assertIn("uri.toString()", body)
        self.assertIn("0xcbf29ce484222325L", body)
        self.assertIn("0x100000001b3L", body)

    def test_invalid_listview_sentinel_is_not_returned(self):
        self.assertIn("if (candidate == -1L) candidate = Long.MIN_VALUE;", SOURCE)
        self.assertIn("if (candidate == -1L) candidate++;", SOURCE)

    def test_hash_collisions_are_resolved_without_reassigning_existing_rows(self):
        self.assertIn("private final Map<Long, String> stableIdOwners", SOURCE)
        self.assertIn("Long assigned = stableIds.get(value);", SOURCE)
        self.assertIn(
            "while (candidate == -1L || (owner != null && !owner.equals(value)))",
            SOURCE,
        )
        self.assertIn("stableIdOwners.put(candidate, value);", SOURCE)

    def test_provider_duplicate_document_ids_are_skipped_before_row_creation(self):
        body = SOURCE.split("private String listGrantedFolder(", 1)[1].split(
            "private void openPickedFile(", 1
        )[0]
        self.assertIn(
            "if (id == null || id.isEmpty() || !seen.add(id)) continue;", body
        )
        self.assertIn("pending.addLast(id);", body)
        self.assertNotIn("if (seen.add(id)) pending.addLast(id);", body)

    def test_missing_tree_document_id_is_rejected_before_queue_insertion(self):
        body = SOURCE.split("private String listGrantedFolder(", 1)[1].split(
            "private void openPickedFile(", 1
        )[0]
        self.assertIn(
            'if (rootId == null || rootId.isEmpty()) {', body
        )
        self.assertIn(
            'throw new IllegalArgumentException("Selected folder has no document identifier");',
            body,
        )


if __name__ == "__main__":
    unittest.main()
