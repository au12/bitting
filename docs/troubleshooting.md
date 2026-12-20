# Troubleshooting

**"GitHub CLI isn't installed"**: `brew install gh`, then click **Check Again**. Bitting looks in `/opt/homebrew/bin`,
`/usr/local/bin` and your login shell's PATH.

**"GitHub CLI isn't signed in"**: run `gh auth login` in Terminal, then **Check Again**.

**"Can't see owner/name"**: the name is wrong, or your gh login can't administer that repo. Setting secrets needs admin
(or the `repo` scope on a classic token).

**"keytool wasn't found"**: install Android Studio, or `brew install openjdk`. Bitting checks `java_home`, Android Studio's
bundled JDK and Homebrew's openjdk.

**"Wrong password" on a keystore**: for old JKS keystores the store and key passwords can differ. Check uses the store password;
put the key password in its own field.

**".p12: no private key"**: the certificate was exported without its key. In Keychain Access, open My Certificates, expand the
certificate so the key shows underneath, and export the certificate row.

**"The application file holds Apple Development…"**: you picked a development certificate. CI signing needs a
*Developer ID Application* and a *Developer ID Installer* certificate.

**TestFlight upload says "Cloud signing permission error"**: the App Store Connect key needs the Admin role. Make a new key with
Admin, import it, and add the secrets again.
