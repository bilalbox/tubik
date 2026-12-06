#!/usr/bin/env bash
set -euo pipefail

# Build a dynamic AppCDS archive (tubik.jsa) for a packaged Linux app image and wire it into
# Tubik.cfg. Fails softly if the host JRE lacks AppCDS support.
APP_DIR="${1:-desktopApp/build/compose/binaries/main-release/app/Tubik}"
BIN="$APP_DIR/bin/Tubik"
CFG="$APP_DIR/lib/app/Tubik.cfg"
JSA="$APP_DIR/lib/app/tubik.jsa"

if [[ ! -x "$BIN" || ! -f "$CFG" ]]; then
  echo "build_appcds: packaged Linux image not found at $APP_DIR; skipping" >&2
  exit 0
fi

TMP_DATA="$(mktemp -d)"
trap 'rm -rf "$TMP_DATA"' EXIT

if XDG_DATA_HOME="$TMP_DATA" "$BIN" --smoke -XX:ArchiveClassesAtExit="$JSA" >/dev/null 2>&1 && [[ -s "$JSA" ]]; then
  if ! grep -q "SharedArchiveFile" "$CFG"; then
    awk '
      /^\[JavaOptions\]$/ { print; print "java-options=-XX:SharedArchiveFile=$APPDIR/tubik.jsa"; next }
      { print }
    ' "$CFG" > "$CFG.tmp" && mv "$CFG.tmp" "$CFG"
  fi
  echo "build_appcds: generated $JSA ($(du -h "$JSA" | cut -f1))"
else
  rm -f "$JSA"
  echo "build_appcds: AppCDS archive generation skipped on this runner" >&2
fi
