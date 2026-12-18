# Red je plant for Google Play

A thin Android shell that opens https://redjeplant.nl full screen as a
[Trusted Web Activity](https://developer.chrome.com/docs/android/trusted-web-activity) (ADR 0013).
All features come from the web app; there is no app logic here.

- Package name: `nl.redjeplant.app` (permanent).
- Generated with [Bubblewrap](https://github.com/GoogleChromeLabs/bubblewrap) 1.28.1 from
  `apps/web/static/manifest.webmanifest`; the settings are in `twa-manifest.json`. Targets API 36.
- Two changes by hand in `app/build.gradle`: the version code comes from `RJP_VERSION_CODE`, and the
  release build is signed with the upload key from `RJP_UPLOAD_KEYSTORE`, `RJP_UPLOAD_KEYSTORE_PASSWORD`,
  `RJP_UPLOAD_KEY_ALIAS` and `RJP_UPLOAD_KEY_PASSWORD` when they are set. `bubblewrap update`
  regenerates that file, so re-apply both after an update.
- The Gradle wrapper jar is the official one for the Gradle version in `gradle-wrapper.properties`
  (Bubblewrap ships an older jar); CI checks it against Gradle's published checksum.
- Play App Signing holds the app signing key. The upload key lives only in GitHub secrets (environment
  `play`) and in the owner's password manager, never in this repo.

## Build

CI (`.github/workflows/ci-android.yml`) builds `app-release.aab` on every pull request that touches this
folder (unsigned) and on `main` (signed with the upload key once the secrets exist), and keeps it as a
workflow artifact for upload to Play Console.

Locally, with JDK 17+ and the Android SDK (`ANDROID_HOME`): `./gradlew bundleRelease`.

## Digital Asset Links

The app runs without a browser bar only when https://redjeplant.nl/.well-known/assetlinks.json lists
`nl.redjeplant.app` with the SHA-256 fingerprints of the Play app signing key and the upload key.
That file is added once Play Console shows the fingerprints.
