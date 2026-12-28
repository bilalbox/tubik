"""Tests for youtube_canary.py: verdicts, retries, the public issue's text and the timer units."""

from __future__ import annotations

import unittest
from pathlib import Path
from unittest import mock

import youtube_canary as canary

IDS = [f"video{n:06d}" for n in range(10)]
PLAYS = "ok a=4 v=12 bestV=1080p"
FORBIDDEN = "ERROR IllegalArgumentException: audio range HTTP 403"
BOT = "ERROR SignInConfirmNotBotException: Sign in to confirm that you're not a bot"
NO_NETWORK = "ERROR UnknownHostException: www.youtube.com"


def output(*results: str) -> str:
    """Gradle's --info output, which indents what a test prints."""
    padded = list(results) + [PLAYS] * (len(IDS) - len(results))
    lines = "\n".join(f"    CANARY {video} {result}" for video, result in zip(IDS, padded))
    return f"> Task :desktopApp:jvmTest\n{lines}\nBUILD FAILED"


class JudgeTest(unittest.TestCase):
    def test_all_playing_is_healthy(self) -> None:
        self.assertEqual(canary.HEALTHY, canary.judge(output()).status)

    def test_a_removed_video_is_still_healthy(self) -> None:
        gone = "ERROR ContentNotAvailableException: This video is unavailable"
        self.assertEqual(canary.HEALTHY, canary.judge(output(gone)).status)

    def test_forbidden_streams_are_blocked(self) -> None:
        self.assertEqual(canary.BLOCKED, canary.judge(output(*[FORBIDDEN] * 10)).status)

    def test_missing_plain_streams_are_blocked(self) -> None:
        missing = "ERROR IllegalArgumentException: no http audio"
        self.assertEqual(canary.BLOCKED, canary.judge(output(*[missing] * 3)).status)

    def test_bot_check_and_lost_connection_are_inconclusive(self) -> None:
        for error in (BOT, NO_NETWORK):
            self.assertEqual(canary.INCONCLUSIVE, canary.judge(output(*[error] * 10)).status)

    def test_a_build_without_results_is_inconclusive(self) -> None:
        self.assertEqual(canary.INCONCLUSIVE, canary.judge("BUILD FAILED").status)


class CheckTest(unittest.TestCase):
    def check(self, *runs: str) -> tuple[str, int]:
        with mock.patch.object(canary, "run_test", side_effect=runs) as run_test:
            with mock.patch("builtins.print"):
                return canary.check().status, run_test.call_count

    def test_blocked_needs_two_runs_to_agree(self) -> None:
        blocked = output(*[FORBIDDEN] * 10)
        self.assertEqual((canary.BLOCKED, 2), self.check(blocked, blocked))
        self.assertEqual((canary.HEALTHY, 2), self.check(blocked, output()))

    def test_healthy_runs_once(self) -> None:
        self.assertEqual((canary.HEALTHY, 1), self.check(output()))


class ReportTest(unittest.TestCase):
    verdict = canary.judge(output(*[f"{FORBIDDEN} https://r1.googlevideo.com/?ip=203.0.113.9"] * 4))

    def test_the_public_issue_has_no_urls_or_addresses(self) -> None:
        body = canary.issue_body(self.verdict)
        self.assertIn(f"| `{IDS[0]}` | blocked |", body)
        self.assertNotIn("203.0.113.9", body)
        self.assertNotIn("googlevideo", body)

    def report(self, open_issues: str) -> list[str]:
        with mock.patch.object(canary, "gh", side_effect=[open_issues, "url"]) as gh:
            with mock.patch("builtins.print"):
                canary.report_issue(self.verdict)
        return list(gh.call_args.args)

    def test_an_open_issue_gets_a_comment_instead_of_a_duplicate(self) -> None:
        existing = f'[{{"number": 7, "title": "{canary.ISSUE_TITLE}"}}]'
        self.assertEqual(["issue", "comment", "7"], self.report(existing)[:3])
        self.assertEqual(["issue", "create"], self.report("[]")[:2])


class UnitFilesTest(unittest.TestCase):
    def test_units_quote_paths_and_keep_only_the_build_environment(self) -> None:
        environment = {"PATH": "/usr/bin", "JAVA_HOME": "/opt/my jdk", "GH_TOKEN": "secret"}
        units = canary.unit_files(Path("/home/me/my code"), environment, report=True)
        service = units[f"{canary.UNIT}.service"]
        self.assertIn('Environment="JAVA_HOME=/opt/my jdk"', service)
        self.assertIn('"/home/me/my code/tools/release/youtube_canary.py" run --report-issue', service)
        self.assertNotIn("secret", service)
        self.assertIn("Persistent=true", units[f"{canary.UNIT}.timer"])

    def test_reporting_is_opt_in(self) -> None:
        units = canary.unit_files(Path("/repo"), {}, report=False)
        self.assertNotIn("--report-issue", units[f"{canary.UNIT}.service"])


if __name__ == "__main__":
    unittest.main()
