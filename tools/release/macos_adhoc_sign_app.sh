#!/usr/bin/env bash
# Ad-hoc sign a Compose Desktop .app before packaging it into a .dmg (plan 036 / ADR-0006).
# Order: nested dylib/jnilib/executables first, then the .app bundle; never sign after packageDmg.
set -euo pipefail

APP="${1:?Usage: $0 /path/to/Tubik.app}"

if [[ "$(uname -s)" != "Darwin" ]]; then
  echo "macos_adhoc_sign_app.sh only runs on macOS" >&2
  exit 1
fi
if [[ ! -d "$APP" ]]; then
  echo "Not an app bundle: $APP" >&2
  exit 1
fi

echo "Ad-hoc signing nested binaries in $APP"
# Deepest paths first so the outer bundle seal sees already-signed children.
find "$APP" \( -name '*.dylib' -o -name '*.jnilib' -o \( -type f -perm -111 \) \) -print |
  awk '{ print gsub(/\//,"/"), $0 }' |
  sort -nr |
  while read -r _ file; do
    codesign --force -s - --timestamp=none "$file"
  done

echo "Ad-hoc signing app bundle $APP"
codesign --force -s - --timestamp=none "$APP"
codesign --verify --deep --strict "$APP"
echo "codesign verify ok"
