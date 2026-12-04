#!/usr/bin/env bash
# Fetch the live desktop-update.json when published; absence is tolerated so Android-only renders still succeed.
set -euo pipefail

out="${1:?usage: fetch_desktop_manifest.sh <output-path>}"

if curl -fsSL --retry 2 --retry-all-errors \
  "https://tubik-releases.23p.dev/desktop-update.json" \
  -o "${out}"; then
  echo "Fetched live desktop-update.json"
else
  rm -f "${out}"
  echo "No live desktop-update.json; Android-only website render"
fi
