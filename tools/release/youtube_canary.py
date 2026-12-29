#!/usr/bin/env python3
"""Weekly early warning for YouTube requiring PoTokens, run from a home connection.

Desktop plays YouTube's token-free streams (ADR-0005). GitHub's runners can't watch for the day
those stop working, because YouTube's bot check blocks datacenter addresses (#29). This runs
`DesktopYoutubeCanaryTest` on this machine instead and tells refused streams (HTTP 403 on the
direct links and on HLS) apart from a bot check, a lost connection and a broken build.

  youtube_canary.py run [--report-issue]      check once; exit 1 only when streams are blocked
  youtube_canary.py install [--report-issue]  check weekly with a systemd user timer
  youtube_canary.py uninstall                 remove the timer

With --report-issue, a blocked result opens a public GitHub issue through `gh`, or comments on the
open one. It holds only video IDs and result categories: stream URLs and errors can contain this
machine's IP address.
"""

from __future__ import annotations

import argparse
import json
import os
import re
import subprocess
import sys
from collections import Counter
from dataclasses import dataclass
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
TEST = "com.github.libretube.desktop.DesktopYoutubeCanaryTest"
ISSUE_TITLE = "Desktop YouTube canary: token-free streams are blocked"
ISSUE_LABEL = "needs-triage"
UNIT = "tubik-youtube-canary"
RUN_TIMEOUT_SECONDS = 20 * 60

# One private or removed video says nothing about YouTube, so a verdict needs several.
MIN_BLOCKED = 3
MAX_FAILED_WHEN_HEALTHY = 2

OK, BLOCKED, BOT_CHECK, OFFLINE, OTHER = "ok", "blocked", "bot-check", "offline", "other"
HEALTHY, INCONCLUSIVE = "healthy", "inconclusive"

LINE = re.compile(r"^\s*CANARY (?P<id>[\w-]{11}) (?P<result>.*)$", re.MULTILINE)
# The first match wins: a bot check can also mention the HTTP status it came with.
CATEGORIES = (
    (OK, re.compile(r"^ok ")),
    (BOT_CHECK, re.compile(r"not a bot|recaptcha|HTTP 429", re.IGNORECASE)),
    (BLOCKED, re.compile(r"range HTTP 403|no http (audio|video)")),
    (
        OFFLINE,
        re.compile(
            r"UnknownHost|ConnectException|NoRouteToHost|SocketTimeout|SSL|timeout", re.IGNORECASE
        ),
    ),
)


@dataclass(frozen=True)
class Verdict:
    status: str
    summary: str
    results: dict[str, str]


def categorize(result: str) -> str:
    return next((name for name, pattern in CATEGORIES if pattern.search(result)), OTHER)


def judge(output: str) -> Verdict:
    """Reads the canary's `CANARY <id> <result>` lines from Gradle's output."""
    results = {m["id"]: categorize(m["result"]) for m in LINE.finditer(output)}
    if not results:
        return Verdict(INCONCLUSIVE, "The canary did not run; the build may be broken.", results)
    counts = Counter(results.values())
    detail = ", ".join(f"{counts[name]} {name}" for name in sorted(counts))
    if counts[BLOCKED] >= MIN_BLOCKED:
        return Verdict(BLOCKED, f"Token-free streams are blocked ({detail}).", results)
    if len(results) - counts[OK] <= MAX_FAILED_WHEN_HEALTHY:
        return Verdict(HEALTHY, f"Token-free streams still play ({detail}).", results)
    return Verdict(INCONCLUSIVE, f"No PoToken requirement seen, but not healthy ({detail}).", results)


def run_test() -> str:
    """Runs the canary; its exit code is ignored because [judge] reads the lines instead."""
    command = [
        "./gradlew",
        ":desktopApp:jvmTest",
        # The environment variable is not a Gradle input, so an earlier skipped run would be reused.
        "--rerun",
        "--tests",
        TEST,
        "--info",
        "--no-daemon",
    ]
    try:
        completed = subprocess.run(
            command,
            cwd=ROOT,
            env={**os.environ, "TUBIK_YOUTUBE_CANARY": "1"},
            stdout=subprocess.PIPE,
            stderr=subprocess.STDOUT,
            text=True,
            errors="replace",
            timeout=RUN_TIMEOUT_SECONDS,
            check=False,
        )
    except subprocess.TimeoutExpired:
        return ""
    return completed.stdout


def check() -> Verdict:
    """A blocked result counts only when a second run agrees."""
    verdict = judge(run_test())
    if verdict.status == BLOCKED:
        print(f"{verdict.summary} Checking again.", flush=True)
        verdict = judge(run_test())
    return verdict


def issue_body(verdict: Verdict) -> str:
    rows = "\n".join(f"| `{video}` | {result} |" for video, result in verdict.results.items())
    return (
        f"{verdict.summary}\n\n| Video | Result |\n|---|---|\n{rows}\n\n"
        "Two runs in a row from a home connection agree: direct links and HLS are both refused. "
        "YouTube may now require PoTokens. "
        "See `docs/design/desktop-potoken.md` for the OS WebView fallback.\n\n"
        "Posted by `tools/release/youtube_canary.py`."
    )


def gh(*args: str, body: str | None = None) -> str:
    return subprocess.run(
        ["gh", *args], cwd=ROOT, input=body, stdout=subprocess.PIPE, text=True, check=True
    ).stdout


def report_issue(verdict: Verdict) -> None:
    found = gh("issue", "list", "--state", "open", "--limit", "200", "--json", "number,title")
    number = next((i["number"] for i in json.loads(found) if i["title"] == ISSUE_TITLE), None)
    if number is None:
        create = ("issue", "create", "--title", ISSUE_TITLE, "--label", ISSUE_LABEL)
        print(gh(*create, "--body-file", "-", body=issue_body(verdict)).strip())
    else:
        print(gh("issue", "comment", str(number), "--body-file", "-", body=issue_body(verdict)).strip())


def systemd_quote(value: str) -> str:
    escaped = value.replace("\\", "\\\\").replace('"', '\\"').replace("%", "%%")
    return f'"{escaped}"'


def unit_files(root: Path, environment: dict[str, str], report: bool) -> dict[str, str]:
    # Gradle needs the same tools the installing shell has.
    kept = [name for name in ("PATH", "JAVA_HOME", "ANDROID_HOME") if environment.get(name)]
    variables = "\n".join(f"Environment={systemd_quote(f'{n}={environment[n]}')}" for n in kept)
    script = systemd_quote(str(root / "tools" / "release" / "youtube_canary.py"))
    flag = " --report-issue" if report else ""
    service = f"""[Unit]
Description=Tubik desktop YouTube canary

[Service]
Type=oneshot
{variables}
ExecStart=/usr/bin/env python3 {script} run{flag}
"""
    # Persistent: a check missed while the machine was off runs at the next start.
    timer = """[Unit]
Description=Weekly Tubik desktop YouTube canary

[Timer]
OnCalendar=weekly
RandomizedDelaySec=1h
Persistent=true

[Install]
WantedBy=timers.target
"""
    return {f"{UNIT}.service": service, f"{UNIT}.timer": timer}


def unit_dir() -> Path:
    config = os.environ.get("XDG_CONFIG_HOME") or Path.home() / ".config"
    return Path(config) / "systemd" / "user"


def systemctl(*args: str) -> None:
    subprocess.run(["systemctl", "--user", *args], check=True)


def install(report: bool) -> None:
    unit_dir().mkdir(parents=True, exist_ok=True)
    for name, text in unit_files(ROOT, dict(os.environ), report).items():
        (unit_dir() / name).write_text(text)
    systemctl("daemon-reload")
    systemctl("enable", "--now", f"{UNIT}.timer")
    print(f"Checks weekly. Results: journalctl --user -u {UNIT}.service")


def uninstall() -> None:
    systemctl("disable", "--now", f"{UNIT}.timer")
    for name in (f"{UNIT}.service", f"{UNIT}.timer"):
        (unit_dir() / name).unlink(missing_ok=True)
    systemctl("daemon-reload")


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="Watch for YouTube requiring PoTokens.")
    commands = parser.add_subparsers(dest="command", required=True)
    for name, text in (("run", "check once"), ("install", "check weekly")):
        command = commands.add_parser(name, help=text)
        command.add_argument(
            "--report-issue", action="store_true", help="post a blocked result to GitHub (public)"
        )
    commands.add_parser("uninstall", help="stop checking weekly")
    args = parser.parse_args(argv)

    if args.command == "install":
        install(args.report_issue)
        return 0
    if args.command == "uninstall":
        uninstall()
        return 0
    verdict = check()
    print(f"{verdict.status}: {verdict.summary}")
    for video, result in verdict.results.items():
        print(f"  {video} {result}")
    if verdict.status != BLOCKED:
        return 0
    if args.report_issue:
        report_issue(verdict)
    return 1


if __name__ == "__main__":
    sys.exit(main())
