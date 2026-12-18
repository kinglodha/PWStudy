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


    def test_advanced_palette_has_stable_unique_names_and_reverse_lookup(self):
        """Keep the separate in-app 24-by-5 colour wheel stable across releases."""
        source = (PALETTE.parent / "src/main/java/com/study/pwjarvis/AdvancedColours.java").read_text(encoding="utf-8")
        hue_block = re.search(r'HUE_NAMES\s*=\s*\{([^}]+)\}', source, re.S)
        ring_block = re.search(r'SHADE_NAMES\s*=\s*\{([^}]+)\}', source, re.S)
        self.assertIsNotNone(hue_block)
        self.assertIsNotNone(ring_block)
        hues = re.findall(r'"([^"]+)"', hue_block.group(1))
        rings = re.findall(r'"([^"]+)"', ring_block.group(1))
        self.assertEqual(24, len(hues))
        self.assertEqual(5, len(rings))
        labels = [ring + " " + hue for hue in hues for ring in rings]
        self.assertEqual(120, len(set(label.casefold() for label in labels)))
        self.assertIn('return sector * SHADE_RINGS + ring;', source)
        self.assertIn('checkPalettePosition(sector, ring);', source)
        self.assertIn('equalsIgnoreCase(name.trim())', source)

    def test_customization_exposes_named_shades_without_shortcuts(self):
        source = (PALETTE.parent / "src/main/java/com/study/pwjarvis/CustomizationActivity.java").read_text(encoding="utf-8")
        self.assertIn('action("120 named shades", this::showNamedShades)', source)
        self.assertIn('if (palette != null)', source)
        self.assertIn('setSingleChoiceItems(palette.names, selected', source)
        self.assertIn('int chosen = palette.colours[index];', source)
        for setter in ('setAccentColor', 'setTextColor', 'setHomeBackground'):
            self.assertIn('AppAppearance.' + setter + '(this, chosen)', source)
        self.assertNotIn('ShortcutManager', source)

    def test_named_shade_search_preserves_palette_indices(self):
        source = (PALETTE.parent / "src/main/java/com/study/pwjarvis/CustomizationActivity.java").read_text(encoding="utf-8")
        self.assertIn('action("Search named shades", this::searchNamedShades)', source)
        self.assertIn('private void showMatchingShades(String search)', source)
        self.assertIn('matches.add(i);', source)
        self.assertIn('palette.colours[matches.get(choice)]', source)
        self.assertIn('java.util.Locale.ROOT', source)
        self.assertIn('if (matches.isEmpty())', source)
        self.assertIn('AppAppearance.setHomeBackground(this, colour)', source)

    def test_search_supports_rgb_hex_without_losing_palette_index(self):
        source = (PALETTE.parent / "src/main/java/com/study/pwjarvis/CustomizationActivity.java").read_text(encoding="utf-8")
        self.assertIn('needle.startsWith("#")', source)
        self.assertIn('palette.colours[i] & 0x00FFFFFF', source)
        self.assertIn('rgb.equals(needle)', source)
        self.assertIn('matches.add(i);', source)
        self.assertIn('palette.colours[matches.get(choice)]', source)
        self.assertIn('rgb.toUpperCase(java.util.Locale.ROOT)', source)
        # Every generated RGB value must have an unambiguous six-digit lookup.
        codes = [row[0].lower() for row in self.rows]
        self.assertEqual(120, len(set(codes)))
        self.assertTrue(all(len(code) == 6 for code in codes))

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
