"""Regression source contract: never label unreadable SAF copies as verified.

These are static checks, not an Android provider/device test.
"""
from pathlib import Path

source = (Path(__file__).resolve().parents[1]
          / "app/src/main/java/com/study/pwjarvis/FileManagerActivity.java").read_text()
copy = source.split("private void copyToDestination(", 1)[1].split("private void editName(", 1)[0]

assert "boolean contentVerified = false;" in copy
assert "contentVerified = true;" in copy
assert copy.index("MessageDigest.isEqual(writtenDigest.digest(), persistedDigest.digest())") < copy.index("contentVerified = true;")
assert "final boolean verified = contentVerified;" in copy
assert 'verified ? "Copy saved and SHA-256 verified"' in copy
assert '"Copy saved; destination could not be content-verified"' in copy
assert 'catch (IOException | RuntimeException unavailable)' in copy
assert 'Destination readback unavailable; copy not content-verified' in copy
assert "if (!success)" in copy
print("SAF copy verification status source contract passed")
