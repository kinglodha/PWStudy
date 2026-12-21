"""Regression checks for launcher icon picker selection and safe fallbacks.

Run: python3 -m unittest discover -s tools -p 'test_launcher_icon_picker.py'
These source-contract checks complement (but do not replace) Android device tests.
"""
from pathlib import Path
import xml.etree.ElementTree as ET
import unittest

SOURCE = Path(__file__).resolve().parents[1] / "app/src/main/java/com/study/pwjarvis/SettingsActivity.java"


class LauncherIconPickerRegression(unittest.TestCase):
    def test_app_icon_offers_packaged_artwork_only(self):
        settings = SOURCE.read_text(encoding="utf-8")
        start = settings.index("private void chooseAppIcon()")
        picker = settings[start:settings.index("private void changeLauncher(", start)]
        self.assertIn('new String[]{"Black hole", "Minimal infinity"}', picker)
        for symbol in ("NamedPalette", "ColourWheel", "FullSpectrumPicker", "ACTION_PICK_IMAGES"):
            self.assertNotIn(symbol, picker)
        self.assertNotIn("pickShortcutPhoto", settings)
        self.assertNotIn("PhotoShortcutDialog", settings)
        self.assertNotIn("Home-screen photo shortcut", settings)
        for path in SOURCE.parent.glob("*.java"):
            source = path.read_text(encoding="utf-8")
            # Only an explicit document or folder action may request a pin.
            if path.name == "PdfManagerActivity.java":
                start = source.index("private void shortcut(Item f)")
                end = source.index("private Map<Integer,String> bookmarks", start)
                method = source[start:end]
                self.assertEqual(method.count("requestPinShortcut("), 1)
                self.assertIn("PdfViewerLauncher.intent(this,f.id,-1)", method)
                launcher = SOURCE.with_name("PdfViewerLauncher.kt").read_text()
                self.assertIn("Intent(context, PdfActivity::class.java)", launcher)
                self.assertIn("FileProvider.getUriForFile", launcher)
                self.assertIn("PdfCovers.digest(f.id)", method)
                self.assertIn("setShortLabel(f.name)", method)
                self.assertNotIn("MainActivity.class", method)
                self.assertIn('sheet.add("Add PDF to home screen",HOME,()->shortcut(f))', source)
                self.assertIn('if (n == 2) shortcut(folder);', source)
                self.assertIn('Pin folder to home screen', source)
                self.assertIn('PdfQuickAccess.library(this,"Folder").putExtra("folder_shortcut",f.id)', method)
                self.assertEqual(source.count("shortcut("), 3)
                source = source[:start] + source[end:]
            self.assertNotIn("requestPinShortcut(", source, path.name)
        self.assertIn("FullSpectrumPicker.show(", SOURCE.with_name("CustomizationActivity.java").read_text())

    def test_package_manager_failure_does_not_crash_icon_picker(self):
        settings = SOURCE.read_text(encoding="utf-8")
        start = settings.index("private void chooseAppIcon()")
        end = settings.index("private void changeLauncher(", start)
        picker = settings[start:end]
        self.assertIn("try {", picker)
        self.assertIn("current = LauncherIcons.current(this);", picker)
        self.assertIn("catch (RuntimeException error)", picker)
        self.assertIn("Could not load launcher icons. Please try again.", picker)
        self.assertLess(picker.index("return;", picker.index("catch (RuntimeException error)")),
                        picker.index("new AlertDialog.Builder(this)"))

    def test_successful_launcher_switch_survives_preview_refresh_failure(self):
        settings = SOURCE.read_text(encoding="utf-8")
        start = settings.index("private void changeLauncher(String alias)")
        end = settings.index("private void chooseNamedAccent()", start)
        method = settings[start:end]
        self.assertIn("LauncherIcons.select(this, alias);", method)
        self.assertIn("catch (RuntimeException refreshError)", method)
        self.assertIn("App icon saved. Reopen Settings", method)
        self.assertLess(method.index("LauncherIcons.select(this, alias);"),
                        method.index("try {", method.index("LauncherIcons.select(this, alias);")))
        self.assertLess(method.index("catch (RuntimeException refreshError)"),
                        method.index("catch (RuntimeException error)"))

    def test_oem_dialog_failure_keeps_settings_usable(self):
        settings = SOURCE.read_text(encoding="utf-8")
        start = settings.index("private void chooseAppIcon()")
        end = settings.index("private void changeLauncher(", start)
        picker = settings[start:end]
        dialog_start = picker.index('new AlertDialog.Builder(this).setTitle("Change app icon")')
        guard_start = picker.rfind("try {", 0, dialog_start)
        recovery = picker.index("catch (RuntimeException dialogError)", dialog_start)
        self.assertGreaterEqual(guard_start, 0)
        self.assertLess(guard_start, dialog_start)
        self.assertLess(dialog_start, recovery)
        self.assertIn("Could not open the icon chooser. Please try again.", picker)
        self.assertIn("Unable to display launcher icon chooser", picker)

    def test_invalid_picker_index_cannot_switch_launcher(self):
        settings = SOURCE.read_text(encoding="utf-8")
        start = settings.index("private void chooseAppIcon()")
        end = settings.index("private void changeLauncher(", start)
        picker = settings[start:end]
        guard = picker.index("if (index != 0 && index != 1)")
        reject = picker.index("return;", guard)
        switch = picker.index("changeLauncher(index == 0", guard)
        self.assertLess(guard, reject)
        self.assertLess(reject, switch)
        self.assertIn("Invalid launcher icon index:", picker)

    def test_missing_oem_activity_list_fails_closed_before_alias_changes(self):
        launcher = SOURCE.with_name("LauncherIcons.java").read_text(encoding="utf-8")
        start = launcher.index("private static List<ComponentName> enabled(Context context)")
        end = launcher.index("static String current(Context context)", start)
        enumeration = launcher[start:end]
        self.assertIn("if (activities == null)", enumeration)
        self.assertIn('throw new IllegalStateException("Launcher activity list is unavailable");', enumeration)
        self.assertLess(enumeration.index("if (activities == null)"),
                        enumeration.index("for (ActivityInfo activity : activities)"))
        self.assertIn("if (activity == null) continue;", enumeration)
        self.assertIn("if (name == null) continue;", enumeration)
        self.assertLess(enumeration.index("String name = activity.name;"),
                        enumeration.index("if (name == null) continue;"))
        self.assertLess(enumeration.index("if (name == null) continue;"),
                        enumeration.index("name.startsWith(COLOURED)"))
        select = launcher[launcher.index("static void select(Context context, String alias)"):]
        self.assertLess(select.index("List<ComponentName> previous = enabled(context);"),
                        select.index("pm.setComponentEnabledSettings(changes);"))
        self.assertLess(select.index("List<ComponentName> previous = enabled(context);"),
                        select.index("pm.setComponentEnabledSetting(target, on, flags);"))

    def test_empty_or_unrecognized_oem_launcher_snapshot_fails_closed(self):
        launcher = SOURCE.with_name("LauncherIcons.java").read_text(encoding="utf-8")
        enumeration = launcher[launcher.index("private static List<ComponentName> enabled(Context context)"):
                               launcher.index("static String current(Context context)")]
        self.assertIn("if (activities.length == 0)", enumeration)
        self.assertIn('throw new IllegalStateException("Launcher activity list is empty");', enumeration)
        self.assertIn("int declaredLaunchers = 0;", enumeration)
        self.assertIn("declaredLaunchers++;", enumeration)
        self.assertIn("if (declaredLaunchers == 0)", enumeration)
        self.assertIn('throw new IllegalStateException("No launcher aliases in activity list");', enumeration)
        self.assertLess(enumeration.index("if (activities.length == 0)"),
                        enumeration.index("for (ActivityInfo activity : activities)"))
        self.assertLess(enumeration.index("declaredLaunchers++;"),
                        enumeration.index("if (declaredLaunchers == 0)"))
        select = launcher[launcher.index("static void select(Context context, String alias)"):]
        self.assertLess(select.index("List<ComponentName> previous = enabled(context);"),
                        select.index("pm.setComponentEnabledSettings(changes);"))

    def test_partial_oem_launcher_snapshot_cannot_mutate_icons(self):
        launcher = SOURCE.with_name("LauncherIcons.java").read_text(encoding="utf-8")
        enumeration = launcher[launcher.index("private static List<ComponentName> enabled(Context context)"):
                               launcher.index("static String current(Context context)")]
        self.assertIn("boolean foundOriginal = false;", enumeration)
        self.assertIn("boolean foundMinimal = false;", enumeration)
        self.assertIn("if (ORIGINAL.equals(name)) foundOriginal = true;", enumeration)
        self.assertIn("if (MINIMAL.equals(name)) foundMinimal = true;", enumeration)
        self.assertIn("if (!foundOriginal || !foundMinimal)", enumeration)
        self.assertIn('throw new IllegalStateException("Incomplete launcher alias list");', enumeration)
        select = launcher[launcher.index("static void select(Context context, String alias)"):]
        self.assertLess(select.index("List<ComponentName> previous = enabled(context);"),
                        select.index("pm.setComponentEnabledSettings(changes);"))

    def test_duplicate_oem_alias_records_do_not_duplicate_component_updates(self):
        launcher = SOURCE.with_name("LauncherIcons.java").read_text(encoding="utf-8")
        enumeration = launcher[launcher.index("private static List<ComponentName> enabled(Context context)"):
                               launcher.index("static String current(Context context)")]
        self.assertIn("!result.contains(component)", enumeration)
        self.assertIn("result.add(component)", enumeration)
        self.assertLess(enumeration.index("!result.contains(component)"),
                        enumeration.index("result.add(component)"))
        select = launcher[launcher.index("static void select(Context context, String alias)"):]
        self.assertIn("pm.setComponentEnabledSettings(changes);", select)

    def test_launcher_alias_target_is_verified_before_component_mutation(self):
        launcher = SOURCE.with_name("LauncherIcons.java").read_text(encoding="utf-8")
        select = launcher[launcher.index("static void select(Context context, String alias)"):]
        self.assertIn("ActivityInfo targetInfo = pm.getActivityInfo(target,", select)
        self.assertIn("MainActivity.class.getName().equals(targetInfo.targetActivity)", select)
        self.assertIn("Launcher alias does not target the main activity", select)
        self.assertLess(select.index("targetInfo.targetActivity"),
                        select.index("List<ComponentName> previous = enabled(context);"))
        self.assertLess(select.index("targetInfo.targetActivity"),
                        select.index("pm.setComponentEnabledSettings(changes);"))

    def test_legacy_round_and_adaptive_icons_share_the_black_hole_artwork(self):
        res = SOURCE.parents[4] / "res"
        android = "{http://schemas.android.com/apk/res/android}"
        artwork = "@drawable/tweak_black_hole"
        self.assertTrue((res / "drawable-xxxhdpi/tweak_black_hole.webp").is_file())
        items = ET.parse(res / "values/launcher_icons.xml").getroot().findall("item")
        legacy = {item.get("name"): item.text for item in items if item.get("type") == "mipmap"}
        for name in ("ic_launcher", "ic_launcher_round"):
            self.assertEqual(legacy[name], "@mipmap/tweak_legacy")
            bitmap = ET.parse(res / "mipmap/tweak_legacy.xml").getroot()
            self.assertEqual(bitmap.get(android + "src"), artwork)
            adaptive = ET.parse(res / "mipmap-anydpi-v26" / (name + ".xml")).getroot()
            layer = adaptive.find("foreground").get(android + "drawable").split("/")[-1]
            self.assertEqual(ET.parse(res / "drawable" / (layer + ".xml")).getroot()
                             .get(android + "drawable"), artwork)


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
