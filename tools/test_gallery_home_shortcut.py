"""Source-level regression checks for the least-privilege gallery shortcut flow."""
from pathlib import Path
import unittest

SOURCE = (Path(__file__).resolve().parents[1] /
          "app/src/main/java/com/study/pwjarvis/SettingsActivity.java").read_text()


class GalleryHomeShortcutRegression(unittest.TestCase):
    def test_android_photo_picker_is_preferred_with_saf_fallback(self):
        method = SOURCE.split("private void chooseGalleryShortcut()", 1)[1].split(
            "private android.graphics.Bitmap readShortcutBitmap", 1)[0]
        self.assertIn("Build.VERSION_CODES.TIRAMISU", method)
        self.assertIn("MediaStore.ACTION_PICK_IMAGES", method)
        self.assertIn("launchDocumentGalleryPicker()", method)
        self.assertIn("Intent.FLAG_GRANT_READ_URI_PERMISSION", method)
        fallback = SOURCE.split("private void launchDocumentGalleryPicker()", 1)[1].split(
            "private void chooseGalleryShortcut()", 1)[0]
        self.assertIn("Intent.ACTION_OPEN_DOCUMENT", fallback)
        self.assertIn("Intent.CATEGORY_OPENABLE", fallback)
        self.assertIn('picker.setType("image/*")', fallback)
        self.assertNotIn("MANAGE_EXTERNAL_STORAGE", method + fallback)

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

    def test_io_failure_is_recovered_without_crashing_settings(self):
        method = SOURCE.split("private void createGalleryShortcut(Intent data)", 1)[1].split(
            "private void changeLauncher", 1)[0]
        self.assertIn("catch (java.io.IOException unreadable)", method)
        self.assertIn("The selected image could not be read.", method)
        self.assertLess(method.index("catch (java.io.IOException unreadable)"),
                        method.index("new androidx.core.content.pm.ShortcutInfoCompat.Builder"))

    def test_decode_memory_exhaustion_is_recovered_without_crashing_settings(self):
        method = SOURCE.split("private void createGalleryShortcut(Intent data)", 1)[1].split(
            "private void changeLauncher", 1)[0]
        self.assertIn("catch (OutOfMemoryError exhausted)", method)
        self.assertIn("This image is too large to use as a shortcut.", method)
        self.assertLess(method.index("catch (OutOfMemoryError exhausted)"),
                        method.index("new androidx.core.content.pm.ShortcutInfoCompat.Builder"))

    def test_launcher_support_query_failure_is_recovered(self):
        method = SOURCE.split("private void createGalleryShortcut(Intent data)", 1)[1].split(
            "private void changeLauncher", 1)[0]
        self.assertIn("catch (RuntimeException launcherError)", method)
        self.assertIn("Unable to query launcher shortcut support", method)
        self.assertLess(method.index("catch (RuntimeException launcherError)"),
                        method.index("readShortcutBitmap(uri)"))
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
