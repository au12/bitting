# Security

## On the way to GitHub

- Bitting runs `gh secret set NAME --repo OWNER/NAME --app actions` and writes the value to its standard input. Values are never
  arguments, so they don't show in `ps`, shell history or crash reports.
- `keytool` gets passwords through `-storepass:env` / `-keypass:env`, not as arguments.
- gh encrypts each value with the repo's public key before it leaves your Mac (GitHub's own scheme). Bitting never reads secrets back;
  GitHub doesn't allow that anyway.

## On your Mac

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

## Removing it

`uninstall.sh` removes the app and its preferences and asks before deleting the imported files and Keychain items. It never touches
keystores or backups in folders you chose.
