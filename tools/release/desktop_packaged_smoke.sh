#!/usr/bin/env bash
# Headless smoke for a packaged Tubik Desktop app (plan 036).
#
# Usage:
#   tools/release/desktop_packaged_smoke.sh [--release] [--fail-closed] [--clip PATH]
#
# Defaults to the Linux createDistributable / createReleaseDistributable binary layout.
# macOS/Windows: pass TUBIK_DESKTOP_BIN to the packaged launcher when available.
set -euo pipefail

REPO_ROOT="$(cd "$(dirname "$0")/../.." && pwd)"
cd "$REPO_ROOT"

RELEASE=0
FAIL_CLOSED=0
CLIP=""
while [[ $# -gt 0 ]]; do
  case "$1" in
    --release) RELEASE=1; shift ;;
    --fail-closed) FAIL_CLOSED=1; shift ;;
    --clip) CLIP="${2:-}"; shift 2 ;;
    -h|--help)
      sed -n '2,12p' "$0"
      exit 0
      ;;
    *)
      echo "unknown arg: $1" >&2
      exit 1
      ;;
  esac
done

if [[ -n "${TUBIK_DESKTOP_BIN:-}" ]]; then
  BIN="$TUBIK_DESKTOP_BIN"
elif [[ "$RELEASE" -eq 1 ]]; then
  BIN="$(find desktopApp/build/compose/binaries/main-release/app -type f -path '*/bin/Tubik' | head -n 1)"
else
  BIN="$(find desktopApp/build/compose/binaries/main/app -type f -path '*/bin/Tubik' | head -n 1 || true)"
  if [[ -z "$BIN" ]]; then
    BIN="$(find desktopApp/build/compose/binaries/main-release/app -type f -path '*/bin/Tubik' | head -n 1 || true)"
  fi
fi

if [[ -z "${BIN}" || ! -x "$BIN" ]]; then
  echo "packaged Tubik binary not found; build with :" >&2
  echo "  ./gradlew :desktopApp:createReleaseDistributable" >&2
  echo "or set TUBIK_DESKTOP_BIN" >&2
  exit 1
fi

if [[ -z "$CLIP" ]]; then
  DEFAULT_CLIP="desktopApp/src/jvmTest/resources/media/clip-b.mp4"
  if [[ -f "$DEFAULT_CLIP" ]]; then
    CLIP="$DEFAULT_CLIP"
  fi
fi

ARGS=(--smoke)
if [[ -n "$CLIP" ]]; then
  ARGS+=(--clip "$CLIP")
fi

export XDG_DATA_HOME="${XDG_DATA_HOME:-$(mktemp -d /tmp/tubik-smoke-xdg.XXXXXX)}"
echo "smoke: bin=$BIN"
echo "smoke: XDG_DATA_HOME=$XDG_DATA_HOME"

# Optional: remove DSP libs from the app image resources and assert fail-closed.
RESOURCES_DIR="$(dirname "$(dirname "$BIN")")/lib/app/resources"
DSP_BACKUP=""
if [[ "$FAIL_CLOSED" -eq 1 ]]; then
  ARGS+=(--expect-dsp-missing)
  if [[ -d "$RESOURCES_DIR" ]]; then
    DSP_BACKUP="$(mktemp -d /tmp/tubik-smoke-dsp.XXXXXX)"
    shopt -s nullglob
    for f in "$RESOURCES_DIR"/libtubik_dsp_jni.* "$RESOURCES_DIR"/tubik_dsp_jni.dll \
             "$RESOURCES_DIR"/libonnxruntime.* "$RESOURCES_DIR"/onnxruntime.dll \
             "$RESOURCES_DIR"/onnxruntime_providers_shared.dll; do
      [[ -e "$f" ]] || continue
      mv "$f" "$DSP_BACKUP/"
    done
    shopt -u nullglob
    echo "smoke: moved DSP natives aside for fail-closed check"
  fi
fi

restore_dsp() {
  if [[ -n "$DSP_BACKUP" && -d "$DSP_BACKUP" && -d "$RESOURCES_DIR" ]]; then
    shopt -s nullglob
    for f in "$DSP_BACKUP"/*; do
      mv "$f" "$RESOURCES_DIR/"
    done
    shopt -u nullglob
    rmdir "$DSP_BACKUP" 2>/dev/null || true
  fi
}
trap restore_dsp EXIT

set +e
"$BIN" "${ARGS[@]}"
status=$?
set -e
exit "$status"
