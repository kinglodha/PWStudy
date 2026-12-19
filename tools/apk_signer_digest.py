"""Read the unique signing certificate from a verified apksigner report."""
import re
import sys


def signer_digest(report):
    counts = [line for line in report.splitlines() if line.startswith("Number of signers:")]
    if counts != ["Number of signers: 1"]:
        raise ValueError("Expected exactly one APK signer")
    digests = set()
    for line in report.splitlines():
        if "certificate SHA-256 digest:" not in line:
            continue
        match = re.fullmatch(
            r"(?:Signer #1|V[1-4](?:\.\d+)? Signer(?: #1)?:) certificate SHA-256 digest: ([0-9a-fA-F]{64})",
            line,
        )
        if not match:
            raise ValueError("Unrecognized APK certificate output")
        digests.add(match[1].lower())
    if len(digests) != 1:
        raise ValueError("Missing or conflicting APK signing certificates")
    return digests.pop()


if __name__ == "__main__":
    try:
        print(signer_digest(sys.stdin.read()))
    except ValueError as exc:
        sys.exit(str(exc))
