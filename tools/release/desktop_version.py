#!/usr/bin/env python3
"""Single-source desktop package version helpers (plan 036).

Reads desktopApp/version.txt — the same file Gradle uses for packageVersion and
DesktopVersion.kt generation.
"""

from __future__ import annotations

from pathlib import Path

DEFAULT_VERSION_FILE = Path("desktopApp/version.txt")


def read_desktop_package_version(version_file: Path | str = DEFAULT_VERSION_FILE) -> str:
    path = Path(version_file)
    if not path.is_file():
        raise SystemExit(f"desktop version file not found: {path}")
    version = path.read_text(encoding="utf-8").strip()
    if not version or any(ch.isspace() for ch in version):
        raise SystemExit(f"invalid desktop version in {path}: {version!r}")
    return version


def expected_desktop_tag(version: str) -> str:
    return f"desktop-v{version}"


def verify_desktop_tag(tag: str, version_file: Path | str = DEFAULT_VERSION_FILE) -> str:
    version = read_desktop_package_version(version_file)
    expected = expected_desktop_tag(version)
    if tag != expected:
        raise SystemExit(
            f"Release tag {tag!r} does not match desktop package version {version!r} "
            f"(expected {expected!r})"
        )
    return version
