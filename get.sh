#!/bin/bash
# One-line installer: downloads the newest Bitting.pkg and installs it (asks for your password).
#   curl -fsSL https://raw.githubusercontent.com/au12/bitting/main/get.sh | bash
# Works for unsigned builds too: a file fetched with curl has no quarantine flag, and `installer`
# doesn't go through Gatekeeper.
set -euo pipefail
PKG="$(mktemp -d)/Bitting.pkg"
echo "→ Downloading the newest Bitting…"
curl -fSL --progress-bar -o "$PKG" "https://github.com/au12/bitting/releases/latest/download/Bitting.pkg"
xattr -d com.apple.quarantine "$PKG" 2>/dev/null || true
echo "→ Installing to /Applications (macOS asks for your password)…"
sudo installer -pkg "$PKG" -target / >/dev/null < /dev/tty
rm -f "$PKG"
echo "✓ Bitting is installed. Opening it…"
open /Applications/Bitting.app
