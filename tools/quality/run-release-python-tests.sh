#!/usr/bin/env bash
# Run hermetic unittest suites under tools/release/ (plan 036 tag isolation, version, manifests).
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
cd "${ROOT}/tools/release"
python3 -m unittest discover -s . -p 'test_*.py' -v
