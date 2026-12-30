#!/usr/bin/env bash
# Install the pinned osv-scanner release (Linux amd64/arm64) into DEST, refusing
# any binary whose SHA-256 differs from the pin below.
# Usage: ./tools/quality/install-osv-scanner.sh [DEST]   (default: ~/.local/bin)
#
# Bumping VERSION: change osvScanner in pins.json and copy both linux hashes
# from that release's osv-scanner_SHA256SUMS into this script.
set -euo pipefail

VERSION=2.8.1
dest="${1:-${HOME}/.local/bin}"

case "$(uname -m)" in
	x86_64 | amd64)
		asset="osv-scanner_linux_amd64"
		sha256=57f5f728d1d2e5fe74c38e9e900d3ce707316b206360cfc3a798eb997d183b1f
		;;
	aarch64 | arm64)
		asset="osv-scanner_linux_arm64"
		sha256=883a9bd165b837e92a745ec87d7a307d663420009f553d1a78415a399a7d63fc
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
