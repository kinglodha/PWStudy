#!/usr/bin/env python3
"""Regression contracts for safe persistence of PDF viewport state."""
from pathlib import Path
import unittest

ROOT = Path(__file__).resolve().parents[1]
SOURCE = (ROOT / "app/src/main/java/com/study/pwjarvis/PdfViewport.java").read_text(
    encoding="utf-8"
)


class PdfViewportValidationTests(unittest.TestCase):
    def test_save_rejects_invalid_identity_bundle_and_page(self):
        save = SOURCE.split("static void save(", 1)[1].split(
            "static Bundle load(", 1
        )[0]
        self.assertIn('id==null || id.isEmpty() || page<0 || b==null', save)
        self.assertIn('!b.containsKey("pdf_center_x")', save)

    def test_save_requires_every_viewport_field_before_persisting(self):
        save = SOURCE.split("static void save(", 1)[1].split(
            "static Bundle load(", 1
        )[0]
        write = save.index("prefs(c).edit().putString")
        for key in (
            "pdf_viewport_zoom", "pdf_center_x", "pdf_center_y",
            "pdf_rotation", "pdf_fit_width",
        ):
            guard = f'!b.containsKey("{key}")'
            self.assertIn(guard, save)
            self.assertLess(save.index(guard), write)

    def test_save_validates_all_persisted_values_before_writing(self):
        save = SOURCE.split("static void save(", 1)[1].split(
            "static Bundle load(", 1
        )[0]
        write = save.index("prefs(c).edit().putString")
        for guard in (
            "validZoom(zoom)", "validUnit(x)", "validUnit(y)",
            "rotation<0", "rotation>=360", "rotation%90!=0",
        ):
            self.assertIn(guard, save)
            self.assertLess(save.index(guard), write)

    def test_zoom_and_normalized_coordinates_reject_non_finite_values(self):
        self.assertIn("value>=.5f && value<=64f", SOURCE)
        self.assertIn("value>=0f && value<=1f", SOURCE)
        self.assertIn("!Float.isNaN(value) && !Float.isInfinite(value)", SOURCE)

    def test_load_uses_the_same_validation_as_save(self):
        load = SOURCE.split("static Bundle load(", 1)[1].split(
            "static void move(", 1
        )[0]
        self.assertIn("validZoom(zoom)", load)
        self.assertIn("validUnit(x)", load)
        self.assertIn("validUnit(y)", load)
        self.assertIn("rotation%90!=0", load)

    def test_invalid_state_does_not_replace_last_known_good_viewport(self):
        save = SOURCE.split("static void save(", 1)[1].split(
            "static Bundle load(", 1
        )[0]
        self.assertLess(save.index("if(!validZoom"), save.index("prefs(c).edit().putString"))
        self.assertIn("Keep the last known-good viewport", save)

    def test_activity_restore_rejects_incomplete_or_out_of_range_viewport(self):
        activity = (ROOT / "app/src/main/java/com/study/pwjarvis/PdfActivity.java").read_text(
            encoding="utf-8"
        )
        restore = activity.split("if (state != null", 1)[1].split(
            "minimalReader=", 1
        )[0]
        for key in (
            "pdf_viewport_zoom", "pdf_center_x", "pdf_center_y",
            "pdf_rotation", "pdf_fit_width",
        ):
            self.assertIn(f'state.containsKey("{key}")', restore)
        for guard in (
            "candidateZoom >= 0.5f && candidateZoom <= 64f",
            "candidateX >= 0f && candidateX <= 1f",
            "candidateY >= 0f && candidateY <= 1f",
            "candidateRotation % 90 == 0",
            "if (validViewport)",
        ):
            self.assertIn(guard, restore)

    def test_activity_restore_handles_wrong_bundle_value_types_without_crashing(self):
        activity = (ROOT / "app/src/main/java/com/study/pwjarvis/PdfActivity.java").read_text(
            encoding="utf-8"
        )
        restore = activity.split("if (state != null", 1)[1].split(
            "minimalReader=", 1
        )[0]
        self.assertLess(restore.index("try {"), restore.index('state.getFloat("pdf_viewport_zoom"'))
        self.assertIn("catch (RuntimeException malformedViewportState)", restore)
        self.assertIn("boolean candidateFitWidth = state.getBoolean", restore)
        self.assertLess(restore.index("candidateFitWidth = state.getBoolean"),
                        restore.index("rotation = candidateRotation"))
        self.assertIn("fitWidth = savedFitSetting", restore)


if __name__ == "__main__":
    unittest.main()
