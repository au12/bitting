# Using Bitting

## 1. Pick the repo

Type `owner/name`, paste a GitHub address, or choose from the menu (your repos, most recently pushed first).
Press Return or the reload button. The line underneath says how many of the eleven signing secrets the repo has, and
each section shows its secrets as chips: a green check means the repo already has it.

Switch any section off if the app doesn't need it (a Mac-only app has no Android section, for instance).

**A repo that doesn't exist yet:** type it (`au12/NewApp`) and Bitting checks GitHub. If it isn't there and the owner
is you or one of your organizations, Bitting offers to create it, empty (no README) and Public or Private, then
loads it so you can add its secrets straight away.

## 2. Android

**Create a new one** (a new app):

1. Choose **Save to**: the folder where keystores live. Bitting remembers it.
2. The alias and certificate name come from the repo name; change them if you like.
3. The password is random (28 letters and digits). Show, regenerate or copy it with the buttons.
4. Leave **Save a notes file** on. It writes `<Repo>-release.txt` beside `<Repo>-release.jks` with the alias and password.

The keystore is made when you click **Add Secrets**, just before the upload. If a file with that name is already in the
folder, Bitting won't overwrite it and offers **Use That One**. If the repo already has a keystore on GitHub, Bitting
warns in red: a new key means people's installed copies can't update to builds signed with it.

**Use one I have** (an app that's already signed):

1. Choose the `.jks` or `.keystore`. If its notes file (from either Bitting app) is next to it, the alias and
   passwords fill in by themselves.
2. Enter its password if needed and click **Check**. Bitting lists the keys and picks the alias.
3. Fill in the key password only if it differs from the keystore password (old JKS keystores can have two).

Either way, Bitting remembers the keystore and passwords for that repo (in the Keychain), so next time you pick
the repo it's already filled in.

> Keep the keystore and its notes file backed up. Every update of the app must be signed with that exact key.

## 3. App Store Connect

Enter the Team ID and Issuer ID, then **Import…** the `.p8` key. The key ID is read from the file name
(`AuthKey_<ID>.p8`). The file is **copied** into Bitting's storage; your original stays where it was.
These are kept for every repo, so after the first time there's nothing to do but leave the section on.

## 4. Mac Developer ID

**Import…** the Application and Installer `.p12` files and type their password. Bitting opens both to check the password and
that each is the right kind of certificate, and fills in the Team ID if it's empty. The password is kept in your Keychain.

## 5. Apple file backup

Choose **Keep copies in** to have Bitting copy the `.p8`, both `.p12` files and `Apple signing.txt` (Team ID, key ID,
Issuer ID, file names; no password) to that folder. It does this on import, after each upload, and when you click **Save Now**.

## 6. Review and add

The bottom bar says what's still missing, or how many secrets are ready. **Review & Add…** (⌘↩) lists every secret, marks
the ones that will replace an existing value, and **Add Secrets** sets them one by one with a tick or the error from gh.

## On Android

The phone app works the same way; see [Bitting on Android](android.md) for sign-in, folders and importing Apple
files there.
