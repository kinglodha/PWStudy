"""Regression contracts for the dedicated TWEAK video settings page."""
from pathlib import Path
import unittest

ROOT = Path(__file__).resolve().parents[1]
SETTINGS = (ROOT / "app/src/main/java/com/study/pwjarvis/SettingsActivity.java").read_text(
    encoding="utf-8"
)
PLAYER = (ROOT / "app/src/main/java/com/study/pwjarvis/PlayerActivity.java").read_text(
    encoding="utf-8"
)


class VideoSettingsRegressionTests(unittest.TestCase):
    def test_video_is_a_valid_settings_section(self):
        known = SETTINGS.split("private static boolean isKnownSection", 1)[1].split(
            "private String sectionTitle", 1
        )[0]
        self.assertIn('"video".equals(name)', known)
        self.assertIn('if ("video".equals(section)) return "Video player";', SETTINGS)

    def test_dashboard_routes_video_card_to_its_settings_page(self):
        card = next(line for line in SETTINGS.splitlines()
                    if ',"Video player",' in line)
        self.assertIn('openSection("video")', card)
        self.assertNotIn("LibraryActivity.class", card)

    def test_opacity_control_uses_the_existing_player_preference(self):
        self.assertIn('"tweak_player_controls_v1"', SETTINGS)
        self.assertIn('"rotate_alpha"', SETTINGS)
        self.assertIn('putFloat("rotate_alpha", opacityValues[which])', SETTINGS)
        self.assertIn('getSharedPreferences(CONTROL_PREFS, MODE_PRIVATE).getFloat(ROTATE_ALPHA, .62f)', PLAYER)

    def test_opacity_picker_has_bounded_named_choices(self):
        self.assertIn('new String[]{"35% · Very transparent", "50% · Transparent", "62% · Balanced", "80% · More visible"}', SETTINGS)
        # Float.isFinite is not available on every supported Android runtime.
        # Keep the test aligned with the minSdk-23-compatible NaN/infinity guards.
        self.assertIn("!Float.isNaN(value) && !Float.isInfinite(value)", SETTINGS)
        self.assertIn("Math.max(0f, Math.min(1f, value))", SETTINGS)

    def test_android_smoke_exercises_picker_and_activity_recreation(self):
        smoke = (ROOT / "app/src/androidTest/java/com/study/pwjarvis/PdfSmoke.java").read_text(
            encoding="utf-8"
        )
        self.assertIn("testVideoSettings();", smoke)
        self.assertIn('putFloat("rotate_alpha"', SETTINGS)
        self.assertIn("Video opacity was lost after Activity recreation", smoke)
        self.assertIn('waitForAccessibilityText("62% · Balanced", 15000L)', smoke)
        self.assertIn('waitForAccessibilityText("80% · More visible", 15000L)', smoke)

    def test_android_video_smoke_uses_bounded_accessibility_waits(self):
        smoke = (ROOT / "app/src/androidTest/java/com/study/pwjarvis/PdfSmoke.java").read_text(
            encoding="utf-8"
        )
        method = smoke.split("private void testVideoSettings()", 1)[1].split(
            "private void testCopies", 1
        )[0]
        self.assertIn("waitForAccessibilityText", method)
        self.assertNotIn("waitForIdleSync()", method)
        self.assertIn('clickAccessibilityNode("Video player", 10000L)', method)
        self.assertIn("private void clickAccessibilityNode(String expected, long timeoutMs)", smoke)
        self.assertIn("node.isVisibleToUser()", smoke)
        self.assertIn("AccessibilityNodeInfo.AccessibilityAction.ACTION_SHOW_ON_SCREEN.getId()", smoke)
        self.assertIn("Application.ActivityLifecycleCallbacks", method)
        self.assertIn("registerActivityLifecycleCallbacks(lifecycle)", method)
        self.assertIn("waitForResumedActivity(resumed, 5000L)", method)
        self.assertIn("runOnMainSync(settings::recreate)", method)
        self.assertIn("private void waitForAccessibilityText(String expected, long timeoutMs)", smoke)
        self.assertNotIn("ActivityLifecycleMonitorRegistry", smoke)
        self.assertIn("Video settings: Activity recreation verified", method)
        self.assertNotIn("force-stop", method)
        self.assertNotIn("startActivitySync(", method)

    def test_video_page_keeps_access_to_offline_library(self):
        video = SETTINGS.split('if ("video".equals(section)) {', 1)[1].split(
            'if ("telegram".equals(section)) {', 1
        )[0]
        self.assertIn("LibraryActivity.class", video)
        self.assertIn("Playback resumes from the saved lecture position", video)
        self.assertNotIn("clear()", video)


if __name__ == "__main__":
    unittest.main()
