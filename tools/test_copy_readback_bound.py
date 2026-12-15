"""Source regression: destination readback cannot exceed bytes actually copied.

Static source contract; Android provider integration remains necessary.
"""
from pathlib import Path

source = (Path(__file__).resolve().parents[1] / "app/src/main/java/com/study/pwjarvis/FileManagerActivity.java").read_text(encoding="utf-8")
copy = source.split("private void copyToDestination(", 1)[1].split("private void editName(", 1)[0]
assert "if (read > copiedBytes - verifiedBytes)" in copy
assert 'throw new IOException("Destination readback exceeds copied byte count")' in copy
assert copy.index("if (read > copiedBytes - verifiedBytes)") < copy.index("verifiedBytes += read;")
assert "if (verifiedBytes != copiedBytes ||" in copy
assert "MessageDigest.isEqual(writtenDigest.digest(), persistedDigest.digest())" in copy
print("SAF destination readback bound source contract passed")
