#!/bin/bash
# Removes Bitting.app and its settings. Asks before deleting the imported Apple files and Keychain items.
# Keystores and backup copies in folders you chose are never touched.
set -uo pipefail
osascript -e 'tell application "Bitting" to quit' >/dev/null 2>&1 || true
pkill -x Bitting 2>/dev/null || true
sudo rm -rf /Applications/Bitting.app
for id in app launch; do sudo pkgutil --forget "com.au12.bitting.$id" >/dev/null 2>&1 || true; done
defaults delete com.au12.bitting >/dev/null 2>&1 || true
CRED="$HOME/Library/Application Support/Bitting"
if [[ -d "$CRED" ]]; then
  read -r -p "Also delete the imported .p8/.p12 files and Bitting's Keychain items? [y/N] " a < /dev/tty
  if [[ "$a" == [yY]* ]]; then
    rm -rf "$CRED"
    while security delete-generic-password -s com.au12.bitting >/dev/null 2>&1; do :; done
  fi
fi
echo "✓ Bitting removed"
