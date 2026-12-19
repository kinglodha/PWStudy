"""Signing setup must never rotate a user's existing signing identity."""
import base64
import hashlib
import pathlib
import tempfile
import unittest
from unittest.mock import patch
import configure_signing as setup
from apk_signer_digest import signer_digest


class SignerReportTests(unittest.TestCase):
    def test_legacy_and_versioned_signers(self):
        for label in ("Signer #1", "V2 Signer:", "V3 Signer:", "V3.1 Signer:"):
            with self.subTest(label=label):
                report = (f"Number of signers: 1\n{label} certificate SHA-256 digest: {'A' * 64}\n"
                          f"{label} public key SHA-256 digest: {'b' * 64}\n")
                self.assertEqual(signer_digest(report), "a" * 64)

    def test_fail_closed_for_ambiguous_or_missing_identity(self):
        cert = f"Signer #1 certificate SHA-256 digest: {'a' * 64}\n"
        header = "Number of signers: 1\n"
        for report in (header, cert, header + cert[:-2], "Number of signers: 2\n" + cert,
                       header + cert + f"V3 Signer: certificate SHA-256 digest: {'b' * 64}\n",
                       header + cert.replace("certificate", "public key")):
            with self.subTest(report=report), self.assertRaises(ValueError):
                signer_digest(report)


class SigningTests(unittest.TestCase):
    def test_existing_configuration_blocks_setup(self):
        for secret, variable in [('TWEAK_KEY_ALIAS', ''), ('', setup.PIN)]:
            with patch.object(setup, 'gh', side_effect=[secret, variable]) as gh, \
                    patch('sys.argv', ['configure_signing.py', '/tmp/test-key', '--create']), \
                    patch.object(setup.getpass, 'getpass') as prompt:
                with self.assertRaises(SystemExit):
                    setup.main()
                prompt.assert_not_called()
                self.assertEqual(gh.call_count, 2)

    def test_original_file_never_overwritten(self):
        with tempfile.TemporaryDirectory() as folder:
            key = pathlib.Path(folder) / 'old.p12'
            key.write_bytes(b'original')
            with patch.object(setup, 'gh', return_value=''), \
                    patch('sys.argv', ['configure_signing.py', str(key), '--create']):
                with self.assertRaises(SystemExit):
                    setup.main()
            self.assertEqual(key.read_bytes(), b'original')

    def test_setup_prompts_and_passes_private_material_on_stdin(self):
        with tempfile.TemporaryDirectory() as folder:
            key = pathlib.Path(folder) / 'example.jks'
            key.write_bytes(b'example-only')
            for confirmation in ['no', 'YES']:
                with patch.object(setup, 'gh', return_value='') as gh, \
                        patch('sys.argv', ['configure_signing.py', str(key)]), \
                        patch('builtins.print'), patch('builtins.input', return_value=confirmation), \
                        patch.object(setup.getpass, 'getpass', side_effect=['synthetic-test', '']), \
                        patch.object(setup.subprocess, 'check_output', return_value=b'certificate'):
                    if confirmation != 'YES':
                        with self.assertRaises(SystemExit):
                            setup.main()
                        self.assertEqual(gh.call_count, 2)
                        continue
                    setup.main()
                    sent = {call.args[2]: call.kwargs['data'] for call in gh.call_args_list[2:-1]}
                    self.assertEqual(set(sent), setup.KEYS)
                    self.assertEqual(base64.b64decode(sent["TWEAK_KEYSTORE_BASE64"]), key.read_bytes())
                    self.assertEqual(sent["TWEAK_KEY_PASSWORD"], b'synthetic-test')
                    self.assertNotIn('synthetic-test', str([call.args for call in gh.call_args_list]))
                    self.assertEqual(gh.call_args.args[-1], hashlib.sha256(b'certificate').hexdigest())
