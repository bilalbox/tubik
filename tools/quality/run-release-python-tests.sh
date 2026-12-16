#!/usr/bin/env bash
# Run hermetic unittest suites under tools/release/ (plan 036 tag isolation, version, manifests)
# and tools/av-sync/ (plan 048 A/V sync scorer; stdlib only, no ffmpeg needed).
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
for suite in release av-sync; do
	(cd "${ROOT}/tools/${suite}" && python3 -m unittest discover -s . -p 'test_*.py' -v)
done
