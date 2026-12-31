"""Guard the Android Settings recovery smoke test and its lifecycle assertions."""
from pathlib import Path
import unittest

ROOT = Path(__file__).resolve().parents[1]
SMOKE = (ROOT / "app/src/androidTest/java/com/study/pwjarvis/PdfSmoke.java").read_text(
    encoding="utf-8"
)
SETTINGS = (ROOT / "app/src/main/java/com/study/pwjarvis/SettingsActivity.java").read_text(
    encoding="utf-8"
)
WORKFLOW = (ROOT / ".github/workflows/android.yml").read_text(encoding="utf-8")


class SettingsIntentRecoverySmokeTests(unittest.TestCase):
    def test_wrong_typed_section_extra_is_exercised_on_android(self):
        self.assertIn('putExtra("section",7)', SMOKE)
        self.assertIn('waitForPage(malformed,"Settings")', SMOKE)
        self.assertIn('"Search TWEAK settings"', SMOKE)

    def test_system_back_from_pdf_settings_returns_to_dashboard(self):
        self.assertIn('putExtra("section","pdf")', SMOKE)
        self.assertIn("sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)", SMOKE)
        self.assertIn('"Settings"', SMOKE)
        self.assertIn('"Settings Back navigation did not restore dashboard"', SMOKE)
        self.assertIn("detail::recreate", SMOKE)
        self.assertIn("detail.isDestroyed()", SMOKE)
        self.assertIn("getUiAutomation().getRootInActiveWindow()", SMOKE)
        self.assertIn('"Search TWEAK settings"', SMOKE)
        self.assertIn('"Settings recreation did not restore the dashboard without a stale detail section"', SMOKE)
        launch = SMOKE.split("private Activity launchWithoutIdle(Intent intent)", 1)[1].split(
            "private void close(Activity a)", 1
        )[0]
        self.assertIn("startActivitySync(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))", launch)
        self.assertNotIn("app.startActivity(", launch)
        self.assertNotIn("waitForIdleSync()", launch)

    def test_android_device_check_executes_settings_recovery_smoke(self):
        self.assertIn("testSettingsRecovery();", SMOKE)
        self.assertIn("Exercise version upgrade, reader, FileProvider, and library themes", WORKFLOW)
        self.assertIn("bash tools/device_check.sh", WORKFLOW)

    def test_settings_activity_handles_malformed_and_unknown_sections(self):
        self.assertIn('getIntent().getStringExtra("section")', SETTINGS)
        self.assertIn("catch (RuntimeException error)", SETTINGS)
        self.assertIn("showDashboardSafely();", SETTINGS)
        self.assertIn("!isKnownSection(section)", SETTINGS)

    def test_section_error_screen_failure_falls_back_without_crashing_settings(self):
        recovery = SETTINGS.split("private void recoverAfterSectionFailure", 1)[1].split(
            "private void showSectionError", 1
        )[0]
        self.assertIn("showSectionError(sectionError)", recovery)
        self.assertIn("catch (RuntimeException recoveryError)", recovery)
        self.assertIn("showDashboardSafely()", recovery)
        self.assertIn("catch (RuntimeException dashboardError)", recovery)
        self.assertIn("Settings could not load.", recovery)
        self.assertIn("setContentView(fallback)", recovery)
        fallback_setup = recovery.split("TextView fallback", 1)[0]
        self.assertIn("try {", fallback_setup)
        self.assertIn("catch (RuntimeException fatalUiError)", recovery)
        self.assertIn("finish()", recovery)

    def test_settings_detail_back_clears_stale_section_extra(self):
        back = SETTINGS.split("private void returnToDashboard()", 1)[1].split(
            "private void buildDetail()", 1
        )[0]
        self.assertIn('getIntent().removeExtra("section")', back)
        self.assertIn("showDashboardSafely();", back)

    def test_picker_search_aliases_only_match_relevant_controls(self):
        aliases = SETTINGS.split("private static String pickerSearchTerms", 1)[1].split(
            "private void addPicker", 1
        )[0]
        self.assertIn('"Reading theme".equals(heading)', aliases)
        self.assertIn('"Toolbar auto-hide".equals(heading)', aliases)
        self.assertIn('"Rotation button opacity".equals(heading)', aliases)
        self.assertIn('"Telegram rotation button position".equals(heading)', aliases)
        self.assertIn('pickerSearchTerms(heading)', SETTINGS)
        self.assertNotIn(' : " toolbar timeout hide"', SETTINGS)

    def test_settings_search_normalizes_punctuation_and_repeated_spacing(self):
        self.assertIn("normalizeSearchText(search.getText().toString())", SETTINGS)
        helper = SETTINGS.split("private static String normalizeSearchText", 1)[1].split(
            "private String version()", 1
        )[0]
        self.assertIn('replaceAll("[^\\\\p{L}\\\\p{N}]+", " ")', helper)
        self.assertIn('replaceAll("\\\\s+", " ")', helper)
        self.assertIn("Locale.ROOT", helper)

    def test_dashboard_search_normalizes_card_text_and_keywords(self):
        dashboard = SETTINGS.split("private void showDashboardSafely()", 1)[1].split(
            "private static String normalizeSearchText", 1
        )[0]
        self.assertIn(
            'String haystack = normalizeSearchText(terms[0]+(deep.isChecked()?" "+terms[1]:""));',
            dashboard,
        )
        self.assertIn('normalizeSearchText(search.getText().toString())', dashboard)

    def test_detail_picker_search_uses_same_punctuation_normalization(self):
        detail = SETTINGS.split("search.addTextChangedListener", 1)[1].split(
            "screen.requestFocus();", 1
        )[0]
        self.assertIn("normalizeSearchText(value.toString())", detail)
        self.assertIn("normalizeSearchText(String.valueOf(row.getTag()))", detail)
        self.assertIn('query.split(" ")', detail)
        self.assertNotIn("value.toString().trim().toLowerCase(Locale.ROOT)", detail)

    def test_update_apk_inspection_dispatch_failure_does_not_crash_settings(self):
        dispatch = SETTINGS.split(
            "if (request == TweakUpdate.PICK)", 1
        )[1].split("if (request == PICK_GALLERY_SHORTCUT)", 1)[0]
        self.assertIn("try {", dispatch)
        self.assertIn("TweakUpdate.inspect(this, data);", dispatch)
        self.assertIn("catch (RuntimeException dispatchFailure)", dispatch)
        self.assertIn('"Could not start APK inspection"', dispatch)
        self.assertIn('notifyUser("Could not start APK inspection. Settings is still available.");', dispatch)


    def test_dashboard_safe_mode_has_last_resort_recovery(self):
        recovery = SETTINGS.split("private void showDashboardSafely()", 1)[1].split(
            "private void showDashboard()", 1
        )[0]
        self.assertIn("catch (RuntimeException fallbackError)", recovery)
        self.assertIn("Settings safe-mode dashboard failed", recovery)
        self.assertIn("Settings could not load.", recovery)
        self.assertIn("setContentView(minimal)", recovery)
        self.assertIn("catch (RuntimeException fatalUiError)", recovery)
        self.assertIn("finish()", recovery)



if __name__ == "__main__":
    unittest.main()
