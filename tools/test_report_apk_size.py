import importlib.util
from pathlib import Path
import tempfile
import unittest
import zipfile

MODULE = Path(__file__).with_name("report_apk_size.py")
spec = importlib.util.spec_from_file_location("report_apk_size", MODULE)
report = importlib.util.module_from_spec(spec)
spec.loader.exec_module(report)


class ApkSizeReportTests(unittest.TestCase):
    def test_categories_include_native_assets_resources_and_dex(self):
        self.assertEqual(report.category("lib/arm64-v8a/libopencv.so"), "Native libraries")
        self.assertEqual(report.category("assets/model.tflite"), "Assets")
        self.assertEqual(report.category("res/drawable/icon.png"), "Resources")
        self.assertEqual(report.category("classes2.dex"), "DEX bytecode")

    def test_report_lists_payload_categories_and_largest_entries(self):
        with tempfile.TemporaryDirectory() as directory:
            apk = Path(directory) / "sample.apk"
            with zipfile.ZipFile(apk, "w", compression=zipfile.ZIP_DEFLATED) as archive:
                archive.writestr("lib/arm64-v8a/libsample.so", b"native" * 100)
                archive.writestr("assets/model.bin", b"model" * 80)
                archive.writestr("classes.dex", b"dex" * 30)
            output = report.render(apk)
            self.assertIn("APK archive size", output)
            self.assertIn("Native libraries", output)
            self.assertIn("Assets", output)
            self.assertIn("DEX bytecode", output)
            self.assertIn("lib/arm64-v8a/libsample.so", output)

    def test_missing_apk_fails(self):
        with self.assertRaises(FileNotFoundError):
            report.analyze(Path("/missing/tweak.apk"))


if __name__ == "__main__":
    unittest.main()
