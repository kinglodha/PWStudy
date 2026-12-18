"""Regression contract: optional SAF size metadata may be unsupported.

A real Android provider test is still required.
"""
from pathlib import Path

source = (Path(__file__).resolve().parents[1] / "app/src/main/java/com/study/pwjarvis/FileManagerActivity.java").read_text(encoding="utf-8")
copy = source.split("private void copyToDestination(", 1)[1].split("private void editName(", 1)[0]
metadata = copy.split("// Some SAF providers acknowledge writes", 1)[1].split("transferComplete = false;", 1)[0]
assert 'throw new IOException("Destination size differs after copy")' in metadata
assert "catch (SecurityException | UnsupportedOperationException unavailable)" in metadata
assert "Destination size metadata unavailable" in metadata
assert "catch (IOException" not in metadata.split("catch (SecurityException | UnsupportedOperationException unavailable)", 1)[0]
print("SAF optional destination metadata contract passed")
