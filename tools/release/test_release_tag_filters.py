#!/usr/bin/env python3
"""Plan 036 Verification dry-run: desktop-v* tags must not trigger Android build-release."""

from __future__ import annotations

import unittest
from pathlib import Path

from release_tag_filters import (
    extract_push_tag_globs,
    tag_matches,
    workflow_matches_tag,
)

REPO = Path(__file__).resolve().parents[2]
ANDROID_WORKFLOW = REPO / ".github" / "workflows" / "build-release.yml"
DESKTOP_WORKFLOW = REPO / ".github" / "workflows" / "desktop-release.yml"


class ReleaseTagFiltersTest(unittest.TestCase):
    def test_fnmatch_semantics_for_repo_globs(self) -> None:
        # Anchored-at-start glob: v* does not match desktop-v…
        self.assertTrue(tag_matches("v*", "v2.0.0"))
        self.assertTrue(tag_matches("v*", "v0.0.0-test"))
        self.assertFalse(tag_matches("v*", "desktop-v0.0.0-test"))
        self.assertFalse(tag_matches("v*", "desktop-v0.1.0"))

        self.assertTrue(tag_matches("desktop-v*", "desktop-v0.0.0-test"))
        self.assertTrue(tag_matches("desktop-v*", "desktop-v0.1.0"))
        self.assertFalse(tag_matches("desktop-v*", "v2.0.0"))

    def test_extracts_globs_from_committed_workflows(self) -> None:
        android = ANDROID_WORKFLOW.read_text(encoding="utf-8")
        desktop = DESKTOP_WORKFLOW.read_text(encoding="utf-8")
        self.assertEqual(extract_push_tag_globs(android), ["v*"])
        self.assertEqual(extract_push_tag_globs(desktop), ["desktop-v*"])

    def test_desktop_tags_match_desktop_release_only(self) -> None:
        android = ANDROID_WORKFLOW.read_text(encoding="utf-8")
        desktop = DESKTOP_WORKFLOW.read_text(encoding="utf-8")
        for tag in ("desktop-v0.0.0-test", "desktop-v0.1.0"):
            with self.subTest(tag=tag):
                self.assertTrue(workflow_matches_tag(desktop, tag))
                self.assertFalse(workflow_matches_tag(android, tag))

    def test_android_tag_matches_build_release_only(self) -> None:
        android = ANDROID_WORKFLOW.read_text(encoding="utf-8")
        desktop = DESKTOP_WORKFLOW.read_text(encoding="utf-8")
        self.assertTrue(workflow_matches_tag(android, "v2.0.0"))
        self.assertFalse(workflow_matches_tag(desktop, "v2.0.0"))

    def test_extract_ignores_branches_and_dispatch(self) -> None:
        sample = """
name: Sample
on:
  workflow_dispatch:
  push:
    branches:
      - master
    tags:
      - 'v*'
jobs:
  build:
    runs-on: ubuntu-latest
"""
        self.assertEqual(extract_push_tag_globs(sample), ["v*"])


if __name__ == "__main__":
    unittest.main()
