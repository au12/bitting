<p align="center"><img src="icon.png" width="128" alt="Bitting icon"></p>

<h1 align="center">Bitting</h1>

<p align="center">Adds the Android, App Store Connect and Mac Developer ID signing secrets to a GitHub repo in one window.<br>
A native Mac app on top of the GitHub CLI, and an Android app for doing it from your phone.</p>

<p align="center"><img src="docs/screenshots/desktop-main.png" width="560" alt="Bitting's main window on the Mac"> <img src="docs/screenshots/mobile-home.jpg" width="210" alt="Bitting on Android"></p>

## What it does

- **Pick a repo**: from your repos, or paste its GitHub address. It shows which signing secrets the repo already has.
- **Create a repo**: type one that doesn't exist yet and Bitting offers to create it, empty, Public or Private.
- **Android**: makes a new release keystore (PKCS12, RSA 4096) with a random password and saves it, plus a notes file, to a folder you choose. Or use a keystore you already have; Bitting checks the password and lists its keys, and fills them in from a notes file next to it.
- **App Store Connect**: Team ID, API key ID, Issuer ID and the `.p8` key, for TestFlight uploads and notarizing.
- **Mac Developer ID**: the Application and Installer `.p12` certificates and their password. Bitting opens both to check the password and fills in the Team ID.
- **Remembers Apple files**: imported `.p8`/`.p12` files are copied into Bitting's own storage, so the next repo is two clicks. Copies and a notes file can also go to a backup folder.
- **Review first**: a list of every secret it will set, marking the ones that replace an existing value, then live progress for each.
- **On your phone too**: the Android app does all of this through GitHub's API, with your Apple files and keystores kept encrypted on the phone behind fingerprint unlock. [More](docs/android.md).

Secret names match the au12 workflows: [docs/secrets.md](docs/secrets.md).

## Why

Setting up a new app repo meant base64-ing a keystore, a `.p8` and two `.p12`s in Terminal and pasting eleven values into GitHub's web page one at a time. That's slow and easy to get wrong, and the values end up in shell history. Bitting does it in one pass, with the names the workflows expect, from the Mac or the phone.

## Screenshots

| Mac | Review |
|---|---|
| <img src="docs/screenshots/desktop-main.png" width="400"> | <img src="docs/screenshots/desktop-review.png" width="400"> |

| Home | Android | App Store Connect | Review |
|---|---|---|---|
| <img src="docs/screenshots/mobile-home.jpg" width="190"> | <img src="docs/screenshots/mobile-android.jpg" width="190"> | <img src="docs/screenshots/mobile-appstore.jpg" width="190"> | <img src="docs/screenshots/mobile-review-done.jpg" width="190"> |

## Install

**Mac:**

```sh
curl -fsSL https://raw.githubusercontent.com/au12/bitting/main/get.sh | bash
```

It downloads `Bitting.pkg` from the [latest release](https://github.com/au12/bitting/releases/latest) and installs it (asks for your password). Requires macOS 15+.

Or download `Bitting.pkg` from the release and double-click it; it's signed and notarized.

You also need the [GitHub CLI](https://cli.github.com), signed in: `brew install gh && gh auth login`. To make a new Android keystore you need `keytool`, which comes with Android Studio or a JDK (`brew install openjdk`).

**Android:** open the [latest release](https://github.com/au12/bitting/releases/latest) on your phone, download `Bitting-X.Y.Z.apk` and open it. Android 10 or later. Sign in with GitHub, or with a fine-grained token: [how](docs/android.md#sign-in).

## Security

On the Mac, secret values reach `gh` on standard input and `keytool` through environment variables, never a command line, and passwords live in your login Keychain. On Android, each value is encrypted on the phone with the repo's public key before it's sent, and everything stored is encrypted under a key in the phone's hardware keystore, behind fingerprint unlock. More: [docs/security.md](docs/security.md).

## Limits

- Repository secrets only (not environment or organization secrets).
- The Android app has been driven through every screen on an emulator with made-up data, and its GitHub calls are tested against recorded answers, but it hasn't set secrets from a real phone yet.

## Docs

- [Using Bitting](docs/using.md): each section, step by step
- [Bitting on Android](docs/android.md): sign-in, keystores, Apple files and security on the phone
- [Secret names](docs/secrets.md): what each secret holds and which workflows read it
- [Security](docs/security.md): where everything is stored
- [Troubleshooting](docs/troubleshooting.md)
- [Development](docs/development.md): building, tests, releases

## Licence

MIT. See [LICENSE](LICENSE).
