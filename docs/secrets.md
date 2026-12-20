# Secret names

Bitting sets repository secrets for GitHub Actions with these names, the ones the au12 workflows read
(Siphon's `android.yml`, `ios.yml` and `mac.yml`, Tidepool's, Tearoff's `apple-sign.sh`).

## Android

| Secret | Value | Read by |
|---|---|---|
| `ANDROID_KEYSTORE_BASE64` | The keystore file, base64 on one line | `android.yml`: `base64 --decode > release.jks` |
| `ANDROID_KEYSTORE_PASSWORD` | Keystore password | Gradle signing config |
| `ANDROID_KEY_ALIAS` | The key's alias | Gradle signing config |
| `ANDROID_KEY_PASSWORD` | Key password (same as the keystore password for PKCS12) | Gradle signing config |

Without these, the au12 Android builds sign with a throwaway key, and that APK can't update an installed copy.

## App Store Connect

| Secret | Value | Read by |
|---|---|---|
| `APPLE_TEAM_ID` | 10-character Team ID | `ios.yml` (TestFlight export) |
| `APPLE_API_KEY_ID` | 10-character key ID (from `AuthKey_<ID>.p8`) | `ios.yml`, `apple-sign.sh` (notarizing) |
| `APPLE_API_ISSUER_ID` | Issuer ID (a UUID, top of the Keys page) | `ios.yml`, `apple-sign.sh` |
| `APPLE_API_KEY_P8` | The `.p8` key, base64 on one line | `ios.yml`, `apple-sign.sh` |

Make the key at App Store Connect → Users and Access → Integrations → App Store Connect API, with the **Admin** role.
With any other role, cloud signing for TestFlight fails with "Cloud signing permission error".

## Mac Developer ID

| Secret | Value | Read by |
|---|---|---|
| `DEVELOPER_ID_APP_P12` | Developer ID Application certificate + key, `.p12`, base64 | `apple-sign.sh setup` |
| `DEVELOPER_ID_INSTALLER_P12` | Developer ID Installer certificate + key, `.p12`, base64 | `apple-sign.sh setup` (signs `.pkg`) |
| `DEVELOPER_ID_P12_PASSWORD` | The password both `.p12` files were exported with | `apple-sign.sh setup` |

Export each from Keychain Access: My Certificates, right-click the certificate (with its private key underneath), Export, `.p12`. Use the same password for both.
