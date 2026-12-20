# Security

## Mac

### On the way to GitHub

- Bitting runs `gh secret set NAME --repo OWNER/NAME --app actions` and writes the value to its standard input. Values are never
  arguments, so they don't show in `ps`, shell history or crash reports.
- `keytool` gets passwords through `-storepass:env` / `-keypass:env`, not as arguments.
- gh encrypts each value with the repo's public key before it leaves your Mac (GitHub's own scheme). Bitting never reads secrets back;
  GitHub doesn't allow that anyway.

### On your Mac

| What | Where |
|---|---|
| Imported `.p8` and `.p12` files | `~/Library/Application Support/Bitting/Credentials` (folder `700`, files `600`) |
| `.p12` password | Login Keychain, service `com.au12.bitting`, account `developer-id-p12-password` |
| Each repo's Android keystore path, alias and passwords | Login Keychain, service `com.au12.bitting`, account `android:<owner/name>` |
| Team ID, key ID, Issuer ID, folder choices | App preferences (`defaults read com.au12.bitting`); these aren't secret |
| New keystores and their notes files | The folder you chose (files `600`) |
| Backup copies of Apple files | The folder you chose (files `600`) |

The notes file next to a new keystore holds its password in plain text, because losing that password means you can never update
the app again. Keep that folder private (not in a public or shared sync folder). Turn the notes file off if you'd rather keep the password elsewhere.

`.p12` files are opened in memory only to check the password; nothing is added to your Keychain.

### Removing it

`uninstall.sh` removes the app and its preferences and asks before deleting the imported files and Keychain items. It never touches
keystores or backups in folders you chose.

## Android

### On the way to GitHub

- Bitting fetches the repo's public key and encrypts each value on the phone with libsodium's sealed box (X25519 +
  XSalsa20-Poly1305), exactly as GitHub's API requires, then sends only the encrypted value over HTTPS. The
  implementation is checked byte for byte against libsodium in the tests.
- HTTPS only (plain HTTP is refused by the app's network settings), trusting only the system's certificate
  authorities.
- The debug log records which GitHub call was made and what status came back, never a value, token or password.

### On the phone

| What | Where |
|---|---|
| GitHub sign-in (token) | Bitting's private storage, encrypted |
| Imported `.p8` and `.p12` files, and the `.p12` password | Bitting's private storage, encrypted |
| Each repo's keystore, alias and passwords (after a successful upload) | Bitting's private storage, encrypted |
| Team ID, key ID, Issuer ID, folder choices | App preferences; these aren't secret |
| New keystores and their notes files | The folder you chose (through Android's folder picker) |
| Backup copies of Apple files and `Apple signing.txt` | The folder you chose |

"Encrypted" means AES-256-GCM, each item in its own file, under a key generated inside Android's hardware-backed
keystore. The key can't be exported, so the files are useless off this phone. That's also why nothing is included
in Android's cloud backup or phone-to-phone transfer: keep your keystores and Apple backup folders backed up
yourself.

Bitting only sees the folders you picked; it asks for no storage permission.

**Unlock** (on by default) asks for your fingerprint, face or screen lock when Bitting opens and after 3 minutes in
the background. **Hide from screenshots** (on by default) blocks screen captures and blanks Bitting in the recent-apps
view. Copied passwords are marked sensitive (Android 13+ hides them in the clipboard preview) and cleared after a
minute.

A fine-grained token made from Bitting's link can change secrets and administer repos (Administration: write is
what creating repos needs; it can also delete them). "Sign in with GitHub" gets the `repo` scope. Either way, keep the
lock on, and revoke the token on GitHub if you lose the phone.

### Removing it

Settings → **Delete everything stored in Bitting** wipes the sign-in, Apple files, passwords and saved keystores.
Uninstalling does the same. Files in your folders are never touched.
