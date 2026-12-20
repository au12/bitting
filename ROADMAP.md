# Roadmap

## Shipped

- v1.1.0: Developer ID signed and notarized; Schlage-style key icon.
- v1.0.0: repo picker, Android keystore create/use, App Store Connect and Developer ID secrets, Apple file storage and backup, review sheet.

## Ideas

- Move the "Sign in with GitHub" OAuth App from Adam's account to an organization, so the consent screen doesn't name a person.
- Copy all signing secrets from one repo setup to several repos at once.
- Environment secrets (`--env`) for repos that gate releases behind an environment.
- Warn when a Developer ID certificate expires within 60 days.

## Deferred

- Reading secrets back from GitHub: GitHub doesn't allow it, so a "sync" view can only show names and dates.
