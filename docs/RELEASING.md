# Releasing

1. Change `version.txt`, for example to `1.2.0`. Minor and patch numbers go up to 99.
2. Push it to `master`.

The [Release workflow](../.github/workflows/release.yml) then tests, builds and signs the app and
publishes a GitHub release with two files:

- `Ribbon.apk`
- `version.json`, with the version and the APK's SHA-256. Installed copies read this file to find updates.

Ribbon reads both from `releases/latest/download/`, so a release marked as a pre-release isn't offered.

## The signing key

Android accepts an update only if it is signed with the same key as the installed app. If the key is
lost, everyone has to uninstall Ribbon before they can install a new version. Keep a backup outside GitHub.

The workflow expects one repository secret, `RIBBON_SIGNING`: the keystore password, a space, and
the keystore in base64. The key's alias is `ribbon`.

    printf '%s %s' "$PASSWORD" "$(base64 -w0 ribbon.jks)" | gh secret set RIBBON_SIGNING

It also checks the certificate's fingerprint (`CERTIFICATE_SHA256` in the workflow), so a release
with the wrong key is never published.

## In your own fork

Create your own key, then change `CERTIFICATE_SHA256` in the workflow, and in `app/build.gradle` the
`applicationId` and the update address (`UPDATES`).

To sign a build on your own computer:

    RIBBON_KEYSTORE=/path/to/ribbon.jks RIBBON_KEYSTORE_PASSWORD=... ./gradlew assembleRelease
