"""Source-level regression checks for the least-privilege gallery shortcut flow."""
from pathlib import Path
import unittest

SOURCE = (Path(__file__).resolve().parents[1] /
          "app/src/main/java/com/study/pwjarvis/SettingsActivity.java").read_text()


class GalleryHomeShortcutRegression(unittest.TestCase):
    def test_photo_picker_is_preferred_with_single_image_saf_fallback(self):
        method = SOURCE.split("private void chooseGalleryShortcut()", 1)[1].split(
            "private android.graphics.Bitmap readShortcutBitmap", 1)[0]
        self.assertIn("Build.VERSION.SDK_INT >= 33", method)
        self.assertIn("MediaStore.ACTION_PICK_IMAGES", method)
        self.assertIn("MediaStore.EXTRA_PICK_IMAGES_MAX, 1", method)
        self.assertIn("startActivityForResult(photoPicker, PICK_GALLERY_SHORTCUT)", method)
        self.assertIn("catch (android.content.ActivityNotFoundException unavailable)", method)
        self.assertIn("Intent.ACTION_OPEN_DOCUMENT", method)
        self.assertIn("documentPicker.addCategory(Intent.CATEGORY_OPENABLE)", method)
        self.assertIn('documentPicker.setType("image/*")', method)
        self.assertIn("Intent.FLAG_GRANT_READ_URI_PERMISSION", method)
        self.assertLess(method.index("MediaStore.ACTION_PICK_IMAGES"),
                        method.index("Intent.ACTION_OPEN_DOCUMENT"))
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

    def test_unchecked_provider_failure_is_recovered_without_crashing_settings(self):
        method = SOURCE.split("private void createGalleryShortcut(Intent data)", 1)[1].split(
            "private void changeLauncher", 1)[0]
        self.assertIn("catch (RuntimeException providerFailure)", method)
        self.assertIn("Gallery shortcut provider failed", method)
        self.assertIn("The image provider could not read this image.", method)
        self.assertLess(method.index("catch (RuntimeException providerFailure)"),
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

    def test_decoded_bitmap_is_recycled_after_shortcut_request(self):
        method = SOURCE.split("private void createGalleryShortcut(Intent data)", 1)[1].split(
            "private void changeLauncher", 1)[0]
        self.assertIn("finally {", method)
        self.assertIn("if (!bitmap.isRecycled()) bitmap.recycle();", method)
        self.assertLess(method.index("ShortcutManagerCompat.requestPinShortcut(this, shortcut, null)"),
                        method.index("bitmap.recycle();"))

    def test_pin_request_memory_exhaustion_is_recovered_and_bitmap_is_released(self):
        method = SOURCE.split("private void createGalleryShortcut(Intent data)", 1)[1].split(
            "private void changeLauncher", 1)[0]
        request = method.index("ShortcutManagerCompat.requestPinShortcut(this, shortcut, null)")
        recovery = method.index('catch (OutOfMemoryError exhausted)', request)
        cleanup = method.index("finally {", recovery)
        self.assertLess(request, recovery)
        self.assertLess(recovery, cleanup)
        self.assertIn("Gallery shortcut request exceeded available memory", method)
        self.assertIn("Not enough memory to create this shortcut.", method)
        self.assertIn("if (!bitmap.isRecycled()) bitmap.recycle();", method[cleanup:])

    def test_gallery_shortcut_does_not_claim_to_change_app_drawer_icon(self):
        self.assertIn("App drawer icons use packaged artwork.", SOURCE)
        self.assertIn("Create home shortcut from photo", SOURCE)
        self.assertIn("PICK_GALLERY_SHORTCUT", SOURCE)


if __name__ == "__main__":
    unittest.main()
