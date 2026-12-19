"""Exercise the APK staging script without an SDK or any real signing material."""
import hashlib
import os
from pathlib import Path
import subprocess
import tempfile
import unittest


STAGE = Path(__file__).with_name("stage_device_apk.sh").resolve()


class DeviceApkTest(unittest.TestCase):
    def stage(self, *, package="com.study.tweek.dev", version=100679, label="Tweak Dev",
              signed=True, changed=False):
        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp)
            sdk = root / "build-tools" / "35.0.0"
            sdk.mkdir(parents=True)
            signer = sdk / "apksigner"
            signer.write_text('#!/bin/sh\n[ "$1" = verify ] && [ "$SIGNATURE" = valid ] || exit 1\n'
                              'echo "Number of signers: 1"\n'
                              'echo "V2 Signer: certificate SHA-256 digest: ' + 'a' * 64 + '"\n')
            aapt = sdk / "aapt"
            aapt.write_text('#!/bin/sh\n[ "$1 $2" = "dump badging" ] || exit 1\necho "$BADGING"\n')
            for tool in (signer, aapt):
                tool.chmod(0o700)
            apk = root / "app-debug.apk"
            apk.write_bytes(b"fixture")
            digest = hashlib.sha256(apk.read_bytes()).hexdigest()
            if changed:
                apk.write_bytes(b"replaced")
            env = dict(os.environ, ANDROID_HOME=temp, GITHUB_RUN_NUMBER="679",
                       SIGNATURE="valid" if signed else "invalid",
                       BADGING=f"package: name='{package}' versionCode='{version}'\n"
                               f"application-label:'{label}'")
            result = subprocess.run(["bash", STAGE, apk, digest], cwd=temp, env=env,
                                    capture_output=True, text=True)
            files = {f.name: f.read_bytes() for f in (root / "build").rglob("*.apk")}
            return result.returncode, files

    def test_exact_apk_staged(self):
        self.assertEqual(self.stage(), (0, {"TWEAK-Dev-679.apk": b"fixture"}))

    def test_never_stage_other_packages_or_unverified_bytes(self):
        for inputs in ({"package": "com.study.tweek"}, {"package": "com.study.tweek.preview"},
                       {"package": "com.study.tweek.dev.test"}, {"package": "com.study.pwjarvis"},
                       {"version": 100678}, {"label": "Tweak"}, {"changed": True}, {"signed": False}):
            with self.subTest(**inputs):
                code, files = self.stage(**inputs)
                self.assertNotEqual(code, 0)
                self.assertEqual(files, {})
