#!/usr/bin/env python3
"""Generate website/updates/latest.json and sync download metadata in website/index.html.

Every mode validates the release manifest and renders the download page before writing either
file, so the deployed manifest and page always describe the same release.
"""

from __future__ import annotations

import argparse
import hashlib
import html
import json
import re
import sys
from datetime import datetime, timezone
from pathlib import Path

RE_VERSION_CODE = re.compile(r"\bversionCode\s*=\s*(\d+)")
RE_VERSION_NAME = re.compile(r'\bversionName\s*=\s*"([^"]+)"')
RE_MIN_SDK = re.compile(r"\bminSdk\s*=\s*(\d+)")
RE_SHA256 = re.compile(r"^[0-9a-fA-F]{64}$")
RE_LOWER_SHA256 = re.compile(r"^[0-9a-f]{64}$")
RE_PUBLISHED_AT = re.compile(r"^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}(?:\.\d+)?Z$")

RELEASES_CDN_BASE = "https://tubik-releases.23p.dev"
GITHUB_REPO_URL = "https://github.com/bilalbox/tubik"
MANIFEST_KEYS = frozenset(
    {
        "schemaVersion",
        "versionCode",
        "versionName",
        "minSdk",
        "minSupportedVersionCode",
        "publishedAt",
        "sha256",
        "sizeBytes",
        "apkUrl",
        "releaseNotesUrl",
        "changelog",
    }
)


class ManifestError(ValueError):
    """The release manifest is incomplete or malformed."""


def _require(condition: bool, message: str) -> None:
    if not condition:
        raise ManifestError(message)


def _is_int(value: object) -> bool:
    return isinstance(value, int) and not isinstance(value, bool)


def validate_manifest(data: object) -> dict[str, object]:
    """Return [data] if it is a complete schema-1 release manifest, else raise ManifestError."""
    _require(isinstance(data, dict), "Manifest must be a JSON object")
    assert isinstance(data, dict)
    missing = sorted(MANIFEST_KEYS - data.keys())
    _require(not missing, f"Manifest is missing {', '.join(missing)}")
    _require(data["schemaVersion"] == 1 and _is_int(data["schemaVersion"]), "schemaVersion must be 1")
    for key in ("versionCode", "minSdk", "minSupportedVersionCode", "sizeBytes"):
        _require(_is_int(data[key]) and data[key] > 0, f"{key} must be a positive integer")
    _require(
        data["minSupportedVersionCode"] <= data["versionCode"],
        "minSupportedVersionCode must not exceed versionCode",
    )
    for key in ("versionName", "publishedAt", "sha256", "apkUrl", "releaseNotesUrl", "changelog"):
        _require(isinstance(data[key], str), f"{key} must be a string")
    _require(bool(data["versionName"].strip()), "versionName must not be empty")
    _require(bool(RE_PUBLISHED_AT.match(data["publishedAt"])), "publishedAt must be an ISO-8601 UTC timestamp")
    _require(bool(RE_LOWER_SHA256.match(data["sha256"])), "sha256 must be a lowercase SHA-256 hex digest")
    _require(
        data["apkUrl"].startswith(f"{RELEASES_CDN_BASE}/tubik-") and data["apkUrl"].endswith(".apk"),
        f"apkUrl must be a Tubik APK under {RELEASES_CDN_BASE}",
    )
    _require(
        data["releaseNotesUrl"].startswith(f"{GITHUB_REPO_URL}/releases/tag/"),
        f"releaseNotesUrl must be a release under {GITHUB_REPO_URL}",
    )
    return data


def parse_gradle_version(gradle_text: str) -> tuple[int, str, int]:
    """Extract (versionCode, versionName, minSdk) from app/build.gradle.kts text."""
    code_match = RE_VERSION_CODE.search(gradle_text)
    name_match = RE_VERSION_NAME.search(gradle_text)
    min_sdk_match = RE_MIN_SDK.search(gradle_text)
    if not code_match or not name_match or not min_sdk_match:
        raise ValueError("Could not extract versionCode, versionName, and minSdk from build.gradle.kts")
    return int(code_match.group(1)), name_match.group(1), int(min_sdk_match.group(1))


def build_manifest(
    *,
    tag: str,
    version_code: int,
    version_name: str,
    min_sdk: int,
    sha256: str,
    size_bytes: int,
    changelog: str,
    published_at: str | None = None,
    min_supported_version_code: int | None = None,
) -> dict[str, object]:
    """Build the /updates/latest.json payload matching Spec #11 schema."""
    expected_tag = f"v{version_name}"
    if tag != expected_tag:
        raise ValueError(
            f"Release tag {tag!r} does not match app versionName {version_name!r} (expected {expected_tag!r})"
        )
    normalized_sha = sha256.strip().lower()
    if not RE_SHA256.match(normalized_sha):
        raise ValueError(f"Invalid SHA-256 hex digest: {sha256!r}")
    if size_bytes <= 0:
        raise ValueError(f"APK sizeBytes must be positive, got {size_bytes}")
    resolved_min_supported = (
        version_code if min_supported_version_code is None else min_supported_version_code
    )
    if resolved_min_supported <= 0 or resolved_min_supported > version_code:
        raise ValueError(
            f"minSupportedVersionCode must be between 1 and {version_code}, got {resolved_min_supported}"
        )
    timestamp = published_at or datetime.now(timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")
    apk_filename = f"tubik-{tag}.apk"
    return {
        "schemaVersion": 1,
        "versionCode": version_code,
        "versionName": version_name,
        "minSdk": min_sdk,
        "minSupportedVersionCode": resolved_min_supported,
        "publishedAt": timestamp,
        "sha256": normalized_sha,
        "sizeBytes": size_bytes,
        "apkUrl": f"{RELEASES_CDN_BASE}/{apk_filename}",
        "releaseNotesUrl": f"{GITHUB_REPO_URL}/releases/tag/{tag}",
        "changelog": changelog.strip(),
    }


def _replace_anchor(html_text: str, element_id: str, href: str, inner_text: str | None = None) -> str:
    pattern = re.compile(
        rf'(<a\b[^>]*\bid="{re.escape(element_id)}"[^>]*\bhref=")[^"]*("[^>]*>)(.*?)(</a>)',
        re.DOTALL,
    )

    def _sub(match: re.Match[str]) -> str:
        text = html.escape(inner_text) if inner_text is not None else match.group(3)
        return f"{match.group(1)}{html.escape(href, quote=True)}{match.group(2)}{text}{match.group(4)}"

    updated, count = pattern.subn(_sub, html_text, count=1)
    if count != 1:
        raise ValueError(f"Expected exactly 1 anchor with id={element_id!r}, found {count}")
    return updated


def _replace_element_text(html_text: str, tag: str, element_id: str, inner_text: str) -> str:
    pattern = re.compile(
        rf'(<{tag}\b[^>]*\bid="{re.escape(element_id)}"[^>]*>)(.*?)(</{tag}>)',
        re.DOTALL,
    )
    updated, count = pattern.subn(
        lambda m: f"{m.group(1)}{html.escape(inner_text)}{m.group(3)}",
        html_text,
        count=1,
    )
    if count != 1:
        raise ValueError(f"Expected exactly 1 <{tag}> with id={element_id!r}, found {count}")
    return updated


def _replace_time(html_text: str, element_id: str, date_str: str) -> str:
    pattern = re.compile(
        rf'(<time\b[^>]*\bid="{re.escape(element_id)}"[^>]*\bdatetime=")[^"]*("[^>]*>)(.*?)(</time>)',
        re.DOTALL,
    )
    escaped_date = html.escape(date_str, quote=True)
    updated, count = pattern.subn(
        lambda m: f"{m.group(1)}{escaped_date}{m.group(2)}{html.escape(date_str)}{m.group(4)}",
        html_text,
        count=1,
    )
    if count != 1:
        raise ValueError(f"Expected exactly 1 <time> with id={element_id!r}, found {count}")
    return updated


def sync_index_html(html_text: str, manifest: dict[str, object]) -> str:
    """Update release download metadata elements in website/index.html from manifest."""
    version_name = str(manifest["versionName"])
    apk_url = str(manifest["apkUrl"])
    apk_filename = apk_url.rsplit("/", 1)[-1]
    release_notes_url = str(manifest["releaseNotesUrl"])
    size_mb = f"{int(manifest['sizeBytes']) / 1_048_576:.1f} MB"
    published_date = str(manifest["publishedAt"])[:10]
    sha256 = str(manifest["sha256"])

    result = _replace_anchor(html_text, "release-download-link", apk_url, f"Download Tubik v{version_name}")
    result = _replace_anchor(result, "release-notes-link", release_notes_url)
    result = _replace_element_text(result, "span", "release-version", f"v{version_name}")
    result = _replace_element_text(result, "span", "release-size", size_mb)
    result = _replace_time(result, "release-date", published_date)
    result = _replace_element_text(result, "code", "release-sha256", sha256)
    result = _replace_element_text(result, "code", "release-apk-filename", apk_filename)
    result = _replace_element_text(result, "code", "release-sha256-cmd", f"sha256sum {apk_filename}")
    return result


DESKTOP_BUTTON_KEYS = (
    ("linux-deb", "desktop-download-linux"),
    ("windows-msi", "desktop-download-windows"),
    ("macos-arm64", "desktop-download-macos-arm64"),
    ("macos-x64", "desktop-download-macos-x64"),
)


def validate_desktop_manifest(data: object) -> dict[str, object]:
    """Return [data] if it is a desktop-update.json object, else raise ManifestError."""
    _require(isinstance(data, dict), "Desktop manifest must be a JSON object")
    assert isinstance(data, dict)
    for key in ("version", "tag", "downloads"):
        _require(key in data, f"Desktop manifest is missing {key}")
    _require(isinstance(data["version"], str) and bool(data["version"].strip()), "version must be a non-empty string")
    _require(isinstance(data["tag"], str) and data["tag"].startswith("desktop-v"), "tag must start with desktop-v")
    _require(isinstance(data["downloads"], dict), "downloads must be an object")
    downloads = data["downloads"]
    assert isinstance(downloads, dict)
    for os_key, entry in downloads.items():
        _require(isinstance(entry, dict), f"downloads.{os_key} must be an object")
        for field in ("url", "sha256", "name"):
            _require(field in entry, f"downloads.{os_key} is missing {field}")
        _require(bool(RE_LOWER_SHA256.match(str(entry["sha256"]))), f"downloads.{os_key}.sha256 must be lowercase hex")
    return data


def _read_desktop_manifest(path: Path) -> dict[str, object] | None:
    """Load desktop-update.json when present; missing file is tolerated (plan 036)."""
    if not path.is_file():
        return None
    try:
        data = json.loads(path.read_text(encoding="utf-8"))
    except (OSError, json.JSONDecodeError) as error:
        raise ManifestError(f"Cannot read desktop manifest {path}: {error}") from error
    return validate_desktop_manifest(data)


def _unhide_section(html_text: str, element_id: str) -> str:
    pattern = re.compile(
        rf'(<section\b[^>]*\bid="{re.escape(element_id)}"[^>]*)\s+\bhidden\b([^>]*>)',
    )
    updated, count = pattern.subn(r"\1\2", html_text, count=1)
    if count != 1:
        # Already visible or markup differs — leave as-is when the section exists.
        if f'id="{element_id}"' not in html_text:
            raise ValueError(f"Expected section id={element_id!r}")
        return html_text
    return updated


def sync_desktop_index_html(html_text: str, desktop: dict[str, object]) -> str:
    """Fill the Desktop download section from desktop-update.json and unhide it."""
    version = str(desktop["version"])
    tag = str(desktop["tag"])
    downloads = desktop["downloads"]
    assert isinstance(downloads, dict)

    result = _unhide_section(html_text, "desktop")
    result = _replace_element_text(result, "span", "desktop-release-version", f"v{version}")
    result = _replace_anchor(
        result,
        "desktop-release-notes-link",
        f"{GITHUB_REPO_URL}/releases/tag/{tag}",
    )
    for os_key, element_id in DESKTOP_BUTTON_KEYS:
        entry = downloads.get(os_key)
        if not isinstance(entry, dict):
            continue
        result = _replace_anchor(result, element_id, str(entry["url"]))

    lines = [
        f"{entry['sha256']}  {entry['name']}"
        for key, entry in sorted(downloads.items())
        if isinstance(entry, dict) and "sha256" in entry and "name" in entry
    ]
    result = _replace_element_text(result, "pre", "desktop-sha256-list", "\n".join(lines))
    return result


def _file_sha256_and_size(apk_path: Path) -> tuple[str, int]:
    digest = hashlib.sha256()
    size = 0
    with apk_path.open("rb") as f:
        for chunk in iter(lambda: f.read(1024 * 1024), b""):
            digest.update(chunk)
            size += len(chunk)
    return digest.hexdigest(), size


def _read_manifest(path: Path) -> dict[str, object]:
    try:
        data = json.loads(path.read_text(encoding="utf-8"))
    except OSError as error:
        raise ManifestError(f"Cannot read manifest {path}: {error}") from error
    except json.JSONDecodeError as error:
        raise ManifestError(f"Manifest {path} is not valid JSON: {error}") from error
    return validate_manifest(data)


def _manifest_from_release(args: argparse.Namespace) -> dict[str, object]:
    version_code, version_name, min_sdk = parse_gradle_version(args.gradle.read_text(encoding="utf-8"))
    sha256, size_bytes = _file_sha256_and_size(args.apk)
    changelog_file = args.changelog_dir / f"{version_code}.txt"
    changelog = (
        changelog_file.read_text(encoding="utf-8").strip() if changelog_file.is_file() else f"Tubik {args.tag}"
    )
    return build_manifest(
        tag=args.tag,
        version_code=version_code,
        version_name=version_name,
        min_sdk=min_sdk,
        sha256=sha256,
        size_bytes=size_bytes,
        changelog=changelog,
        published_at=args.published_at,
        min_supported_version_code=args.min_supported_version_code,
    )


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--manifest", default="website/updates/latest.json", type=Path)
    parser.add_argument("--index-html", default="website/index.html", type=Path)
    parser.add_argument(
        "--desktop-manifest",
        type=Path,
        help="Optional desktop-update.json; when omitted or missing, Android HTML stays unchanged for desktop",
    )
    mode = parser.add_mutually_exclusive_group()
    mode.add_argument(
        "--sync-html-from-manifest",
        action="store_true",
        help="Render the download page from the manifest already at --manifest",
    )
    mode.add_argument(
        "--live-manifest",
        type=Path,
        help="Deploy this (fetched live) manifest as --manifest and render the download page from it",
    )
    parser.add_argument("--tag")
    parser.add_argument("--apk", type=Path)
    parser.add_argument("--gradle", default="app/build.gradle.kts", type=Path)
    parser.add_argument("--changelog-dir", default="fastlane/metadata/android/en-US/changelogs", type=Path)
    parser.add_argument("--published-at")
    parser.add_argument("--min-supported-version-code", type=int)
    args = parser.parse_args()

    try:
        if args.sync_html_from_manifest:
            manifest = _read_manifest(args.manifest)
        elif args.live_manifest:
            manifest = _read_manifest(args.live_manifest)
        else:
            if not args.tag or not args.apk:
                parser.error(
                    "--tag and --apk are required unless --sync-html-from-manifest or --live-manifest is passed"
                )
            manifest = validate_manifest(_manifest_from_release(args))
        updated_html = sync_index_html(args.index_html.read_text(encoding="utf-8"), manifest)
        desktop = _read_desktop_manifest(args.desktop_manifest) if args.desktop_manifest else None
        if desktop is not None:
            updated_html = sync_desktop_index_html(updated_html, desktop)
    except (OSError, ValueError) as error:
        sys.exit(f"error: {error}")

    args.manifest.parent.mkdir(parents=True, exist_ok=True)
    args.manifest.write_text(json.dumps(manifest, indent=2) + "\n", encoding="utf-8")
    args.index_html.write_text(updated_html, encoding="utf-8")


if __name__ == "__main__":
    main()
