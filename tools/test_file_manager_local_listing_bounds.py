"""Regression checks for bounded ordinary local File Manager listings."""
from pathlib import Path
import unittest

SOURCE = (Path(__file__).resolve().parents[1] /
          "app/src/main/java/com/study/pwjarvis/FileManagerActivity.java").read_text()


class LocalFolderListingBounds(unittest.TestCase):
    def test_non_recursive_local_listing_checks_budgets_before_adding_rows(self):
        body = SOURCE.split('File[] children = new File(folder.getUri().getPath()).listFiles();', 1)[1]
        body = body.split('\n                }\n            } catch (RuntimeException e)', 1)[0]
        budget = body.index('if (++visited > MAX_VISITED || result.size() >= MAX_DOCUMENTS)')
        append = body.index('result.add(new Entry(DocumentFile.fromFile(child)))')
        self.assertLess(budget, append)

    def test_local_limit_is_visible_to_the_user(self):
        body = SOURCE.split('File[] children = new File(folder.getUri().getPath()).listFiles();', 1)[1]
        body = body.split('\n                }\n            } catch (RuntimeException e)', 1)[0]
        self.assertIn('if (limitReached) label += " (scan limit reached)";', body)

    def test_existing_document_and_visit_budgets_are_reused(self):
        self.assertIn('MAX_DOCUMENTS = 5000, MAX_VISITED = 100000', SOURCE)

    def test_scan_cancellation_remains_active(self):
        body = SOURCE.split('File[] children = new File(folder.getUri().getPath()).listFiles();', 1)[1]
        body = body.split('\n                }\n            } catch (RuntimeException e)', 1)[0]
        self.assertIn('ticket != generation || Thread.currentThread().isInterrupted()', body)


if __name__ == "__main__":
    unittest.main()
