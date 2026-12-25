#!/usr/bin/env python3
"""Delete superseded release files from the `tubik-releases` R2 bucket.

Only the release named for each platform is kept. Older releases stay on GitHub Releases, and the
`republish_manifest_tag` workflow input uploads them to R2 again for a rollback.

Only Android APKs (`tubik-v*.apk`) and desktop release folders (`desktop/desktop-v*/`) are ever
deleted; manifests, download stats and anything unrecognised are left alone. Without `--apply`
the script only reports what it would delete.
"""

from __future__ import annotations

import argparse
import json
import os
import re
import subprocess
import sys

BUCKET = "tubik-releases"

RE_ANDROID_TAG = re.compile(r"v\d[^/]*")
RE_DESKTOP_TAG = re.compile(r"desktop-v\d[^/]*")
RE_ANDROID_KEY = re.compile(r"tubik-v\d[^/]*\.apk")
RE_DESKTOP_KEY = re.compile(r"desktop/desktop-v\d[^/]*/.+")


class PruneError(RuntimeError):
    """Raised when pruning cannot proceed safely."""


def select_superseded(keys: list[str], *, keep_android: str | None, keep_desktop: str | None) -> list[str]:
    """Return the keys to delete. A platform whose keep tag is None is not touched.

    Raises PruneError if a release to keep is not in the bucket, so that a wrong or not yet
    uploaded tag can never empty a platform.
    """
    superseded: list[str] = []
    if keep_android is not None:
        if not RE_ANDROID_TAG.fullmatch(keep_android):
            raise PruneError(f"Invalid Android tag: {keep_android!r}")
        kept = f"tubik-{keep_android}.apk"
        if kept not in keys:
            raise PruneError(f"{kept} is not in the bucket; refusing to delete Android releases")
        superseded += [k for k in keys if RE_ANDROID_KEY.fullmatch(k) and k != kept]
    if keep_desktop is not None:
        if not RE_DESKTOP_TAG.fullmatch(keep_desktop):
            raise PruneError(f"Invalid desktop tag: {keep_desktop!r}")
        prefix = f"desktop/{keep_desktop}/"
        if not any(k.startswith(prefix) for k in keys):
            raise PruneError(f"{prefix} is not in the bucket; refusing to delete desktop releases")
        superseded += [k for k in keys if RE_DESKTOP_KEY.fullmatch(k) and not k.startswith(prefix)]
    return sorted(superseded)


def _aws(*args: str) -> str:
    account_id = os.environ.get("CLOUDFLARE_ACCOUNT_ID")
    if not account_id:
        raise PruneError("CLOUDFLARE_ACCOUNT_ID is required")
    command = ["aws", *args, "--endpoint-url", f"https://{account_id}.r2.cloudflarestorage.com"]
    return subprocess.run(command, check=True, capture_output=True, text=True).stdout


def list_objects() -> dict[str, int]:
    """Return every object in the bucket as key -> size in bytes (the CLI paginates itself)."""
    output = _aws("s3api", "list-objects-v2", "--bucket", BUCKET, "--output", "json")
    contents = json.loads(output or "{}").get("Contents") or []
    return {item["Key"]: item["Size"] for item in contents}


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--keep-android", help="Android tag to keep, e.g. v2.4.0")
    parser.add_argument("--keep-desktop", help="Desktop tag to keep, e.g. desktop-v0.6.0")
    parser.add_argument("--apply", action="store_true", help="Delete; otherwise only report")
    args = parser.parse_args()
    if args.keep_android is None and args.keep_desktop is None:
        parser.error("give --keep-android and/or --keep-desktop")

    try:
        objects = list_objects()
        superseded = select_superseded(
            list(objects), keep_android=args.keep_android, keep_desktop=args.keep_desktop
        )
        verb = "Deleting" if args.apply else "Would delete"
        for key in superseded:
            print(f"{verb} {key} ({objects[key] / 1_048_576:.1f} MB)")
            if args.apply:
                _aws("s3", "rm", f"s3://{BUCKET}/{key}")
    except PruneError as error:
        sys.exit(f"error: {error}")
    except subprocess.CalledProcessError as error:
        sys.exit(f"error: aws failed: {error.stderr.strip()}")

    freed = sum(objects[k] for k in superseded)
    remaining = sorted(set(objects) - set(superseded))
    print(f"{verb}: {len(superseded)} objects, {freed / 1_073_741_824:.2f} GB")
    print(f"Keeping {len(remaining)} objects, {sum(objects[k] for k in remaining) / 1_073_741_824:.2f} GB:")
    for key in remaining:
        print(f"  {key}")


if __name__ == "__main__":
    main()
