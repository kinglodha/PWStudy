"""Regression contract: optional SAF size metadata may be unsupported.

A real Android provider test is still required.
"""
from pathlib import Path

source = (Path(__file__).resolve().parents[1] / "app/src/main/java/com/study/pwjarvis/FileManagerActivity.java").read_text(encoding="utf-8")
copy = source.split("private void copyToDestination(", 1)[1].split("private void editName(", 1)[0]
metadata = copy.split("// Some SAF providers acknowledge writes", 1)[1].split("// Stream close may complete", 1)[0]
mismatch = 'throw new IOException("Destination size differs after copy")'
assert mismatch in metadata
assert "catch (RuntimeException unavailable)" in metadata
assert "Destination size metadata unavailable" in metadata
assert metadata.index(mismatch) < metadata.index("catch (RuntimeException unavailable)")
assert "transferComplete = false" not in metadata
print("SAF optional destination metadata contract passed")
