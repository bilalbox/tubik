#!/usr/bin/env python3
"""Tag-filter helpers for Android vs desktop release workflow isolation.

GitHub Actions `on.push.tags` filters use glob-style matching anchored at the
start of the tag name. For the patterns in this repo (`v*`, `desktop-v*`),
Python's ``fnmatch.fnmatchcase`` matches the same way — including that ``v*``
does **not** match ``desktop-v0.1.0``.
"""

from __future__ import annotations

import fnmatch
import re
from pathlib import Path

_TAG_LINE = re.compile(r"""^\s*-\s*['"]([^'"]+)['"]\s*$""")


def extract_push_tag_globs(workflow_text: str) -> list[str]:
    """Return tag globs listed under ``on.push.tags`` in a workflow YAML file.

    Uses a narrow line scan (not a full YAML parser). Sufficient for
    ``build-release.yml`` and ``desktop-release.yml``, which each list one
    quoted glob under ``push.tags``.
    """
    lines = workflow_text.splitlines()
    in_on = False
    in_push = False
    in_tags = False
    globs: list[str] = []
    on_indent: int | None = None
    push_indent: int | None = None

    for raw in lines:
        if not raw.strip() or raw.lstrip().startswith("#"):
            continue
        indent = len(raw) - len(raw.lstrip(" "))
        stripped = raw.strip()

        if not in_on:
            if stripped == "on:" or stripped.startswith("on:"):
                in_on = True
                on_indent = indent
            continue

        assert on_indent is not None
        if indent <= on_indent and not stripped.startswith("-"):
            # Left the top-level ``on:`` block (e.g. ``jobs:``).
            break

        if not in_push:
            if stripped.startswith("push:"):
                in_push = True
                push_indent = indent
            continue

        assert push_indent is not None
        if indent <= push_indent and not stripped.startswith("-"):
            # Sibling of ``push:`` inside ``on:`` (e.g. ``workflow_dispatch:``).
            in_push = False
            in_tags = False
            if stripped.startswith("push:"):
                in_push = True
                push_indent = indent
            continue

        if not in_tags:
            if stripped.startswith("tags:"):
                in_tags = True
            continue

        if indent <= push_indent:
            in_tags = False
            in_push = False
            continue

        match = _TAG_LINE.match(raw)
        if match:
            globs.append(match.group(1))
            continue
        # Non-tag content under tags: ends the list.
        if not stripped.startswith("-"):
            in_tags = False

    return globs


def tag_matches(glob: str, tag: str) -> bool:
    """Whether ``tag`` matches a GitHub Actions tag filter ``glob``.

    Documented semantics for this repo: ``fnmatch`` from the start of the
    string (case-sensitive). Enough for ``v*`` / ``desktop-v*``.
    """
    return fnmatch.fnmatchcase(tag, glob)


def workflow_matches_tag(workflow_text: str, tag: str) -> bool:
    return any(tag_matches(glob, tag) for glob in extract_push_tag_globs(workflow_text))


def read_workflow(path: Path) -> str:
    return path.read_text(encoding="utf-8")


if __name__ == "__main__":
    import sys

    if len(sys.argv) != 3:
        print(f"usage: {sys.argv[0]} <workflow.yml> <tag>", file=sys.stderr)
        raise SystemExit(2)
    text = read_workflow(Path(sys.argv[1]))
    tag = sys.argv[2]
    globs = extract_push_tag_globs(text)
    matched = workflow_matches_tag(text, tag)
    print(f"globs={globs} tag={tag} matches={matched}")
    raise SystemExit(0 if matched else 1)
