"""Source-level guard for backup export ordering; device tests are still required."""
from pathlib import Path
import unittest

SOURCE = Path(__file__).resolve().parents[1] / "app/src/main/java/com/study/pwjarvis/SettingsActivity.java"


class ReaderBackupExportPreflightTest(unittest.TestCase):
    def test_serialization_precedes_truncating_document_open(self):
        source = SOURCE.read_text(encoding="utf-8")
        start = source.index("if (request == EXPORT_READER) {")
        end = source.index("} else if (request == IMPORT_READER)", start)
        block = source[start:end]
        prepare = block.index("payload = PdfReaderSettings.exportDefaults(this)")
        open_output = block.index('openOutputStream(backupUri, "wt")')
        write = block.index("out.write(payload)")
        self.assertLess(prepare, open_output)
        self.assertLess(open_output, write)
        self.assertIn("catch (Exception error)", block[:open_output])
        self.assertIn("return;", block[:open_output])


    def test_export_size_limit_precedes_destination_truncation(self):
        source = SOURCE.read_text(encoding="utf-8")
        start = source.index("if (request == EXPORT_READER) {")
        end = source.index("} else if (request == IMPORT_READER)", start)
        block = source[start:end]
        serialized = block.index("payload = PdfReaderSettings.exportDefaults(this)")
        limit = block.index("if (payload.length > 65536)")
        destination = block.index('openOutputStream(backupUri, "wt")')
        self.assertLess(serialized, limit)
        self.assertLess(limit, destination)
        self.assertIn("return;", block[limit:destination])


    def test_success_is_reported_only_after_provider_stream_closes(self):
        source = SOURCE.read_text(encoding="utf-8")
        start = source.index("if (request == EXPORT_READER) {")
        end = source.index("} else if (request == IMPORT_READER)", start)
        block = source[start:end]
        open_stream = block.index('try (OutputStream out =')
        success = block.index('notifyUser("Reader preferences exported.");')
        failure = block.index('notifyUser("Could not export reader preferences.");')
        close_boundary = block.index('} catch (Exception e)', open_stream)
        self.assertLess(open_stream, close_boundary)
        self.assertLess(close_boundary, failure)
        self.assertLess(failure, success)
        self.assertIn("return;", block[failure:success])


if __name__ == "__main__":
    unittest.main()
