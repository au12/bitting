#!/bin/bash
# From a source checkout: builds Bitting.app, packs dist/Bitting.pkg and opens the installer.
set -euo pipefail
cd "$(dirname "$0")"
./build.sh
scripts/make_pkg.sh
open dist/Bitting.pkg
