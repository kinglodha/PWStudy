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


if __name__ == "__main__":
    unittest.main()
