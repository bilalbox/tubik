#!/usr/bin/env bash
# Install the pinned osv-scanner release (Linux amd64/arm64) into DEST, refusing
# any binary whose SHA-256 differs from the pin below.
# Usage: ./tools/quality/install-osv-scanner.sh [DEST]   (default: ~/.local/bin)
#
# Bumping VERSION: change osvScanner in pins.json and copy both linux hashes
# from that release's osv-scanner_SHA256SUMS into this script.
set -euo pipefail

VERSION=2.7.1
dest="${1:-${HOME}/.local/bin}"

case "$(uname -m)" in
	x86_64 | amd64)
		asset="osv-scanner_linux_amd64"
		sha256=fb7dab19a8bd9bbe5c3189f09d4b7ee1820c9553a23bac202648a56efd2f6ee8
		;;
	aarch64 | arm64)
		asset="osv-scanner_linux_arm64"
		sha256=983d22fbad9724514e3fcc6acc83b5fa64c5ffa6b0d9f510028f22c1b223ff81
		;;
	*)
		echo "error: no pinned osv-scanner build for $(uname -m)" >&2
		exit 2
		;;
esac

work="$(mktemp -d)"
trap 'rm -rf "${work}"' EXIT

curl -fsSL -o "${work}/${asset}" \
	"https://github.com/google/osv-scanner/releases/download/v${VERSION}/${asset}"
if ! (cd "${work}" && printf '%s  %s\n' "${sha256}" "${asset}" | sha256sum --check --status -); then
	echo "error: ${asset} does not match the pinned SHA-256 checksum ${sha256}; not installing" >&2
	exit 1
fi
mkdir -p "${dest}"
install -m 0755 "${work}/${asset}" "${dest}/osv-scanner"
"${dest}/osv-scanner" --version
