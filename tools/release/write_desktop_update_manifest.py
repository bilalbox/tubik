#!/usr/bin/env python3
"""Write desktop-update.json for a Tubik Desktop release (plan 036 / ADR-0006)."""

from __future__ import annotations

import argparse
import hashlib
import json
from pathlib import Path

from desktop_version import expected_desktop_tag, read_desktop_package_version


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
        "--version-file",
        type=Path,
        default=Path("desktopApp/version.txt"),
        help="Committed desktop package version file",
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

    version = read_desktop_package_version(args.version_file)
    expected_tag = expected_desktop_tag(version)
    if args.tag != expected_tag:
        raise SystemExit(
            f"tag {args.tag!r} does not match desktop package version {version!r} "
            f"(expected {expected_tag!r})"
        )

    downloads: dict[str, dict[str, object]] = {}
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
