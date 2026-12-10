"""Regression checks for launcher icon picker selection and safe fallbacks.

Run: python3 -m unittest discover -s tools -p 'test_launcher_icon_picker.py'
These source-contract checks complement (but do not replace) Android device tests.
"""
from pathlib import Path
import re
import unittest

SOURCE = Path(__file__).resolve().parents[1] / "app/src/main/java/com/study/pwjarvis/SettingsActivity.java"


class LauncherIconPickerRegression(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.source = SOURCE.read_text(encoding="utf-8")

    def method(self, start, end):
        match = re.search(
            r"private (?:boolean|void) " + re.escape(start) + r"\([^)]*\)\s*\{",
            self.source,
        )
        self.assertIsNotNone(match, f"Missing {start}")
        boundary = self.source.find("    private ", match.end())
        return self.source[match.start():boundary if boundary >= 0 else None]

    def test_palette_requires_all_generated_arrays(self):
        body = self.method("hasCompleteLauncherPalette", "refreshIcon")
        for field in ("names", "colours", "icons"):
            with self.subTest(field=field):
                self.assertIn(f"palette.{field} != null", body)
                self.assertIn(f"palette.{field}.length != 120", body)

    def test_palette_rejects_missing_names_and_drawables(self):
        body = self.method("hasCompleteLauncherPalette", "refreshIcon")
        self.assertIn("palette.names[i] == null", body)
        self.assertIn("palette.names[i].trim().isEmpty()", body)
        self.assertIn("palette.icons[i] == 0", body)
        self.assertIn("return false;", body)

    def test_missing_palette_never_opens_named_picker(self):
        body = self.method("chooseAppIcon", "chooseNamedLauncherShade")
        self.assertIn("boolean namedAvailable = hasCompleteLauncherPalette()", body)
        self.assertIn('new String[]{"Original Tweak", "Minimal infinity"}', body)
        self.assertIn("if (which == 2)", body)

    def test_named_icon_picker_retries_palette_after_failed_initialization(self):
        helper = self.method("ensureNamedPalette", "hasCompleteLauncherPalette")
        self.assertIn("if (hasCompleteLauncherPalette()) return true;", helper)
        self.assertIn("palette = new NamedPalette(this);", helper)
        self.assertIn("catch (RuntimeException error)", helper)
        self.assertIn("palette = null;", helper)
        choose = self.method("chooseAppIcon", "chooseNamedLauncherShade")
        self.assertIn("int shade = ensureNamedPalette()", choose)
        named = self.method("chooseNamedLauncherShade", "changeLauncher")
        self.assertIn("if (!ensureNamedPalette())", named)

    def test_filtered_click_uses_original_palette_index(self):
        body = self.method("chooseNamedLauncherShade", "changeLauncher")
        self.assertIn("visible.add(i)", body)
        self.assertIn("if (position < 0 || position >= visible.size()) return;", body)
        self.assertIn("int paletteIndex = visible.get(position);", body)
        self.assertIn("LauncherIcons.named(colours[paletteIndex])", body)
        self.assertNotIn("LauncherIcons.named(colours[position])", body)

    def test_filter_handles_unselected_shade_without_negative_selection(self):
        body = self.method("chooseNamedLauncherShade", "changeLauncher")
        self.assertIn("list.clearChoices()", body)
        self.assertIn("if (selected >= 0) list.setItemChecked(selected, true)", body)


    def test_colour_picker_restores_palette_after_activity_recreation(self):
        source = SOURCE.read_text(encoding="utf-8")
        start = source.index("if (request == NAMED_ACCENT || request == NAMED_ICON)")
        end = source.index("if (request == IMPORT_ICON)", start)
        body = source[start:end]
        self.assertIn("if (!ensureNamedPalette())", body)
        self.assertIn("Colour palette unavailable. Try again.", body)
        self.assertIn("if (palette.indexOf(colour) < 0)", body)
        self.assertLess(body.index("if (!ensureNamedPalette())"),
                        body.index("palette.indexOf(colour)"))
        # A non-null but incomplete palette must also be rejected.
        helper = self.method("ensureNamedPalette", "hasCompleteLauncherPalette")
        self.assertIn("if (hasCompleteLauncherPalette()) return true;", helper)
        self.assertIn("return hasCompleteLauncherPalette();", helper)


class PhotoPickerResultRegression(unittest.TestCase):
    """Photo shortcuts must not silently accept ambiguous multi-image results."""

    def test_photo_picker_rejects_multiple_items_even_with_data_uri(self):
        source = SOURCE.read_text(encoding="utf-8")
        start = source.index("if (request == IMPORT_ICON)")
        end = source.index("// Backup providers can return malformed parcelables", start)
        body = source[start:end]
        self.assertIn("android.content.ClipData clips = data.getClipData();", body)
        self.assertIn("clips.getItemCount() > 1", body)
        self.assertIn("!image.equals(clips.getItemAt(0).getUri())", body)
        self.assertLess(body.index("!image.equals("), body.index("if (image == null && clips"))
        self.assertIn("Select only one shortcut photo.", body)
        self.assertLess(body.index("clips.getItemCount() > 1"), body.index("if (image == null && clips"))
        self.assertIn("catch (RuntimeException e)", body)


class BackupDocumentResultRegression(unittest.TestCase):
    """Source-level guard against malformed OEM document picker results."""

    def test_backup_result_uri_is_resolved_once_and_guarded(self):
        source = SOURCE.read_text(encoding="utf-8")
        start = source.index("if (request != EXPORT_READER && request != IMPORT_READER) return;")
        end = source.index("if (request == EXPORT_READER)", start)
        guarded = source[start:end]
        self.assertIn("android.net.Uri selected = data.getData();", guarded)
        self.assertIn("if (selected == null && clips != null", guarded)
        self.assertIn("data.getClipData()", guarded)
        self.assertIn("clips.getItemCount() == 1", guarded)
        self.assertIn("clips.getItemCount() > 1", guarded)
        self.assertIn("!selected.equals(clips.getItemAt(0).getUri())", guarded)
        self.assertLess(guarded.index("!selected.equals("), guarded.index("backupUri = selected;"))
        self.assertIn("Select only one backup document.", guarded)
        self.assertLess(guarded.index("clips.getItemCount() > 1"), guarded.index("backupUri = selected;"))
        self.assertIn("backupUri = selected;", guarded)
        self.assertIn("catch (RuntimeException error)", guarded)
        self.assertIn("if (backupUri == null)", guarded)
        self.assertIn("openOutputStream(backupUri", source)
        self.assertIn("openInputStream(backupUri", source)


class LocalPickerUriRegression(unittest.TestCase):
    """External pickers must not pass remote or malformed URIs to file handlers."""

    def test_photo_and_backup_validate_selected_uri(self):
        source = SOURCE.read_text(encoding="utf-8")
        self.assertIn("image != null && !isLocalPickerUri(image)", source)
        self.assertIn("if (!isLocalPickerUri(backupUri))", source)
        self.assertIn("Choose a local photo from your device.", source)
        self.assertIn("Choose a local backup document.", source)

    def test_backup_requires_saf_content_uri_before_opening_streams(self):
        source = SOURCE.read_text(encoding="utf-8")
        start = source.index("if (backupUri == null)")
        end = source.index("if (request == EXPORT_READER)", start)
        guard = source[start:end]
        self.assertIn('"content".equalsIgnoreCase(backupUri.getScheme())', guard)
        self.assertIn("!isLocalPickerUri(backupUri)", guard)
        self.assertIn("Choose a local backup document.", guard)
        self.assertLess(guard.index('"content".equalsIgnoreCase'), guard.index("!isLocalPickerUri"))

    def test_only_absolute_local_file_and_content_uris_are_accepted(self):
        source = SOURCE.read_text(encoding="utf-8")
        start = source.index("private boolean isLocalPickerUri(")
        end = source.index("private void notifyUser(", start)
        body = source[start:end]
        self.assertIn('"content".equalsIgnoreCase(scheme)', body)
        self.assertIn('"file".equalsIgnoreCase(scheme)', body)
        self.assertIn("uri.getAuthority() != null", body)
        self.assertIn("path.startsWith(\"/\")", body)
        self.assertIn("return false;", body)


if __name__ == "__main__":
    unittest.main()
