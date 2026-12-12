"""Source-level regression checks for gallery picker security fallback."""
import pathlib
import unittest

SOURCE = (pathlib.Path(__file__).resolve().parents[1] /
          "app/src/main/java/com/study/pwjarvis/CustomizationActivity.java").read_text()


class WallpaperPickerSecurityTests(unittest.TestCase):
    def test_document_picker_security_denial_uses_gallery_fallback(self):
        picker = SOURCE.split("private void pickImage()", 1)[1].split(
            "@Override protected void onActivityResult", 1)[0]
        self.assertIn("Intent.ACTION_OPEN_DOCUMENT", picker)
        self.assertIn("catch (ActivityNotFoundException | SecurityException unavailable)", picker)
        self.assertIn("Intent.ACTION_GET_CONTENT", picker)
        self.assertLess(picker.index("Intent.ACTION_OPEN_DOCUMENT"),
                        picker.index("Intent.ACTION_GET_CONTENT"))

    def test_gallery_security_denial_is_handled_without_crash(self):
        picker = SOURCE.split("private void pickImage()", 1)[1].split(
            "@Override protected void onActivityResult", 1)[0]
        self.assertIn("catch (ActivityNotFoundException | SecurityException missingGallery)", picker)
        self.assertIn('Toast.makeText(this, "Image picker unavailable"', picker)


if __name__ == "__main__":
    unittest.main()
