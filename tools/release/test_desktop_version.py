#!/usr/bin/env python3
from __future__ import annotations

import tempfile
import unittest
from pathlib import Path

from desktop_version import (
    expected_desktop_tag,
    read_desktop_package_version,
    verify_desktop_tag,
)


class DesktopVersionTest(unittest.TestCase):
    def test_read_version_file(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            path = Path(tmp) / "version.txt"
            path.write_text("0.1.0\n", encoding="utf-8")
            self.assertEqual(read_desktop_package_version(path), "0.1.0")

    def test_rejects_blank_version(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            path = Path(tmp) / "version.txt"
            path.write_text("\n", encoding="utf-8")
            with self.assertRaises(SystemExit):
                read_desktop_package_version(path)

    def test_verify_tag_matches(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            path = Path(tmp) / "version.txt"
            path.write_text("0.1.0\n", encoding="utf-8")
            self.assertEqual(verify_desktop_tag("desktop-v0.1.0", path), "0.1.0")
            self.assertEqual(expected_desktop_tag("0.1.0"), "desktop-v0.1.0")

    def test_verify_tag_mismatch_fails(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            path = Path(tmp) / "version.txt"
            path.write_text("0.1.0\n", encoding="utf-8")
            with self.assertRaises(SystemExit):
                verify_desktop_tag("desktop-v9.9.9", path)

    def test_repo_version_file_is_parseable(self) -> None:
        repo = Path(__file__).resolve().parents[2]
        version = read_desktop_package_version(repo / "desktopApp" / "version.txt")
        self.assertRegex(version, r"^\d+\.\d+\.\d+")


if __name__ == "__main__":
    unittest.main()
