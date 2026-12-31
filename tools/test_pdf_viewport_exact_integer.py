import pathlib
import unittest

ROOT = pathlib.Path(__file__).resolve().parents[1]
VIEWPORT = (ROOT / "app/src/main/java/com/study/pwjarvis/PdfViewport.java").read_text()


def method(source, signature):
    start = source.index(signature)
    brace = source.index("{", start)
    depth = 0
    for index in range(brace, len(source)):
        if source[index] == "{":
            depth += 1
        elif source[index] == "}":
            depth -= 1
            if depth == 0:
                return source[brace + 1:index]
    raise AssertionError("Unclosed method: " + signature)


class PdfViewportExactIntegerTests(unittest.TestCase):
    def test_integer_conversion_uses_exact_decimal_representation(self):
        body = method(VIEWPORT, "private static int exactInt(")
        self.assertIn("new java.math.BigDecimal(token).intValueExact()", body)
        self.assertIn('findTopLevelNumber(json,"page")', VIEWPORT)
        self.assertIn('findTopLevelNumber(json,"rotation")', VIEWPORT)
        self.assertNotIn("Pattern.compile(property)", body)
        self.assertIn("Duplicate integer field", (ROOT / "app/src/main/java/com/study/pwjarvis/PdfJsonNumberToken.java").read_text())
        self.assertNotIn("doubleValue()", body)

    def test_token_scanner_tracks_json_structure_and_bounds_input(self):
        scanner = (ROOT / "app/src/main/java/com/study/pwjarvis/PdfJsonNumberToken.java").read_text()
        viewport = method(VIEWPORT, "static Bundle load(")
        self.assertIn("stringEnd(json, pos)", scanner)
        self.assertIn("valueEnd(json, pos)", scanner)
        self.assertIn("ArrayDeque<Character>", scanner)
        self.assertIn("field.equals(key)", scanner)
        self.assertIn("MAX_JSON_LENGTH = 4096", scanner)
        self.assertIn("MAX_CONTAINER_DEPTH = 64", scanner)
        self.assertLess(viewport.index("findTopLevelNumber"), viewport.index("new JSONObject(json)"))

    def test_fraction_and_out_of_range_values_are_rejected(self):
        body = method(VIEWPORT, "private static int exactInt(")
        self.assertIn("NumberFormatException | ArithmeticException", body)
        self.assertIn("Expected exact integer", body)

    def test_only_json_numbers_are_accepted(self):
        body = method(VIEWPORT, "private static int exactInt(")
        self.assertIn("raw instanceof Number", body)
        self.assertLess(body.index("raw instanceof Number"), body.index("new java.math.BigDecimal(token)"))
        self.assertIn('exactInt(value,pageToken,"page")', VIEWPORT)
        self.assertIn('exactInt(value,rotationToken,"rotation")', VIEWPORT)


    def test_escaped_duplicate_top_level_keys_are_compared_after_json_decoding(self):
        scanner = (ROOT / "app/src/main/java/com/study/pwjarvis/PdfJsonNumberToken.java").read_text()
        key_decode = 'new JSONTokener(json.substring(pos, keyEnd)).nextValue()'
        duplicate_guard = 'if (seen) throw new IllegalArgumentException("Duplicate integer field: " + field);'
        self.assertIn(key_decode, scanner)
        self.assertIn("String key = (String) decoded;", scanner)
        self.assertIn("field.equals(key)", scanner)
        self.assertIn(duplicate_guard, scanner)
        self.assertLess(scanner.index(key_decode), scanner.index("field.equals(key)"))
        self.assertLess(scanner.index("field.equals(key)"), scanner.index(duplicate_guard))


if __name__ == "__main__":
    unittest.main()
