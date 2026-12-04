#!/usr/bin/env bash
# Install the pinned Betterleaks release (Linux x64/arm64) into DEST, refusing
# any archive whose SHA-256 differs from the pin below.
# Usage: ./tools/quality/install-betterleaks.sh [DEST]   (default: ~/.local/bin)
#
# Bumping VERSION: update pins.json betterleaks + copy both linux hashes
# from the release's checksums.txt into this script.
set -euo pipefail

VERSION=1.10.1
dest="${1:-${HOME}/.local/bin}"

case "$(uname -m)" in
	x86_64 | amd64)
		asset="betterleaks_${VERSION}_linux_x64.tar.gz"
		sha256=c174b42d7aa60caf58c0c3e555c0e4bed01fe6b0d99a412bce777b5af4ce913e
		;;
	aarch64 | arm64)
		asset="betterleaks_${VERSION}_linux_arm64.tar.gz"
		sha256=62a63199f9f61a6b5e5a6f58f048493db20fbc8c770014f4d903a4d97886e1bf
		;;
	*)
		echo "error: no pinned Betterleaks build for $(uname -m)" >&2
		exit 2
		;;
esac

work="$(mktemp -d)"
trap 'rm -rf "${work}"' EXIT

curl -fsSL -o "${work}/${asset}" \
	"https://github.com/betterleaks/betterleaks/releases/download/v${VERSION}/${asset}"
if ! (cd "${work}" && printf '%s  %s\n' "${sha256}" "${asset}" | sha256sum --check --status -); then
	echo "error: ${asset} does not match the pinned SHA-256 checksum ${sha256}; not installing" >&2
	exit 1
fi
tar -xzf "${work}/${asset}" -C "${work}" betterleaks
mkdir -p "${dest}"
install -m 0755 "${work}/betterleaks" "${dest}/betterleaks"
"${dest}/betterleaks" version
