import unittest

from prune_r2_releases import PruneError, select_superseded

KEYS = [
    "desktop-update.json",
    "stats-ledger.json",
    "stats.json",
    "tubik-v2.3.7.apk",
    "tubik-v2.4.0.apk",
    "desktop/desktop-v0.5.7/SHA256SUMS",
    "desktop/desktop-v0.5.7/Tubik-linux-x64.deb",
    "desktop/desktop-v0.6.0/SHA256SUMS",
    "desktop/desktop-v0.6.0/Tubik-linux-x64.deb",
    "something-else.bin",
]


class SelectSupersededTest(unittest.TestCase):
    def test_keeps_only_the_named_releases_and_every_other_file(self) -> None:
        self.assertEqual(
            select_superseded(KEYS, keep_android="v2.4.0", keep_desktop="desktop-v0.6.0"),
            [
                "desktop/desktop-v0.5.7/SHA256SUMS",
                "desktop/desktop-v0.5.7/Tubik-linux-x64.deb",
                "tubik-v2.3.7.apk",
            ],
        )

    def test_rollback_keeps_the_older_release(self) -> None:
        self.assertEqual(
            select_superseded(KEYS, keep_android="v2.3.7", keep_desktop=None),
            ["tubik-v2.4.0.apk"],
        )

    def test_platform_without_a_keep_tag_is_untouched(self) -> None:
        self.assertEqual(
            select_superseded(KEYS, keep_android=None, keep_desktop="desktop-v0.5.7"),
            [
                "desktop/desktop-v0.6.0/SHA256SUMS",
                "desktop/desktop-v0.6.0/Tubik-linux-x64.deb",
            ],
        )

    def test_missing_keep_release_deletes_nothing(self) -> None:
        for android, desktop in (("v9.0.0", None), (None, "desktop-v9.0.0"), ("v2.4.0", "desktop-v9.0.0")):
            with self.subTest(android=android, desktop=desktop), self.assertRaises(PruneError):
                select_superseded(KEYS, keep_android=android, keep_desktop=desktop)

    def test_malformed_tag_is_rejected(self) -> None:
        for android, desktop in (("", None), ("2.4.0", None), (None, ""), (None, "v0.6.0")):
            with self.subTest(android=android, desktop=desktop), self.assertRaises(PruneError):
                select_superseded(KEYS, keep_android=android, keep_desktop=desktop)


if __name__ == "__main__":
    unittest.main()
