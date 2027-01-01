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
        self.assertEqual(report.category("lib/arm64-v8a/metadata.txt"), "Other")
        self.assertEqual(report.category("lib/arm64-v8a/.so"), "Other")
        self.assertEqual(report.category("lib/not-a-real-abi/libfake.so"), "Other")
        self.assertEqual(report.category("lib/riscv64/libfuture.so"), "Native libraries")
        self.assertEqual(report.category("lib/arm64-v8a/nested/libextra.so"), "Other")
        self.assertEqual(report.category("assets/model.tflite"), "Assets")
        self.assertEqual(report.category("res/drawable/icon.png"), "Resources")
        self.assertEqual(report.category("classes.dex"), "DEX bytecode")
        self.assertEqual(report.category("classes2.dex"), "DEX bytecode")
        self.assertEqual(report.category("classes10.dex"), "DEX bytecode")
        self.assertEqual(report.category("classes1.dex"), "Other")
        self.assertEqual(report.category("classes0.dex"), "Other")
        self.assertEqual(report.category("classes01.dex"), "Other")
        self.assertEqual(report.category("classes02.dex"), "Other")
        self.assertEqual(report.category("classes².dex"), "Other")
        self.assertEqual(report.category("classesabc.dex"), "Other")
        self.assertEqual(report.category("nested/classes2.dex"), "Other")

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

    def test_native_abi_breakdown_and_report(self):
        with tempfile.TemporaryDirectory() as directory:
            apk = Path(directory) / "multi-abi.apk"
            with zipfile.ZipFile(apk, "w", compression=zipfile.ZIP_DEFLATED) as archive:
                archive.writestr("lib/arm64-v8a/libopencv.so", b"a" * 200)
                archive.writestr("lib/x86_64/libopencv.so", b"x" * 120)
                archive.writestr("lib/arm64-v8a/metadata.txt", b"not a library")
                archive.writestr("lib/arm64-v8a/.so", b"empty basename")
                archive.writestr("lib/not-a-real-abi/libfake.so", b"unsupported ABI")
                archive.writestr("lib/riscv64/libfuture.so", b"riscv64")
                archive.writestr("lib/x86_64/nested/libextra.so", b"nested")
                archive.writestr("assets/lib/not-a-native-library.so", b"ignored")
            breakdown = report.native_abi_breakdown(apk)
            with zipfile.ZipFile(apk) as archive:
                expected = {}
                for item in archive.infolist():
                    if not report.is_native_library_entry(item.filename):
                        continue
                    abi = item.filename.split("/")[1]
                    values = expected.setdefault(abi, [0, 0, 0])
                    values[0] += item.compress_size
                    values[1] += item.file_size
                    values[2] += 1
            self.assertEqual(breakdown, expected)
            self.assertEqual(set(breakdown), {"arm64-v8a", "riscv64", "x86_64"})
            self.assertEqual(breakdown["arm64-v8a"][2], 1)
            self.assertEqual(breakdown["riscv64"][2], 1)
            with zipfile.ZipFile(apk) as archive:
                native_entries = [
                    item for item in archive.infolist()
                    if report.is_native_library_entry(item.filename)
                ]
            self.assertEqual(
                sum(values[0] for values in breakdown.values()),
                sum(item.compress_size for item in native_entries),
            )
            self.assertEqual(
                sum(values[1] for values in breakdown.values()),
                sum(item.file_size for item in native_entries),
            )
            output = report.render(apk)
            self.assertIn("Native library footprint by ABI", output)
            self.assertIn("arm64-v8a", output)
            self.assertIn("x86_64", output)

    def test_missing_apk_fails(self):
        with self.assertRaises(FileNotFoundError):
            report.analyze(Path("/missing/tweak.apk"))


if __name__ == "__main__":
    unittest.main()
