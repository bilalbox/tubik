#!/usr/bin/env bash
# Fetch the live desktop-update.json when published; absence is tolerated so Android-only renders still succeed.
# Prefers direct R2 read when credentials are provided so CI never reads a stale CDN-cached manifest.
set -euo pipefail

out="${1:?usage: fetch_desktop_manifest.sh <output-path>}"

if [[ -n "${AWS_ACCESS_KEY_ID:-}" && -n "${AWS_SECRET_ACCESS_KEY:-}" && -n "${CLOUDFLARE_ACCOUNT_ID:-}" ]]; then
  if aws s3 cp "s3://tubik-releases/desktop-update.json" "${out}" \
    --endpoint-url "https://${CLOUDFLARE_ACCOUNT_ID}.r2.cloudflarestorage.com" >/dev/null 2>&1; then
    echo "Fetched live desktop-update.json directly from R2"
    exit 0
  fi
fi

if curl -fsSL --retry 2 --retry-all-errors \
  -H "Cache-Control: no-cache" \
  "https://tubik-releases.23p.dev/desktop-update.json" \
  -o "${out}"; then
  echo "Fetched live desktop-update.json via HTTPS"
else
  rm -f "${out}"
  echo "No live desktop-update.json; Android-only website render"
fi
