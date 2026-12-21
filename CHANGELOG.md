# Changelog

## v1.2.1 — 2026-12-20

The Android app is now signed with Bitting's own release key, set up from the phone with Bitting itself, so future versions install over this one.

### Changed
- **Signed Android APK.** `Bitting-1.2.1.apk` is signed with the release key instead of a throwaway one. If you installed 1.2.0, uninstall it first: Android won't install an app over a copy signed with a different key.

## v1.2.0 — 2026-12-20

Bitting now has an Android app, so you can set up a repo's signing secrets from your phone, and both apps can create a repo that doesn't exist yet.

### Added
- **Bitting for Android.** The same three sections and the same 11 secrets as the Mac app, through GitHub's API. Sign in with GitHub (a short code you approve on github.com) or with a fine-grained token from a pre-filled link. Each value is encrypted on the phone with the repo's public key before it's sent.
- **Android keystores on the phone.** Makes a PKCS12 RSA 4096 keystore, saves it and its notes file to a folder you choose, keeps an encrypted copy, and only then sends anything to GitHub. Or pick one from your keystore folder.
- **Apple files on the phone.** Import a `.p8` or `.p12`, or open one from Files, Drive or email; it's kept encrypted with a key in the phone's hardware keystore. Restore from a backup folder reads the Mac app's Apple backup folder in one step.
- **Locked and hidden.** Fingerprint, face or screen-lock unlock and screenshot blocking, both on by default; nothing goes into Android's cloud backup. An opt-in debug log you can share as one file.
- **Create repo, on both apps.** Type a repo that doesn't exist (yours or one of your organizations') and Bitting offers to create it empty, Public or Private, ready for secrets.

### Changed
- **Notes files fill in keystores, on both apps.** Pick a keystore with its notes file beside it (from either app) and the alias and passwords fill in.
- **Replacing a keystore is flagged in red.** Making a new keystore for a repo that already has one would change the app's signing key, so both apps warn.

## v1.1.0 — 2026-12-19

Bitting is now signed with Developer ID and notarized by Apple, so the installer opens without a Gatekeeper warning. It also has a new icon.

### Changed
- **Signed and notarized.** `Bitting.pkg` and the app inside it carry a Developer ID signature with Apple's notarization ticket stapled on. Download it in a browser and double-click it, or keep using the one-line install.
- **New icon.** A brass Schlage-style key with six real pin cuts.

## v1.0.0 — 2026-12-19

First release: one window that puts a repo's Android, App Store Connect and Mac Developer ID signing secrets on GitHub through the GitHub CLI.

### Added
- **Repo picker.** Your repos from gh, newest first, or paste any GitHub address. Shows which of the 11 signing secrets the repo already has.
- **Android keystores.** Makes a PKCS12 RSA 4096 keystore with a random password in a folder you choose, plus a notes file with the alias and password. Or uses yours, after checking its password and listing its keys. Remembered per repo.
- **App Store Connect.** Team ID, key ID (read from the file name), Issuer ID and the `.p8` key, kept for every repo.
- **Mac Developer ID.** Application and Installer `.p12` files, checked against their password; fills in the Team ID from the certificate.
- **Apple file storage and backup.** Imported files are copied (never moved) into Bitting's storage, and optionally to a backup folder with a notes file.
- **Review before upload.** Lists every secret, marks the ones that replace existing values, and shows progress for each.
- **One-line install.** `get.sh` downloads `Bitting.pkg` and installs it. This first release is unsigned; signed and notarized builds follow once the repo has its Developer ID secrets (added with Bitting itself).
