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

## Android

**"This sign-in can't change secrets on …"**: a fine-grained token needs **Secrets: Read and write** and must
include the repo (choose All repositories when you make it). Make a new token from the link on the sign-in screen.

**"This sign-in can't create repos"**: a fine-grained token also needs **Administration: Read and write** on All
repositories. The link on the sign-in screen asks for it.

**"GitHub didn't accept the sign-in"**: the token expired or was revoked. Home shows **Sign in again**.

**Sign in with GitHub says Device Flow isn't turned on**: the OAuth App behind this build needs **Enable Device Flow**
ticked in its settings on GitHub. The token option works meanwhile.

**A folder stopped working**: Android drops access when a folder is moved or the app that provides it is removed.
Choose it again in Settings → Folders.

**"Some items stored in Bitting couldn't be opened"**: the phone's keystore was reset (for example after removing the
screen lock on some phones), so Bitting's encrypted items can't be read. Import the Apple files again (Restore from
a backup folder does it in one step) and sign in again.

**Anything else**: Settings → Keep a debug log, try again, then Share the log and send the file.
