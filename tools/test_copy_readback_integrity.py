"""Source contract checks for SAF readback integrity (not Android device tests)."""
from pathlib import Path

SOURCE = Path(__file__).resolve().parents[1] / "app/src/main/java/com/study/pwjarvis/FileManagerActivity.java"
text = SOURCE.read_text(encoding="utf-8")
copy = text.split("private void copyToDestination(", 1)[1].split("private void ", 1)[0]
assert 'MessageDigest.getInstance("SHA-256")' in copy
assert "writtenDigest.update(buffer, 0, count)" in copy
assert "persistedDigest.update(verifyBuffer, 0, read)" in copy
assert "MessageDigest.isEqual(writtenDigest.digest(), persistedDigest.digest())" in copy
assert "verifiedBytes != copiedBytes" in copy
assert copy.index("output.flush()") < copy.index("openInputStream(destination)")
assert "Destination content differs after copy" in copy
assert "copy not content-verified" in copy
assert "Destination readback unsupported" in copy
assert "CANCEL_COPY.get() || Thread.currentThread().isInterrupted()" in copy
print("SAF copy readback source contract passed")
