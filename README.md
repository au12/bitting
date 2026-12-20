<p align="center"><img src="icon.png" width="128" alt="Bitting icon"></p>

<h1 align="center">Bitting</h1>

<p align="center">Adds the Android, App Store Connect and Mac Developer ID signing secrets to a GitHub repo in one window.<br>
A native Mac app on top of the GitHub CLI.</p>

<p align="center"><img src="docs/screenshots/main.png" width="640" alt="Bitting's main window"></p>

## What it does

- **Pick a repo**: from your repos, or paste its GitHub address. It shows which signing secrets the repo already has.
- **Android**: makes a new release keystore (PKCS12, RSA 4096) with a random password and saves it, plus a notes file, to a folder you choose. Or use a keystore you already have; Bitting checks the password and lists its keys.
- **App Store Connect**: Team ID, API key ID, Issuer ID and the `.p8` key, for TestFlight uploads and notarizing.
- **Mac Developer ID**: the Application and Installer `.p12` certificates and their password. Bitting opens both to check the password and fills in the Team ID.
- **Remembers Apple files**: imported `.p8`/`.p12` files are copied into Bitting's own storage, so the next repo is two clicks. Copies and a notes file can also go to a backup folder.
- **Review first**: a list of every secret it will set, marking the ones that replace an existing value, then live progress for each.

Secret names match the au12 workflows: [docs/secrets.md](docs/secrets.md).

## Why

Setting up a new app repo meant base64-ing a keystore, a `.p8` and two `.p12`s in Terminal and pasting eleven values into GitHub's web page one at a time. That's slow and easy to get wrong, and the values end up in shell history. Bitting does it in one pass, with the names the workflows expect.

## Screenshots

| Main window | Review |
|---|---|
| <img src="docs/screenshots/main.png" width="400"> | <img src="docs/screenshots/review.png" width="400"> |

## Install

```sh
curl -fsSL https://raw.githubusercontent.com/au12/bitting/main/get.sh | bash
```

It downloads `Bitting.pkg` from the [latest release](https://github.com/au12/bitting/releases/latest) and installs it (asks for your password). Requires macOS 15+.

> v1.0.0 isn't signed or notarized yet, so macOS blocks the `.pkg` if you download it in a browser. The command above installs it without that block. Signed builds are next.

You also need the [GitHub CLI](https://cli.github.com), signed in: `brew install gh && gh auth login`. To make a new Android keystore you need `keytool`, which comes with Android Studio or a JDK (`brew install openjdk`).

## Security

Secret values reach `gh` on standard input and `keytool` through environment variables. They never appear on a command line. Passwords are kept in your login Keychain. More: [docs/security.md](docs/security.md).

## Limits

- Repository secrets only (not environment or organization secrets).
- Only tested in CI so far (build, install, launch). It hasn't been used against a real repo yet.

## Docs

- [Using Bitting](docs/using.md): each section, step by step
- [Secret names](docs/secrets.md): what each secret holds and which workflows read it
- [Security](docs/security.md): where everything is stored
- [Troubleshooting](docs/troubleshooting.md)
- [Development](docs/development.md): building, tests, releases

## Licence

MIT. See [LICENSE](LICENSE).
