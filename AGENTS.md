# Bitting: notes for agents

Bitting adds the signing secrets a repo's GitHub Actions need (Android keystore, App Store Connect API key, Mac
Developer ID certificates): a native Mac app on top of the GitHub CLI, and an Android app (`apps/android`) that does
the same through GitHub's REST API. **The one goal: the right
secrets with the right names land on the repo in under a minute, without a secret ever being exposed on the way.**

## Layout

| Path | What |
|---|---|
| `Sources/BittingCore` | Plain Foundation: the secret catalog, repo-name parsing, gh and keytool command builders, the process runner. Builds and tests on Linux. |
| `Sources/BittingApp` | The SwiftUI app (macOS only; `Package.swift` adds this target only on macOS). |
| `Tests/BittingCoreTests` | Core tests. `testRealKeytoolRoundTrip` makes a real keystore when a JDK is around (CI sets one up). |
| `brand/` | Icon sources (`icon.svg` is the one in use; `icon-alt-*.svg` are the other options). |
| `pkg/`, `scripts/make_pkg.sh` | The `.pkg` installer. `scripts/apple-sign.sh` is the shared au12 signing script (copied from Tearoff). |
| `apps/android/core` | Plain Kotlin/JVM: secret catalog, GitHub REST client and device flow, sealed box, keystore creation and JKS/PKCS12 checks, notes files. Tests run anywhere (`./gradlew :core:test`). |
| `apps/android/app` | Jetpack Compose app. `AppViewModel` holds all state; `data/Storage.kt` is the vault, folders and debug log; `ui/` the screens. |
| `apps/android/app/src/androidTest` | `ScreensTest`: taps through every screen in demo mode and takes the README phone screenshots (run by `screens.yml`). |
| `brand/make_android_icons.py` | Renders the adaptive launcher icon (foreground, monochrome) from `brand/icon.svg`. |

## Settled decisions

- **Secret names are the au12 workflow names** (Siphon, Tidepool, Tearoff): `ANDROID_KEYSTORE_BASE64`, `ANDROID_KEYSTORE_PASSWORD`,
  `ANDROID_KEY_ALIAS`, `ANDROID_KEY_PASSWORD`, `APPLE_TEAM_ID`, `APPLE_API_KEY_ID`, `APPLE_API_ISSUER_ID`, `APPLE_API_KEY_P8`,
  `DEVELOPER_ID_APP_P12`, `DEVELOPER_ID_INSTALLER_P12`, `DEVELOPER_ID_P12_PASSWORD`. Don't rename one without changing every repo's workflows.
- **Files go up base64 on one line** (the workflows run `base64 --decode`), text goes up exactly as typed.
- **Secret values never go on a command line.** gh gets them on stdin (`gh secret set NAME --repo R --app actions`), keytool through
  `-storepass:env`/`-keypass:env`. A test checks each builder. Keep it that way.
- **New keystores are PKCS12, RSA 4096, 10,000 days**, one password for store and key (PKCS12 can't have two). Never overwrite an
  existing keystore file; offer "Use That One" instead.
- **Apple files are copied, never moved,** into `~/Library/Application Support/Bitting/Credentials` (700/600). Apple lets you download
  a .p8 once, so the original stays where it was. The .p12 password and per-repo Android passwords live in the login Keychain
  (service `com.au12.bitting`), not in UserDefaults.
- **Backup folders are the user's.** The Android keystore (+ notes file with alias and password) goes in the chosen keystore folder.
  The Apple backup folder gets copies of the .p8/.p12 files and `Apple signing.txt` (IDs, no password).
- **.p12 files are opened in memory only** (`kSecImportToMemoryOnly`) to check the password and read the certificate name; nothing is
  added to the Keychain. The Team ID is filled from the certificate when it's empty.
- **Minimum macOS 15**, bundle ID `com.au12.bitting`, no sandbox (it runs gh and keytool), hardened runtime, no extra entitlements.
- Traditional macOS look: grouped Form, no Liquid Glass, no custom chrome.
- **Create repo (both apps):** a typed repo that isn't found, whose owner is the signed-in user or one of their
  organizations, gets an offer to create it empty (no README, `auto_init: false`), Public or Private. Never on any
  other 404. The Android POST is never retried, so a repo can't be made twice.
- **Notes files are one format for both apps** (`Keytool.notes` in Swift, `KeystoreNotes` in Kotlin) and both read
  either app's file to fill in a keystore's alias and passwords. Tests in both suites pin the format.
- **Replacing a keystore is flagged in red** in both apps: a new keystore for a repo that already has
  `ANDROID_KEYSTORE_BASE64` would change the app's signing key.

## Android app decisions

- **Sign-in:** "Sign in with GitHub" (device flow, `repo` scope) through the OAuth App whose client ID is
  `bitting.githubClientId` in `apps/android/gradle.properties` (Adam's OAuth App "Bitting"; public by design;
  `BITTING_GITHUB_CLIENT_ID` overrides it), and a fine-grained token made from `GitHub.tokenTemplateUrl` (Secrets and
  Administration write, no expiry). Both always offered; the token path works without the OAuth App.
- **Secrets go up through GitHub's REST API**, each value sealed on the phone with libsodium's `crypto_box_seal`
  (`core/SealedBox.kt`: Bouncy Castle X25519, XSalsa20, Poly1305, BLAKE2b plus our own HSalsa20). The test vectors
  come from libsodium; never change it without them passing.
- **New keystores** are written with Bouncy Castle as `PKCS12-DEF-AES256-AES128` (RSA 4096, SHA256withRSA, 10,000
  days, one password). The tests open them with the JDK and sign a jar with jarsigner; keep those tests.
  The order on upload is: generate → prove it opens → write to the folder (never overwrite) → notes file → vault
  record → only then GitHub.
- **Vault:** every secret (token, Apple files, `.p12` password, per-repo keystore records) is its own AES-256-GCM file
  under `filesDir/vault`, keyed by a non-exportable Android Keystore key. No user-auth binding on the key (so a new
  fingerprint can't wipe it); the app lock gates the UI. Unreadable items are deleted and the person is told.
- **No backup:** `allowBackup=false` and data-extraction rules exclude everything. Folders the person picks (Storage
  Access Framework, persisted permission) are the backup. No storage permission is requested.
- **App lock** (default on): BiometricPrompt with strong biometrics or device credential (weak on API 29), on start and
  after 3 minutes away. `FLAG_SECURE` (default on) except in demo mode.
- **Demo mode** (`--ez demo true`, debug builds only) fills in made-up data and never calls GitHub; `screen` and
  `review` extras open a screen or the review. The UI test and screenshots rely on it and on the `testTag`s.
- minSdk 29, targetSdk 36, minify off (Bouncy Castle uses reflection), dex compressed in the APK (about 12 MB).
- Gradle on this workspace: Maven Central rate-limits it, so a local `~/.gradle/init.d` script resolves through Google's
  Maven Central mirror. CI uses the normal repositories.

## Testing

- `swift test` runs the core suite (Linux or Mac).
- `mac.yml` builds, signs, notarizes, installs the `.pkg` on the runner and launches the app in `--demo` mode as a smoke test.
- `android.yml` runs the Kotlin core tests and builds the release APK, signed with the `ANDROID_*` secrets.
- `screens.yml` (by hand) runs the Mac demo and the Android UI test on a Pixel 7 emulator (light and dark) in
  parallel and pushes everything to the `app-screens` branch (`mac/`, `android/` with the debug log and logcat). Copy the
  pictures into `docs/screenshots/` as `desktop-*.png` and `mobile-*.jpg`.
- `--demo` fills in made-up values and never runs gh or keytool. `--review` also opens the review sheet.

## Things to avoid

- No dependencies in the Mac app. It's ~1,000 lines of Swift; keep it that way. The Android app's are AndroidX,
  Compose, kotlinx and Bouncy Castle; don't add more without a measured reason.
- Don't call gh from views; views call `AppModel`, which runs commands off the main thread through `Runner`.
- Nothing real in demo data or screenshots.

## Releases

A release is one commit on `main` that bumps `VERSION` and adds `## vX.Y.Z — date` to `CHANGELOG.md`. `build.yml` tests, builds
`Bitting.pkg`, `Bitting-X.Y.Z-mac.zip` and `Bitting-X.Y.Z.apk`, then makes the tag and release; it fails if any of the
three is missing. The APK's versionCode is `major*10000 + minor*100 + patch` from `VERSION`. `mac.yml` and
`android.yml` can be started by hand to try a build.

## Open decisions (Adam's call)

- Whether to move the OAuth App to an organization later (consent screen currently says "by au12").

- Icon: Schlage-style brass key (in use, drawn by `brand/make_icon.py`); older options are `brand/icon-alt-*.svg`.
