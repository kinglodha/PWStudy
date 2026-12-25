"""Regression checks for truthful, durable PDF metadata migration results."""
from pathlib import Path
import unittest

ROOT = Path(__file__).resolve().parents[1]
JAVA = ROOT / "app/src/main/java/com/study/pwjarvis"
MANAGER = (JAVA / "PdfManagerActivity.java").read_text()
OPTIONS = (JAVA / "PdfReadingOptions.java").read_text()
VIEWPORT = (JAVA / "PdfViewport.java").read_text()
STUDY = (JAVA / "PdfStudyStorage.java").read_text()


class MetadataMoveReporting(unittest.TestCase):
    def test_manager_propagates_option_viewport_and_study_failures(self):
        for method, message in (
            ("PdfReadingOptions.moved(this,file.id,newId)", "Reading-option migration was incomplete"),
            ("PdfViewport.move(this,file.id,newId)", "Viewport migration was incomplete"),
            ("PdfStudyStorage.move(this,file.id,newId)", "Study-data migration was incomplete"),
        ):
            self.assertIn(method, MANAGER)
            self.assertIn(message, MANAGER)
        self.assertIn("complete &= migrateMetadataStep", MANAGER)

    def test_reading_options_move_is_durable_and_fails_closed(self):
        move = OPTIONS.split("static boolean moved(", 1)[1].split("\\n    void brightness()", 1)[0]
        self.assertIn("if(!p.contains(source)) return true", move)
        self.assertIn("if(p.contains(target)) return false", move)
        self.assertIn("return p.edit().putInt(target,value).remove(source).commit()", move)
        self.assertIn("catch(RuntimeException unavailable)", move)
        self.assertIn("return false", move)
        self.assertNotIn("catch(ClassCastException ignored)", move)

    def test_viewport_move_preserves_source_on_conflict_or_bad_value(self):
        move = VIEWPORT.split("static boolean move(", 1)[1].split("\\n    static void opened(", 1)[0]
        self.assertIn("if(!p.contains(old)) return true", move)
        self.assertIn("if(p.contains(dest)) return false", move)
        self.assertIn("if(saved==null) return false", move)
        self.assertIn("putString(dest,saved).remove(old).commit()", move)
        self.assertNotIn(".apply()", move)

    def test_study_metadata_preflights_every_destination_before_writing(self):
        move = STUDY.split("static boolean move(", 1)[1].split("\\n}", 1)[0]
        preflight = move.index("if(snapshot.containsKey(to)")
        editor = move.index("SharedPreferences.Editor update=p.edit()")
        self.assertLess(preflight, editor)
        self.assertIn("migrations.put(from,to)", move)
        self.assertIn("return update.commit()", move)
        self.assertNotIn("update.apply()", move)
        self.assertIn("!(entry.getValue() instanceof String)", move)

    def test_all_three_migrations_treat_identical_ids_as_safe_noop(self):
        for source, signature in (
            (OPTIONS, "static boolean moved("),
            (VIEWPORT, "static boolean move("),
            (STUDY, "static boolean move("),
        ):
            body = source.split(signature, 1)[1]
            self.assertIn("if(oldId.equals(newId)) return true", body) if "oldId" in body else self.assertIn("if(from.equals(to)) return true", body)

    def test_public_study_metadata_access_rejects_missing_document_or_page(self):
        self.assertIn("private static boolean validDocument(Context context, String document)", STUDY)
        self.assertIn("if (!validDocument(c, document)) return result;", STUDY)
        self.assertIn("return validDocument(c, document) && bookmarks(c, document).contains(page);", STUDY)
        self.assertIn("if (!validDocument(c, document) || page < 0) return;", STUDY)
        self.assertIn('if (!validDocument(c, document) || page < 0) return "";', STUDY)
        self.assertIn('if (!validDocument(c, document) || page < 0) return;', STUDY)


if __name__ == "__main__":
    unittest.main()
