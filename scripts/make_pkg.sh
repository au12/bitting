#!/bin/bash
# Builds dist/Bitting.pkg from build/Bitting.app: the app in /Applications, then opens it.
# Set SIGN_IDENTITY="Developer ID Installer: …" to sign it (apple-sign.sh setup does).
set -euo pipefail
cd "$(dirname "$0")/.."

APP="build/Bitting.app"
[[ -d "$APP" ]] || { echo "Run ./build.sh first" >&2; exit 1; }
VERSION="${VERSION:-$(/usr/libexec/PlistBuddy -c 'Print :CFBundleShortVersionString' "$APP/Contents/Info.plist")}"
WORK="build/pkg"
rm -rf "$WORK"
mkdir -p "$WORK/root/Applications" "$WORK/packages" "$WORK/resources" dist
ditto "$APP" "$WORK/root/Applications/Bitting.app"
chmod 755 pkg/scripts/*/*

pkgbuild --analyze --root "$WORK/root" "$WORK/app.plist" >/dev/null
/usr/libexec/PlistBuddy -c "Set :0:BundleIsRelocatable false" "$WORK/app.plist"
pkgbuild --quiet --root "$WORK/root" --component-plist "$WORK/app.plist" --identifier com.au12.bitting.app \
  --version "$VERSION" --install-location / --ownership recommended --scripts pkg/scripts/app "$WORK/packages/BittingApp.pkg"
pkgbuild --quiet --nopayload --identifier com.au12.bitting.launch --version "$VERSION" \
  --scripts pkg/scripts/launch "$WORK/packages/BittingLaunch.pkg"

sed "s/__VERSION__/$VERSION/g" pkg/Distribution.xml > "$WORK/Distribution.xml"
cp pkg/resources/* "$WORK/resources/"
SIGN=()
if [[ -n "${SIGN_IDENTITY:-}" ]]; then
  SIGN=(--sign "$SIGN_IDENTITY")
  [[ -n "${APPLE_SIGN_KEYCHAIN:-}" ]] && SIGN+=(--keychain "$APPLE_SIGN_KEYCHAIN")
fi
productbuild --quiet --distribution "$WORK/Distribution.xml" --resources "$WORK/resources" \
  --package-path "$WORK/packages" --version "$VERSION" "${SIGN[@]+"${SIGN[@]}"}" dist/Bitting.pkg
echo "✓ dist/Bitting.pkg ($VERSION, $(du -h dist/Bitting.pkg | cut -f1 | tr -d ' '))"
