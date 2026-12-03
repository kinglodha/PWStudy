"""Regression checks for the 120 named launcher/theme shades.

Run from repository root: python3 -m unittest discover -s tools -p 'test_named_colours.py'
"""
from pathlib import Path
import re
import unittest

PALETTE = Path(__file__).resolve().parents[1] / "app" / "named-colours.tsv"


class NamedColoursRegression(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.rows = [line.split("\t") for line in PALETTE.read_text(encoding="utf-8").splitlines()]

    def test_exactly_120_shades(self):
        self.assertEqual(120, len(self.rows))

    def test_valid_rgb_hex_and_nonempty_names(self):
        for index, row in enumerate(self.rows):
            with self.subTest(shade=index):
                self.assertEqual(2, len(row), "Expected HEX<TAB>NAME")
                self.assertRegex(row[0], r"^[0-9A-F]{6}$", "Gradle generator accepts uppercase RGB only")
                self.assertTrue(row[1].strip(), "Shade label must not be blank")
                self.assertEqual(row[1], row[1].strip(), "No leading/trailing label whitespace")

    def test_unique_names_and_colours(self):
        names = [row[1].strip().casefold() for row in self.rows]
        colours = [row[0].upper() for row in self.rows]
        self.assertEqual(len(names), len(set(names)), "Duplicate shade labels")
        self.assertEqual(len(colours), len(set(colours)), "Duplicate shade RGB values")

    def test_generated_android_resource_identifiers_are_unique(self):
        icons = ["tweak_colour_" + row[0].lower() for row in self.rows]
        aliases = ["com.study.pwjarvis.TweakColour" + row[0] for row in self.rows]
        self.assertEqual(120, len(set(icons)), "Duplicate drawable identifiers")
        self.assertEqual(120, len(set(aliases)), "Duplicate launcher aliases")


    def test_generator_wires_resources_and_manifest_for_every_variant(self):
        generator = (PALETTE.parent / "launcher-colours.gradle").read_text(encoding="utf-8")
        self.assertIn("variant.sources.res.addGeneratedSourceDirectory(task)", generator)
        self.assertIn("variant.sources.manifests.addGeneratedManifestFile(task)", generator)
        self.assertIn("shades.each { shade ->", generator)
        self.assertIn("out.'activity-alias'", generator)
        self.assertIn("'android:enabled':'false'", generator)
        self.assertIn("'android:targetActivity':prefix + 'MainActivity'", generator)
        self.assertIn("'android.intent.category.LAUNCHER'", generator)

    def test_generator_preserves_palette_order_for_names_colours_and_icons(self):
        generator = (PALETTE.parent / "launcher-colours.gradle").read_text(encoding="utf-8")
        for declaration in (
            "shades.each { out.item(it.label) }",
            "shades.each { out.item('0xFF' + it.hex) }",
            "shades.each { out.item('@drawable/' + it.icon) }",
        ):
            with self.subTest(declaration=declaration):
                self.assertIn(declaration, generator)

if __name__ == "__main__":
    unittest.main()
