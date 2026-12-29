# Red je plant for Android

The native Android app for Google Play: Kotlin, Jetpack Compose and Material 3
([ADR 0016](../../docs/adr/0016-native-android-app.md), which replaced the Trusted Web Activity of ADR 0013).
Like the iOS app, it shares specifications and data with the other apps through [`shared/`](../../shared), not code.

- Package name: `nl.redjeplant.app` (permanent). Minimum Android 10 (API 29), target API 37.
- Status and the remaining slices: [docs/PLAN.md, Phase 3B](../../docs/PLAN.md).

## Layout

| Module | What | Tests |
|---|---|---|
| `core/` | Plain Kotlin on the JVM: UUIDv5/v7 (`ids`), the care engine and its JsonLogic evaluator (`care`), plant-DB verification and queries (`plantdb`), comparing a photo with every plant (`identify`), the plant drawings (`draw`), the plant check (`check`), the user-DB migration runner and the repository for plants, the care log and reminders (`userdb`) | `./gradlew :core:test`: every vector in `shared/conformance/`, the shared migrations on the bundled SQLite, ML-DSA-65 verification of a real signed release, search on the real plant DB |
| `app/` | The Android app: Compose UI, storage, reminder notifications (`reminders`), and running the identification model | `./gradlew :app:connectedDebugAndroidTest` on a device or emulator |

`core` reads `shared/` directly in its tests, and the app build copies the care rules, the user-DB migrations
(with `migrations.lock.json`) and the plant-DB public key from `shared/` into the app's assets. Nothing from
`shared/` is copied into this folder, so there is one source of truth.

## Data

- **SQLite:** the bundled SQLite driver (`androidx.sqlite:sqlite-bundled`) for both databases, so every
  Android version (and the JVM tests) gets the same SQLite with `STRICT` tables and FTS5 trigram search.
- **Plant DB:** the build bundles the newest signed release from GitHub Releases
  (`scripts/fetch-plant-db.sh`, into the git-ignored `plant-db/`). On first use the app checks the ML-DSA-65
  signature over `manifest.json`, copies `plant.db` into no-backup storage under its SHA-384, and checks the
  size and SHA-384 of the copy; it checks the copy again on every start.
  When it comes on the screen, at most once a day, the app looks for a newer release on the site and uses it from its next start
  (`PlantDbUpdater`, [ADR 0021](../../docs/adr/0021-plant-data-updates-on-android.md)).
  The thumbnails of all plants come from the same release; the script checks them against `images.json`.
- **Identification:** the model of [`shared/identification/model.json`](../../shared/identification/README.md)
  (`scripts/fetch-id-model.sh`, into the git-ignored `id-model/`). The photo comes from the phone's camera app or photo
  picker. Android opens the camera app only with the camera permission, because the app has that for scanning QR codes (`withCamera`). It stays in the cache until the user leaves the result. ONNX Runtime must stay
  at 1.23: from 1.31 it reports usage to Microsoft ([ADR 0018](../../docs/adr/0018-onnx-runtime-on-android.md)).
- **User DB:** created by the files in `shared/user-db/migrations/`, each checked against
  `migrations.lock.json` before it runs. Bookkeeping is in the table `rjp_migrations`.
- **No cloud backup:** Android Auto Backup and device transfer are off for all app data (charter: local-first).
  Users move their data with encrypted sync. The rows that come in are checked first; `shared/conformance/sync/rows.json` has
  rows that every app must accept and rows that every app must refuse.
- **Network:** the app fetches two things from redjeplant.nl: newer plant data (above), and `/v1/legal` when Settings opens,
  to show who makes it (charter §3.5). The last copy of that is kept for offline use.
- **Licences:** Settings lists the software in the app; the texts are in `assets/licences/`. A new dependency under
  another licence needs a line in `SettingsScreen.kt` (`SOFTWARE`).

## Reminders

Switching on a reminder starts a daily WorkManager check around 9:00 local time (`ReminderWorker`). It reads the
reminders from the user DB, shows one notification with everything that is due, and plans the next check; without
reminders it stops. Code that adds reminders another way (such as an import) must call `ReminderWorker.start` too.
Android 13+ asks for permission when the first reminder goes on.

## Sync

The rules are in [`shared/sync/SPEC.md`](../../shared/sync/SPEC.md). Encryption, merging and one round are in `core` (`sync/`, `userdb/SyncStore.kt`); `app` has when a round runs
(`sync/SyncManager.kt`) and the screen (`ui/sync/`). They are ports of `apps/web/src/lib/sync/`, so change both.

- A round runs when the app opens, a few seconds after a change, when the app closes with something unsent (WorkManager), and before the daily reminders.
- The plant code is in the user DB, encrypted with a key in the Android Keystore. When a phone loses that key, the app asks for the code again.
- The settings only show sync when the server has it. A new plant code can only be made when the server can check purchases (`GET /v1/billing/google`).
- The link in the QR code opens the app because [`assetlinks.json`](../web/static/.well-known/assetlinks.json) on the site names the SHA-256 of the app signing keys: the current one
  (classical and post-quantum) and the one before it (Play Console, App signing). When a key changes, change that file too. A debug build is not in it, so there the link opens the site.

## Paying for sync

`billing/` has the [Play Billing Library](https://developer.android.com/google/play/billing), and what the app tells the server about a purchase:
[GOOGLE_PLAY.md](../../server/GOOGLE_PLAY.md). It only connects to Google Play while `SubscribeBlock` is on the screen. The tests play the shop:
`./gradlew :app:testDebugUnitTest --tests '*billing*'`.

## Design

The app looks like the website ([drawn-plants.md](../../docs/design/drawn-plants.md)). Colours are generated at build time
from `shared/design-tokens/tokens.json` (`Rjp.colours`). `core/draw` makes the same drawings as the web app, from
`shared/drawings/recipes.json`; the vectors in `shared/conformance/drawings/` keep the two identical. `Plant()` shows one.
The font is Rethink Sans (OFL, licence in `assets/licences/`). The launcher icon is `apps/web/icons/icon-maskable.svg`
as a vector drawable; change both together.

`./gradlew :app:testDebugUnitTest` runs the whole app on the computer (Robolectric) and leaves pictures of every screen,
in Dutch, English, French, German, dark and with large text, in `app/build/screenshots/`. They are to look at; nothing compares them, and CI does not run them.
With `RJP_PLANT_DB=<path of a plant.db>` they show plant data that is not released yet.

The images and form answers for Google Play are in [`store/`](store/README.md).

## Strings

Android 13+ offers the app's languages in its own settings (`res/xml/locales_config.xml`).
Dutch is the default (`res/values/`), the others are in `res/values-en/`, `-fr/` and `-de/`. Keys follow the web app's i18n keys
(dots become underscores) so translations stay recognisable across apps. The care vocabulary (care events,
causes, actions, symptoms) is generated at build time from `shared/i18n/domain.<lang>.json`. The questions and advice of
the plant check are an asset, copied from `shared/i18n/checks.<lang>.json`; downloaded plant data brings its own.

## Build

With JDK 17 or 21, the Android SDK (`sdk.dir` in `local.properties` or `ANDROID_HOME`) and `gh`:

```sh
bash scripts/fetch-plant-db.sh   # once, and again for a newer plant-DB release
bash scripts/fetch-id-model.sh   # once, and again when shared/identification/model.json changes
./gradlew :core:test             # fast, no emulator
./gradlew :app:assembleDebug     # app/build/outputs/apk/debug/app-debug.apk
./gradlew :app:bundleRelease     # app/build/outputs/bundle/release/app-release.aab
```

CI (`.github/workflows/ci-android.yml`) runs the core tests, a smoke test on an emulator, and builds the AAB.
On `main` the bundle is signed with the upload key from the GitHub environment `play`
(`PLAY_UPLOAD_KEYSTORE_BASE64`, `PLAY_UPLOAD_KEYSTORE_PASSWORD`, `PLAY_UPLOAD_KEY_ALIAS`,
`PLAY_UPLOAD_KEY_PASSWORD`) once those secrets exist. Play App Signing holds the app signing key; the upload key
never enters this repo. The version code is the CI run number.

The Gradle wrapper jar is the official one for the Gradle version in `gradle-wrapper.properties`; CI checks
it against Gradle's published checksum.
