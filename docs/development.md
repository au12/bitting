# Development

```sh
swift test                 # core tests (works on Linux too)
./build.sh                 # build/Bitting.app, universal, ad-hoc signed
ARCHS=arm64 ./build.sh     # faster, one architecture
./install.sh               # build, pack dist/Bitting.pkg, open the installer
open build/Bitting.app --args --demo            # made-up values, never runs gh or keytool
open build/Bitting.app --args --demo --review   # …and opens the review sheet
```

### Android (`apps/android`)

```sh
cd apps/android
./gradlew :core:test            # crypto vs libsodium vectors, keystores vs keytool/jarsigner, GitHub API, notes
./gradlew :app:assembleDebug    # app/build/outputs/apk/debug/app-debug.apk
adb shell am start -n com.au12.bitting/.MainActivity --ez demo true   # debug builds: made-up data, no GitHub
```

`:core` is plain Kotlin/JVM (secret catalog, GitHub REST client and device flow, libsodium sealed box built on Bouncy
Castle, keystore creation and JKS/PKCS12 checks, notes files). `:app` is Jetpack Compose: `AppViewModel` holds the
state, `data/Storage.kt` the encrypted vault (Android Keystore), folders (Storage Access Framework) and the debug
log. `scripts/emulator-screens.sh` runs the UI test (`app/src/androidTest`) and collects the screenshots.

The sealed-box vectors in `core/src/test/fixtures/sealedbox.json` come from libsodium (PyNaCl); the `.p12` fixtures
are made-up certificates exported by OpenSSL both the modern (AES) and legacy (3DES/RC2) way.

### Mac

`BittingCore` is plain Foundation (secret catalog, gh/keytool command builders, repo parsing, the process runner) and is
where logic and tests go. `BittingApp` is SwiftUI and exists only on macOS.

## CI

| Workflow | When | What |
|---|---|---|
| `build.yml` | Push to `main` that changes `VERSION` or `CHANGELOG.md`; by hand | Core tests on Linux, then `mac.yml`, then the tag and GitHub release |
| `mac.yml` | Called by `build.yml`; by hand | Tests, universal build, Developer ID signing, notarizing, `.pkg`, install on the runner, demo launch |
| `android.yml` | Called by `build.yml`; by hand | Core tests, release APK signed with the `ANDROID_*` secrets (a throwaway key without them), signature check |
| `screens.yml` | By hand | Mac demo screenshots, and the Android UI test on a Pixel 7 emulator in light and dark, pushed with the debug log and logcat to the `app-screens` branch |

A release needs both packages: the release job fails if `Bitting.pkg`, the Mac zip or `Bitting-X.Y.Z.apk` is missing.
Signing uses the same secrets as the other au12 Mac repos, and skips itself when they're missing (the build is then ad-hoc signed).

## Releases

One commit on `main`: bump `VERSION`, add `## vX.Y.Z — YYYY-MM-DD` to `CHANGELOG.md`, update `ROADMAP.md`.
