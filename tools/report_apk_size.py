#!/usr/bin/env python3
"""Report APK ZIP payload sizes without extracting or modifying the APK."""
from __future__ import annotations

import argparse
from collections import defaultdict
from pathlib import Path
import sys
import zipfile


def is_native_library_entry(name: str) -> bool:
    """Match Android's lib/<abi>/<non-empty shared-object>.so APK entry layout."""
    parts = name.split("/")
    return (
        len(parts) == 3
        and parts[0] == "lib"
        and parts[1] in ANDROID_ABIS
        and parts[2].endswith(".so")
        and len(parts[2]) > len(".so")
    )


ANDROID_ABIS = frozenset({"armeabi-v7a", "arm64-v8a", "riscv64", "x86", "x86_64"})


def is_dex_entry(name: str) -> bool:
    """Accept only root-level Android DEX names: classes.dex, classes2.dex, etc."""
    if name == "classes.dex":
        return True
    if not name.startswith("classes") or not name.endswith(".dex"):
        return False
    suffix = name[len("classes"):-len(".dex")]
    return (
        bool(suffix)
        and suffix.isascii()
        and suffix.isdecimal()
        and suffix[0] != "0"
        and suffix != "1"
    )


def category(name: str) -> str:
    if is_native_library_entry(name):
        return "Native libraries"
    if name.startswith("assets/"):
        return "Assets"
    if name.startswith("res/"):
        return "Resources"
    if name == "resources.arsc":
        return "Resource table"
    if is_dex_entry(name):
        return "DEX bytecode"
    if name.startswith("META-INF/"):
        return "Metadata"
    return "Other"


def native_abi_breakdown(path: Path) -> dict[str, list[int]]:
    """Return compressed bytes, uncompressed bytes, and file count per native ABI."""
    totals: dict[str, list[int]] = defaultdict(lambda: [0, 0, 0])
    with zipfile.ZipFile(path) as apk:
        for item in apk.infolist():
            if not is_native_library_entry(item.filename):
                continue
            abi = item.filename.split("/")[1]
            totals[abi][0] += item.compress_size
            totals[abi][1] += item.file_size
            totals[abi][2] += 1
    return dict(totals)


def analyze(path: Path) -> tuple[int, int, dict[str, list[int]], list[tuple[int, int, str]]]:
    if not path.is_file():
        raise FileNotFoundError(f"APK not found: {path}")
    totals: dict[str, list[int]] = defaultdict(lambda: [0, 0, 0])
    largest: list[tuple[int, int, str]] = []
    with zipfile.ZipFile(path) as apk:
        for item in apk.infolist():
            if item.is_dir():
                continue
            group = category(item.filename)
            totals[group][0] += item.compress_size
            totals[group][1] += item.file_size
            totals[group][2] += 1
            largest.append((item.compress_size, item.file_size, item.filename))
        bad = apk.testzip()
        if bad:
            raise zipfile.BadZipFile(f"Corrupt APK entry: {bad}")
    return path.stat().st_size, sum(v[1] for v in totals.values()), dict(totals), sorted(largest, reverse=True)[:20]


def render(path: Path) -> str:
    archive_bytes, payload_bytes, totals, largest = analyze(path)
    lines = [
        f"### APK payload breakdown: `{path.name}`",
        "",
        f"- APK archive size: **{archive_bytes:,} bytes**",
        f"- Total uncompressed file payload: **{payload_bytes:,} bytes**",
        "- Categories are grouped by ZIP entry path; sizes are uncompressed unless labelled compressed.",
        "",
        "| Category | Files | Compressed bytes | Uncompressed bytes |",
        "|---|---:|---:|---:|",
    ]
    for name, (compressed, uncompressed, count) in sorted(totals.items(), key=lambda row: row[1][0], reverse=True):
        lines.append(f"| {name} | {count} | {compressed:,} | {uncompressed:,} |")
    abi_totals = native_abi_breakdown(path)
    if abi_totals:
        lines.extend(["", "#### Native library footprint by ABI", "", "| ABI | Files | Compressed bytes | Uncompressed bytes |", "|---|---:|---:|---:|"])
        for abi, (compressed, uncompressed, count) in sorted(abi_totals.items(), key=lambda row: row[1][0], reverse=True):
            lines.append(f"| `{abi}` | {count} | {compressed:,} | {uncompressed:,} |")
    lines.extend(["", "#### Largest compressed entries", "", "| Entry | Compressed bytes | Uncompressed bytes |", "|---|---:|---:|"])
    for compressed, uncompressed, name in largest:
        safe_name = name.replace("|", "\\|")
        lines.append(f"| `{safe_name}` | {compressed:,} | {uncompressed:,} |")
    return "\n".join(lines) + "\n"


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("apk", type=Path)
    args = parser.parse_args()
    try:
        report = render(args.apk)
    except (OSError, zipfile.BadZipFile) as error:
        print(f"APK analysis failed: {error}", file=sys.stderr)
        return 2
    print(report, end="")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
