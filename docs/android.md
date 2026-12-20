# Bitting on Android

The same job as the Mac app, from your phone: pick a repo, turn on Android, App Store Connect and Mac Developer ID,
review, add. It sets the same 11 secrets with the same names ([secret names](secrets.md)), so a repo set up from
either app is identical.

There's no GitHub CLI on Android, so the app talks to GitHub's REST API itself and encrypts each value on the phone
with the repo's public key (libsodium's sealed box, which GitHub requires) before sending it.

| Sign in | Home | Android | Review | Dark |
|---|---|---|---|---|
| <img src="screenshots/mobile-signin.jpg" width="150"> | <img src="screenshots/mobile-home.jpg" width="150"> | <img src="screenshots/mobile-android.jpg" width="150"> | <img src="screenshots/mobile-review-done.jpg" width="150"> | <img src="screenshots/mobile-home-dark.jpg" width="150"> |

## Install

Open the [latest release](https://github.com/au12/bitting/releases/latest) on your phone, download
`Bitting-X.Y.Z.apk` and open it. Android asks once to allow installs from your browser. Android 10 or later.

## Sign in

Two ways, both on the first screen:

- **Sign in with GitHub.** Bitting shows a short code; tap **Copy code and open GitHub**, paste it on
  github.com/login/device and approve. The token has GitHub's `repo` scope (full access to your repos' code), which
  secrets and creating repos need for this kind of sign-in. Each person signs in to their own account; the token
  goes straight to the phone.
- **Fine-grained token.** Tap **Create a token on GitHub**: GitHub's token page opens filled in with Secrets:
  write and Administration: write (to create repos), no expiry. Under Repository access choose **All
  repositories**, generate, copy, and paste it into Bitting. Least access, nothing to register.

Bitting warns two weeks before a token expires. Sign out in Settings; to revoke the token itself, use **Manage
access on GitHub** there.

## The screens

- **Home**: the repo, one card per section with its state and which of its secrets the repo already has, and
  **Review & add** at the bottom. The bar says what's still missing; tap it for the full list.
- **Repository**: your repos, newest push first. Search, or paste `owner/name` or a GitHub address. A repo that
  doesn't exist yet (under your account or one of your organizations) gets a **Create** offer: an empty Public or
  Private repo, ready for secrets.
- **Android**: make a new keystore or use one you have (see below).
- **App Store Connect**: Team ID, API key ID, Issuer ID and the `.p8` key.
- **Mac Developer ID**: the Application and Installer `.p12` certificates and their password. Both are opened on
  the phone to check the password and the kind of certificate; the Team ID fills in from them.
- **Review**: every secret, which ones replace an existing value, then live progress and **Open on GitHub**.

## Android keystores

**New keystore.** Choose **Save to** (any folder the phone's picker offers). Bitting makes `<Repo>-release.jks`
(PKCS12, RSA 4096, valid 27 years, a random 28-character password) when you add the secrets, saves it and a notes
file with the alias and password to that folder, keeps an encrypted copy, and only then sends anything to GitHub.
It never overwrites a file; if one with that name is there, it offers **Use that one**.

If the repo already has a keystore on GitHub, Bitting warns in red: a new key means installed copies of the app
can't update to builds signed with it.

**Use one I have.** **From keystore folder** lists the keystores in your keystore folder; one with a notes file
next to it (from either Bitting app) fills in its alias and passwords by itself. **Browse** opens any file. Check
the password; old JKS keystores with a separate key password work too.

After a successful upload Bitting remembers the keystore for that repo, so next time it's already filled in.

## Apple files

**Import** copies a `.p8` or `.p12` into Bitting's encrypted storage; the original stays where it was. You can also
open one straight from Files, Drive or an email attachment ("Open with" or "Share" to Bitting).

**Keep copies in** a backup folder writes the `.p8`, both `.p12` files and `Apple signing.txt` (IDs, never the
password) there whenever they change. **Restore from a backup folder** reads that folder back in one step, whether
this app or the Mac app wrote it. So: put the Mac app's Apple backup folder somewhere your phone can reach, restore it,
type the `.p12` password once, done.

## Security

- Everything secret (sign-in, Apple files, the `.p12` password, saved keystores and their passwords) is encrypted
  with AES-256-GCM under a key held in Android's hardware-backed keystore. It never leaves the phone.
- **Unlock** with fingerprint, face or screen lock, when Bitting opens and after 3 minutes away (on by default).
- **Hidden** from screenshots and the recent-apps view (on by default).
- Not in Android's cloud backup or phone-to-phone transfer.
- HTTPS to GitHub only, system certificate authorities only.

More: [security](security.md).

## Debug log

Settings → **Keep a debug log**, reproduce the problem, then **Share the log** and send the file. It holds GitHub
calls with their status, errors and file operations; never a secret value.

## What hasn't been tried

The emulator run in CI ([development](development.md)) taps through every screen with made-up data. Signing in,
creating keystores and setting real secrets have been tested against GitHub's API in unit tests, not on a phone.
