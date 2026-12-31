"""Regression contract: optional SAF size metadata may be unsupported.

A real Android provider test is still required.
"""
from pathlib import Path


def catch_body(source: str, marker: str) -> str:
    """Return only the braced body belonging to the selected catch clause."""
    start = source.index(marker)
    opening = source.index("{", start)
    depth = 0
    for index in range(opening, len(source)):
        if source[index] == "{":
            depth += 1
        elif source[index] == "}":
            depth -= 1
            if depth == 0:
                return source[opening + 1:index]
    raise AssertionError(f"Unclosed catch body: {marker}")


source = (Path(__file__).resolve().parents[1] / "app/src/main/java/com/study/pwjarvis/FileManagerActivity.java").read_text(encoding="utf-8")
copy = source.split("private void copyToDestination(", 1)[1].split("private void editName(", 1)[0]
metadata = copy.split("// Some SAF providers acknowledge writes", 1)[1].split(
    "// Stream close may complete", 1
)[0]
mismatch = 'throw new IOException("Destination size differs after copy")'
assert mismatch in metadata
assert "Destination size metadata unavailable" in metadata
assert metadata.index(mismatch) < metadata.index("catch (RuntimeException unavailable)")

# Inspect the exact optional handler body, not the rest of the enclosing
# copy method. Real copy failures must still clear transferComplete.
optional_handler = catch_body(metadata, "catch (RuntimeException unavailable)")
assert "transferComplete = false" not in optional_handler
outer_failure_handler = catch_body(copy, "catch (IOException | RuntimeException error)")
assert "transferComplete = false" in outer_failure_handler
print("SAF optional destination metadata contract passed")
