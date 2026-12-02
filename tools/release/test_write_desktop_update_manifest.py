#!/usr/bin/env python3
from __future__ import annotations

import tempfile
import unittest
from pathlib import Path

from write_desktop_update_manifest import parse_desktop_package_version, sha256_file


class WriteDesktopUpdateManifestTest(unittest.TestCase):
    def test_parse_package_version(self) -> None:
        text = 'packageVersion = "0.1.0"\n'
        self.assertEqual(parse_desktop_package_version(text), "0.1.0")

    def test_sha256_file(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            path = Path(tmp) / "a.bin"
            path.write_bytes(b"tubik")
            self.assertEqual(
                sha256_file(path),
                "9d06bdc742daef52aa368685a8f865706fdb326332006472e2d7191d21fd0cb2",
            )


if __name__ == "__main__":
    unittest.main()
