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

    def test_ambiguous_picker_results_are_rejected_before_image_access(self):
        result = SOURCE.split("@Override protected void onActivityResult", 1)[1]
        guard = result.split("validateSelectedWallpaper(uri);", 1)[0]
        self.assertIn("clips.getItemCount() != 1", guard)
        self.assertIn("!uri.equals(clips.getItemAt(0).getUri())", guard)
        self.assertIn('Select only one image', guard)
        self.assertIn('catch (RuntimeException malformedResult)', guard)
        self.assertIn('"content".equalsIgnoreCase(uri.getScheme())', guard)
        self.assertIn('"file".equalsIgnoreCase(uri.getScheme())', guard)
        self.assertLess(guard.index("clips.getItemCount() != 1"),
                        guard.index('if (uri == null ||'))

    def test_known_length_document_size_checked_before_decode(self):
        validation = SOURCE.split("private void validateSelectedWallpaper(", 1)[1].split(
            "private void savePrivateWallpaperCopy(", 1)[0]
        self.assertIn('openAssetFileDescriptor(source, "r")', validation)
        self.assertIn("descriptor.getLength()", validation)
        self.assertIn("length > 20L * 1024 * 1024", validation)
        self.assertLess(validation.index("descriptor.getLength()"),
                        validation.index("BitmapFactory.decodeStream("))

    def test_null_descriptor_uses_bounded_stream_instead_of_rejecting_image(self):
        validation = SOURCE.split("private void validateSelectedWallpaper(", 1)[1].split(
            "private void savePrivateWallpaperCopy(", 1)[0]
        self.assertIn("if (descriptor != null)", validation)
        self.assertNotIn('if (descriptor == null) throw', validation)
        self.assertIn("getContentResolver().openInputStream(source)", validation)
        self.assertLess(validation.index("if (descriptor != null)"),
                        validation.index("while ((count = input.read(buffer)) != -1)"))
        self.assertIn("if (bytes > limit)", validation)
        self.assertIn("BitmapFactory.decodeStream(input, null, bounds)", validation)

    def test_stream_only_provider_fallback_keeps_decode_validation(self):
        validation = SOURCE.split("private void validateSelectedWallpaper(", 1)[1].split(
            "private void savePrivateWallpaperCopy(", 1)[0]
        self.assertIn("catch (java.io.FileNotFoundException | UnsupportedOperationException noDescriptor)", validation)
        self.assertIn("getContentResolver().openInputStream(source)", validation)
        self.assertIn("bounds.outWidth <= 0 || bounds.outHeight <= 0", validation)
        self.assertLess(validation.index("catch (java.io.FileNotFoundException"),
                        validation.index("BitmapFactory.decodeStream("))
        self.assertNotIn("catch (SecurityException", validation)


    def test_temporary_gallery_copy_validates_without_preopening_stream(self):
        result = SOURCE.split("@Override protected void onActivityResult", 1)[1].split(
            "private void validateSelectedWallpaper(", 1)[0]
        persistable = result.index("if ((data.getFlags() & Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION) != 0)")
        validation = result.index("validateSelectedWallpaper(uri);")
        fallback = result.index("savePrivateWallpaperCopy(uri);")
        self.assertLess(persistable, validation)
        self.assertLess(validation, fallback)
        self.assertNotIn("validateSelectedWallpaper(uri);", result[:persistable])
        copy = SOURCE.split("private void savePrivateWallpaperCopy(", 1)[1]
        self.assertIn("if (copied > limit)", copy)
        self.assertIn("BitmapFactory.decodeFile(temporary.getAbsolutePath(), bounds)", copy)

    def test_unknown_length_document_stream_is_bounded_before_decode(self):
        validation = SOURCE.split("private void validateSelectedWallpaper(", 1)[1].split(
            "private void savePrivateWallpaperCopy(", 1)[0]
        self.assertIn("while ((count = input.read(buffer)) != -1)", validation)
        self.assertIn("if (bytes > limit) throw new java.io.IOException", validation)
        self.assertIn('if (bytes == 0) throw new java.io.IOException("Image is empty")', validation)
        self.assertLess(validation.index("if (bytes > limit)"),
                        validation.index("BitmapFactory.decodeStream("))



if __name__ == "__main__":
    unittest.main()
