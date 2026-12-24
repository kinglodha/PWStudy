"""Source-level regression checks for the least-privilege gallery shortcut flow."""
from pathlib import Path
import unittest

SOURCE = (Path(__file__).resolve().parents[1] /
          "app/src/main/java/com/study/pwjarvis/SettingsActivity.java").read_text()


class GalleryHomeShortcutRegression(unittest.TestCase):
    def test_picker_uses_single_open_document_image(self):
        method = SOURCE.split("private void chooseGalleryShortcut()", 1)[1].split(
            "private android.graphics.Bitmap readShortcutBitmap", 1)[0]
        self.assertIn("Intent.ACTION_OPEN_DOCUMENT", method)
        self.assertIn('picker.setType("image/*")', method)
        self.assertIn("Intent.CATEGORY_OPENABLE", method)
        self.assertIn("Intent.FLAG_GRANT_READ_URI_PERMISSION", method)
        self.assertNotIn("MANAGE_EXTERNAL_STORAGE", method)

    def test_result_requires_one_local_content_uri(self):
        method = SOURCE.split("private void createGalleryShortcut(Intent data)", 1)[1].split(
            "private void changeLauncher", 1)[0]
        self.assertIn('clips.getItemCount() > 1', method)
        self.assertIn('"content".equalsIgnoreCase(uri.getScheme())', method)
        self.assertIn("isLocalPickerUri(uri)", method)

    def test_image_decode_is_bounded(self):
        method = SOURCE.split("private android.graphics.Bitmap readShortcutBitmap", 1)[1].split(
            "private void createGalleryShortcut", 1)[0]
        self.assertIn("pixels > 100000000L", method)
        self.assertIn("bounds.outWidth > 32768", method)
        self.assertIn("bounds.outHeight > 32768", method)
        self.assertIn("while (bounds.outWidth / sample > 512 || bounds.outHeight / sample > 512)", method)
        self.assertIn("BitmapFactory.decodeStream", method)

    def test_decode_memory_exhaustion_is_recovered_without_crashing_settings(self):
        method = SOURCE.split("private void createGalleryShortcut(Intent data)", 1)[1].split(
            "private void changeLauncher", 1)[0]
        self.assertIn("catch (OutOfMemoryError exhausted)", method)
        self.assertIn("This image is too large to use as a shortcut.", method)
        self.assertLess(method.index("catch (OutOfMemoryError exhausted)"),
                        method.index("new androidx.core.content.pm.ShortcutInfoCompat.Builder"))

    def test_checked_provider_io_failure_is_recovered_before_shortcut_creation(self):
        method = SOURCE.split("private void createGalleryShortcut(Intent data)", 1)[1].split(
            "private void changeLauncher", 1)[0]
        self.assertIn("catch (java.io.IOException | SecurityException unreadable)", method)
        self.assertIn("Could not read selected gallery image", method)
        self.assertIn("Choose another image and try again.", method)
        self.assertLess(method.index("catch (java.io.IOException | SecurityException unreadable)"),
                        method.index("new androidx.core.content.pm.ShortcutInfoCompat.Builder"))

    def test_unchecked_provider_and_decoder_failures_are_recovered(self):
        method = SOURCE.split("private void createGalleryShortcut(Intent data)", 1)[1].split(
            "private void changeLauncher", 1)[0]
        self.assertIn("catch (RuntimeException providerFailure)", method)
        self.assertIn("Gallery image provider failed", method)
        self.assertIn("The selected image provider failed.", method)
        self.assertLess(method.index("catch (RuntimeException providerFailure)"),
                        method.index("new androidx.core.content.pm.ShortcutInfoCompat.Builder"))

    def test_shortcut_uses_compat_api_and_existing_main_activity(self):
        method = SOURCE.split("private void createGalleryShortcut(Intent data)", 1)[1].split(
            "private void changeLauncher", 1)[0]
        self.assertIn("ShortcutManagerCompat.isRequestPinShortcutSupported(this)", method)
        self.assertIn("ShortcutManagerCompat.requestPinShortcut(this, shortcut, null)", method)
        self.assertIn("new Intent(this, MainActivity.class)", method)
        self.assertIn('setShortLabel("TWEAK")', method)

    def test_gallery_shortcut_does_not_claim_to_change_app_drawer_icon(self):
        self.assertIn("App drawer icons use packaged artwork.", SOURCE)
        self.assertIn("Create home shortcut from photo", SOURCE)
        self.assertIn("PICK_GALLERY_SHORTCUT", SOURCE)


if __name__ == "__main__":
    unittest.main()
