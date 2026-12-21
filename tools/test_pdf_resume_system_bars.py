"""Source-level regression checks for immersive PDF system-bar restoration."""
from pathlib import Path
import unittest

ROOT = Path(__file__).resolve().parents[1]
ACTIVITY = (ROOT / "app/src/main/java/com/study/pwjarvis/PdfActivity.java").read_text()
BARS = (ROOT / "app/src/main/java/com/study/pwjarvis/PdfSystemBars.java").read_text()


class PdfResumeSystemBarsTests(unittest.TestCase):
    def test_resume_reapplies_reader_only_bar_policy(self):
        resume = ACTIVITY.split("@Override protected void onResume()", 1)[1].split(
            "@Override", 1)[0]
        self.assertIn("super.onResume();", resume)
        self.assertIn("PdfSystemBars.apply(getWindow(), fullscreen);", resume)
        self.assertLess(resume.index("super.onResume();"),
                        resume.index("PdfSystemBars.apply(getWindow(), fullscreen);"))

    def test_focus_return_and_fullscreen_toggle_use_same_policy(self):
        self.assertIn("if (focused) PdfSystemBars.apply(getWindow(), fullscreen);", ACTIVITY)
        toggle = ACTIVITY.split("private void toggleFullscreen()", 1)[1].split(
            "@Override", 1)[0]
        self.assertIn("PdfSystemBars.apply(getWindow(), fullscreen);", toggle)

    def test_status_bar_hidden_without_forcing_navigation_hidden(self):
        self.assertIn("bars.hide(WindowInsetsCompat.Type.statusBars());", BARS)
        self.assertIn("if (fullscreen) bars.hide(WindowInsetsCompat.Type.navigationBars());", BARS)
        self.assertIn("else bars.show(WindowInsetsCompat.Type.navigationBars());", BARS)


    def test_pdf_content_scheme_is_case_insensitive_for_renderer(self):
        self.assertIn('"content".equalsIgnoreCase(uri.getScheme())?uri.toString():documentId', ACTIVITY)
        self.assertNotIn('"content".equals(uri.getScheme())?uri.toString():documentId', ACTIVITY)


if __name__ == "__main__":
    unittest.main()
