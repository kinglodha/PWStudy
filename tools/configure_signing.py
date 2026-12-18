"""Run once on the owner's trusted machine with Python 3, JDK 17+ and authenticated gh."""
import argparse
import base64
import getpass
import hashlib
import os
from pathlib import Path
import subprocess

REPO = "kinglodha/PWStudy"
KEYS = {"TWEAK_KEYSTORE_BASE64", "TWEAK_KEYSTORE_PASSWORD", "TWEAK_KEY_ALIAS", "TWEAK_KEY_PASSWORD"}
PIN = "TWEAK_SIGNING_CERT_SHA256"

def gh(*args, data=None):
    return subprocess.run(["gh", *args, "--repo", REPO], check=True, input=data, stdout=subprocess.PIPE).stdout.decode().strip()

def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("keystore", type=Path, help="Private keystore outside the Git checkout")
    parser.add_argument("--alias", default="tweak")
    parser.add_argument("--create", action="store_true", help="Only for a first release without an existing signing identity")
    args = parser.parse_args()
    path = args.keystore.expanduser().resolve()
    if path == Path.cwd() or Path(__file__).resolve().parents[1] in path.parents:
        raise SystemExit("Use a private folder outside this project.")
    existing = set(gh("secret", "list", "--json", "name", "--jq", ".[].name").splitlines())
    variables = set(gh("variable", "list", "--json", "name", "--jq", ".[].name").splitlines())
    if PIN in variables or existing & KEYS:
        raise SystemExit("Existing or partial signing setup detected. Inspect it in GitHub Settings before proceeding. No keys changed.")
    if args.create and path.exists():
        raise SystemExit("That file already exists. Reuse it without --create.")
    if not args.create and not path.is_file():
        raise SystemExit("Original keystore required. Use --create only for a new identity.")
    password = getpass.getpass("Keystore password (never send in chat): ")
    if not password or '\n' in password or password != password.strip():
        raise SystemExit("Use a nonempty password without leading or trailing spaces.")
    env = dict(os.environ, STORE_PASS=password)
    if args.create:
        if len(password) < 16 or password != getpass.getpass("Repeat (minimum 16 characters): "):
            raise SystemExit("Password mismatch or too short.")
        os.umask(0o077)
        path.parent.mkdir(parents=True, exist_ok=True)
        subprocess.run(["keytool", "-genkeypair", "-keystore", str(path), "-storetype", "PKCS12",
                        "-storepass:env", "STORE_PASS", "-alias", args.alias, "-keyalg", "RSA",
                        "-keysize", "3072", "-validity", "15000", "-dname", "CN=TWEAK"], env=env, check=True)
        keypass = password
    else:
        keypass = getpass.getpass("Key password (Enter if same): ") or password
    cert = subprocess.check_output(["keytool", "-exportcert", "-keystore", str(path),
                                    "-storepass:env", "STORE_PASS", "-alias", args.alias], env=env)
    fingerprint = hashlib.sha256(cert).hexdigest()
    contents = base64.b64encode(path.read_bytes())
    if len(contents) > 48 * 1024:
        raise SystemExit("Keystore exceeds GitHub's secret size limit.")
    print("Signing certificate SHA-256", fingerprint)
    print("Keep the keystore and passwords in separate private backups. Review repository workflows first.")
    if input("Upload four private secrets and the public fingerprint to " + REPO + "? Type YES: ") != "YES":
        raise SystemExit("No GitHub settings changed.")
    for name, value in [("TWEAK_KEY_ALIAS", args.alias.encode()), ("TWEAK_KEY_PASSWORD", keypass.encode()),
                        ("TWEAK_KEYSTORE_PASSWORD", password.encode()), ("TWEAK_KEYSTORE_BASE64", contents)]:
        gh("secret", "set", name, data=value)
    gh("variable", "set", PIN, "--body", fingerprint)
    print("Signing configured. Select Actions > Build Android APK > Run workflow on main.")

if __name__ == "__main__":
    main()
