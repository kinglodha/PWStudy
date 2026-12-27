"""Regression checks for deterministic File Manager row ordering."""
from pathlib import Path
import unittest

SOURCE = (Path(__file__).resolve().parents[1] /
          "app/src/main/java/com/study/pwjarvis/FileManagerActivity.java").read_text()


class FileManagerDeterministicSort(unittest.TestCase):
    def test_equal_sort_keys_use_case_insensitive_name_order(self):
        body = SOURCE.split("private void showEntries()", 1)[1].split(
            "private void chooseSort()", 1)[0]
        self.assertIn("int folded = a.name.compareToIgnoreCase(b.name);", body)
        self.assertIn("if (folded != 0) return folded;", body)

    def test_case_variants_have_a_stable_exact_name_tiebreak(self):
        body = SOURCE.split("private void showEntries()", 1)[1].split(
            "private void chooseSort()", 1)[0]
        self.assertIn("int exact = a.name.compareTo(b.name);", body)
        self.assertIn("if (exact != 0) return exact;", body)

    def test_duplicate_names_use_document_uri_as_final_tiebreak(self):
        body = SOURCE.split("private void showEntries()", 1)[1].split(
            "private void chooseSort()", 1)[0]
        self.assertIn(
            'String.valueOf(a.doc.getUri()).compareTo(String.valueOf(b.doc.getUri()))',
            body,
        )

    def test_existing_sort_modes_remain_available(self):
        body = SOURCE.split("private void showEntries()", 1)[1].split(
            "private void chooseSort()", 1)[0]
        self.assertIn("Long.compare(b.modified,a.modified)", body)
        self.assertIn("Long.compare(b.size,a.size)", body)
        self.assertIn("if (a.directory != b.directory)", body)


if __name__ == "__main__":
    unittest.main()
