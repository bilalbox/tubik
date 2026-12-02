#!/usr/bin/env python3
"""Write desktop-update.json for a Tubik Desktop release (plan 036 / ADR-0006)."""

from __future__ import annotations

import argparse
import hashlib
import json
import re
from pathlib import Path


PACKAGE_VERSION_RE = re.compile(
    r'packageVersion\s*=\s*"(?P<version>[^"]+)"',
)


def parse_desktop_package_version(gradle_text: str) -> str:
    match = PACKAGE_VERSION_RE.search(gradle_text)
    if not match:
        raise SystemExit("packageVersion not found in desktopApp/build.gradle.kts")
    return match.group("version")


def sha256_file(path: Path) -> str:
    digest = hashlib.sha256()
    with path.open("rb") as handle:
        for chunk in iter(lambda: handle.read(1024 * 1024), b""):
            digest.update(chunk)
    return digest.hexdigest()


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--tag", required=True, help="Git tag, e.g. desktop-v0.1.0")
    parser.add_argument(
        "--gradle",
        type=Path,
        default=Path("desktopApp/build.gradle.kts"),
        help="desktopApp Gradle file with packageVersion",
    )
    parser.add_argument(
        "--artifact",
        action="append",
        nargs=3,
        metavar=("OS", "URL", "PATH"),
        required=True,
        help="Repeatable: os key, download URL, local file for sha256",
    )
    parser.add_argument(
        "--out",
        type=Path,
        default=Path("desktop-update.json"),
        help="Output manifest path",
    )
    args = parser.parse_args()

    version = parse_desktop_package_version(args.gradle.read_text(encoding="utf-8"))
    expected_tag = f"desktop-v{version}"
    if args.tag != expected_tag:
        raise SystemExit(
            f"tag {args.tag!r} does not match packageVersion {version!r} "
            f"(expected {expected_tag!r})"
        )

    downloads: dict[str, dict[str, str]] = {}
    for os_key, url, path_str in args.artifact:
        path = Path(path_str)
        if not path.is_file():
            raise SystemExit(f"artifact missing: {path}")
        downloads[os_key] = {
            "url": url,
            "sha256": sha256_file(path),
            "size": path.stat().st_size,
            "name": path.name,
        }

    manifest = {
        "version": version,
        "tag": args.tag,
        "downloads": downloads,
    }
    args.out.write_text(json.dumps(manifest, indent=2) + "\n", encoding="utf-8")
    print(f"Wrote {args.out} for {args.tag}")


if __name__ == "__main__":
    main()
