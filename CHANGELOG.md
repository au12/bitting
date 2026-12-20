# Changelog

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
