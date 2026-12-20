#!/bin/bash
# One-line installer: downloads the newest Bitting.pkg and opens it in Installer.
#   curl -fsSL https://raw.githubusercontent.com/au12/bitting/main/get.sh | bash
set -euo pipefail
DEST="$HOME/Downloads/Bitting.pkg"
echo "→ Downloading the newest Bitting installer to ~/Downloads…"
curl -fsSL -o "$DEST" "https://github.com/au12/bitting/releases/latest/download/Bitting.pkg"
echo "→ Opening the installer"
open "$DEST"
