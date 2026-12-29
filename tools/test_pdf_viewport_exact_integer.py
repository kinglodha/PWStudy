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
        self.assertIn("new java.math.BigDecimal(raw.toString()).intValueExact()", body)
        self.assertNotIn("doubleValue()", body)

    def test_fraction_and_out_of_range_values_are_rejected(self):
        body = method(VIEWPORT, "private static int exactInt(")
        self.assertIn("NumberFormatException | ArithmeticException", body)
        self.assertIn("Expected exact integer", body)

    def test_only_json_numbers_are_accepted(self):
        body = method(VIEWPORT, "private static int exactInt(")
        self.assertIn("raw instanceof Number", body)
        self.assertLess(body.index("raw instanceof Number"), body.index("raw.toString()"))


if __name__ == "__main__":
    unittest.main()
