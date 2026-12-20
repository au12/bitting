# Bitting: notes for agents

Bitting is a small native Mac app that adds the signing secrets a repo's GitHub Actions need (Android keystore,
App Store Connect API key, Mac Developer ID certificates) through the GitHub CLI. **The one goal: the right
secrets with the right names land on the repo in under a minute, without a secret ever being exposed on the way.**

## Layout

| Path | What |
|---|---|
| `Sources/BittingCore` | Plain Foundation: the secret catalog, repo-name parsing, gh and keytool command builders, the process runner. Builds and tests on Linux. |
| `Sources/BittingApp` | The SwiftUI app (macOS only; `Package.swift` adds this target only on macOS). |
| `Tests/BittingCoreTests` | Core tests. `testRealKeytoolRoundTrip` makes a real keystore when a JDK is around (CI sets one up). |
| `brand/` | Icon sources (`icon.svg` is the one in use; `icon-alt-*.svg` are the other options). |
| `pkg/`, `scripts/make_pkg.sh` | The `.pkg` installer. `scripts/apple-sign.sh` is the shared au12 signing script (copied from Tearoff). |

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

## Testing

- `swift test` runs the core suite (Linux or Mac).
- `mac.yml` builds, signs, notarizes, installs the `.pkg` on the runner and launches the app in `--demo` mode as a smoke test.
- `screens.yml` (by hand) pushes demo screenshots to the `app-screens` branch; copy them into `docs/screenshots/`.
- `--demo` fills in made-up values and never runs gh or keytool. `--review` also opens the review sheet.

## Things to avoid

- No dependencies. It's ~1,000 lines of Swift; keep it that way.
- Don't call gh from views; views call `AppModel`, which runs commands off the main thread through `Runner`.
- Nothing real in demo data or screenshots.

## Releases

A release is one commit on `main` that bumps `VERSION` and adds `## vX.Y.Z — date` to `CHANGELOG.md`. `build.yml` tests, builds
`Bitting.pkg` and `Bitting-X.Y.Z-mac.zip`, then makes the tag and release. `mac.yml` can be started by hand to try a build.

## Open decisions (Adam's call)

- Icon: Schlage-style brass key (in use, drawn by `brand/make_icon.py`); older options are `brand/icon-alt-*.svg`.
