"""Regression: providers rejecting optional readback must not fail a completed Copy.

Source contract only; physical SAF provider testing is still required.
"""
from pathlib import Path

source = (Path(__file__).resolve().parents[1] / "app/src/main/java/com/study/pwjarvis/FileManagerActivity.java").read_text(encoding="utf-8")
copy = source.split("private void copyToDestination(", 1)[1].split("private void editName(", 1)[0]
assert "catch (IOException | RuntimeException unavailable)" in copy
assert "Destination readback unavailable; copy not content-verified" in copy
assert "Destination readback unsupported; copy not content-verified" in copy
assert "contentVerified = true;" in copy
assert "Copy saved; destination could not be content-verified" in copy
print("SAF unsupported readback source contract passed")
