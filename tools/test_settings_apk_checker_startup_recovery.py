"""Regression checks for APK-checker worker startup failures from Settings."""
from pathlib import Path
import unittest

SOURCE = (Path(__file__).resolve().parents[1] /
          "app/src/main/java/com/study/pwjarvis/TweakUpdate.java").read_text(encoding="utf-8")


class SettingsApkCheckerStartupRecovery(unittest.TestCase):
    def test_worker_is_created_before_guarded_start(self):
        inspect = SOURCE.split("static void inspect", 1)[1].split(
            "static String compare", 1
        )[0]
        self.assertIn('Thread checker = new Thread(()->{', inspect)
        self.assertIn('checker.start();', inspect)
        self.assertLess(inspect.index('Thread checker = new Thread'), inspect.index('checker.start();'))

    def test_worker_start_runtime_failure_is_recovered(self):
        inspect = SOURCE.split("static void inspect", 1)[1].split(
            "static String compare", 1
        )[0]
        start = inspect.index('checker.start();')
        recovery = inspect.index('catch (RuntimeException startFailure)', start)
        self.assertLess(start, recovery)
        handler = inspect[recovery:]
        self.assertIn('Log.w("TweakUpdate", "Could not start APK inspection"', handler)
        self.assertIn('Could not start APK check. Please try again.', handler)

    def test_notification_failure_does_not_escape_recovery(self):
        inspect = SOURCE.split("static void inspect", 1)[1].split(
            "static String compare", 1
        )[0]
        self.assertIn('catch (RuntimeException notificationFailure)', inspect)
        self.assertIn('Log.w("TweakUpdate", "Could not display APK inspection error"', inspect)

    def test_existing_package_and_certificate_comparison_is_preserved(self):
        compare = SOURCE.split("static String compare", 1)[1]
        self.assertIn('Different package.', compare)
        self.assertIn('Different signing certificate.', compare)
        self.assertIn('Older build.', compare)
        self.assertIn('Same build number.', compare)


if __name__ == "__main__":
    unittest.main()
