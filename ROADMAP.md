# Roadmap

## Shipped

- v1.2.1: Android APK signed with Bitting's own release key.
- v1.2.0: Android app (sign in with GitHub or a fine-grained token, encrypted vault, keystores on the phone, restore from backup folder); Create repo and notes auto-fill on both apps.
- v1.1.0: Developer ID signed and notarized; Schlage-style key icon.
- v1.0.0: repo picker, Android keystore create/use, App Store Connect and Developer ID secrets, Apple file storage and backup, review sheet.

## Ideas

- Move the "Sign in with GitHub" OAuth App from Adam's account to an organization, so the consent screen doesn't name a person.
- Copy all signing secrets from one repo setup to several repos at once.
- Environment secrets (`--env`) for repos that gate releases behind an environment.
- Warn when a Developer ID certificate expires within 60 days.

## Deferred

- Reading secrets back from GitHub: GitHub doesn't allow it, so a "sync" view can only show names and dates.
