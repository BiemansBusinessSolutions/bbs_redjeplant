# 0016. A native Android app (Kotlin + Jetpack Compose) replaces the Trusted Web Activity

- Status: accepted
- Date: 2026-12-21
- Supersedes: [0013](0013-android-trusted-web-activity.md)
- Amended by: [0018](0018-onnx-runtime-on-android.md) (ONNX Runtime instead of LiteRT)
- Amends: [0001](0001-two-native-clients.md) (three clients share specs and data), [0006](0006-technology-stack.md) (Android stack), [0010](0010-subscription-rules.md) (Play Billing Library instead of the Digital Goods API)

## Context and problem statement
[ADR 0013](0013-android-trusted-web-activity.md) put the web app in Google Play as a Trusted Web
Activity (TWA), so that one codebase served the browser and Android. It left a native app open "if a
TWA ever proves too limited". The owner prefers a native Android app: a TWA feels like a website,
cannot schedule reliable watering reminders while the app is closed, has no home-screen widgets, and
runs the camera and the on-device identification model ([ADR 0015](0015-on-device-identification-model.md))
through the browser. The iPhone app is already native SwiftUI ([ADR 0001](0001-two-native-clients.md)),
so a native Android app gives both stores the same kind of product.

## Decision drivers
- Native feel on Android: navigation, back gesture, Material 3, dynamic colour
- Reliable local reminders while the app is closed (WorkManager, exact alarms not needed)
- Fast camera and on-device identification (LiteRT with GPU/NNAPI delegates)
- Identical behaviour on all platforms, kept honest by `shared/` and the conformance vectors
- The cost of a third implementation of the care engine, crypto and sync
- The Play package name `nl.redjeplant.app` is permanent and must carry over

## Considered options
- A. Keep the TWA ([ADR 0013](0013-android-trusted-web-activity.md))
- B. Native Kotlin + Jetpack Compose, sharing specs and data like the iOS app
- C. Kotlin Multiplatform sharing code with iOS (contradicts [0001](0001-two-native-clients.md): iOS stays plain Swift)
- D. Launch the TWA first and swap in the native app later under the same package name

## Decision outcome
Option B (decided by the owner on 2026-12-21). The native app replaces the TWA in `apps/android/`, keeps
the package name `nl.redjeplant.app`, and is the Play app from its first release. Option D was offered and
not chosen: the Play account is not ready yet, so the TWA would not have shipped much earlier.

- **Language and UI:** Kotlin, Jetpack Compose, Material 3. Minimum Android 10 (API 29), target the
  current API level. Dutch-first strings in Android resources, generated from the same i18n keys.
- **Modules:** `core` is plain Kotlin on the JVM (IDs, care engine, plant-DB verification, the
  migration runner, queries), so the conformance vectors run as fast unit tests without an emulator.
  `app` is the Android application (Compose UI, storage files, notifications, camera).
- **SQLite:** the [bundled SQLite driver](https://developer.android.com/kotlin/multiplatform/sqlite)
  (`androidx.sqlite:sqlite-bundled`), not the system SQLite. The shared schemas use `STRICT` tables
  (SQLite 3.37+) and the plant DB uses FTS5 with the trigram tokenizer (3.34+); the system SQLite on
  Android 10–12 is older and FTS5 is not guaranteed. Bundling gives every device, and the JVM tests,
  the same SQLite version. The user DB runs the files in `shared/user-db/migrations/` unchanged.
- **Plant DB:** the app bundles the latest signed release (`plant.db`, `manifest.json`, `manifest.sig`).
  The build fetches it from GitHub Releases and checks it with `data/pipeline/verify.sh`; the app checks
  the ML-DSA-65 signature (Bouncy Castle) and the SHA-384 again before first use. Newer releases are
  downloaded in the background later, verified the same way.
- **Care engine:** a Kotlin port of `packages/care-engine` with its own evaluator for the JsonLogic
  subset in `shared/care-rules/README.md`. It must pass every vector in `shared/conformance/care-engine/`
  and `shared/conformance/ids/` in CI, like the Swift port.
- **Identification:** the student model from [ADR 0015](0015-on-device-identification-model.md),
  exported to [LiteRT](https://ai.google.dev/edge/litert) (TFLite) next to ONNX and Core ML.
- **Payments (release 1.1):** sync bought inside the app uses the
  [Play Billing Library](https://developer.android.com/google/play/billing); the server verifies
  purchases with the Google Play Developer API and real-time developer notifications. It stays the one
  subscription for all platforms ([ADR 0010](0010-subscription-rules.md)).
- **Signing and CI:** unchanged from the TWA: Play App Signing holds the app signing key, the upload
  key lives only in the GitHub environment `play`, and `ci-android` builds the app bundle (AAB).
  Digital Asset Links (`assetlinks.json`) are no longer needed, because nothing is shown from the site.

### Consequences
- Three implementations of the care engine, and later crypto and sync (web, iOS, Android). Mitigated
  by `shared/` contracts and conformance vectors that every client must pass in CI.
- Every user-facing feature is built three times. Each phase plan lists the Android work next to web and iOS.
- The web app's Play detection (`src/lib/pwa/play.ts`) and the Digital Goods API plan are no longer needed;
  they can be removed once the TWA is gone from Play (it was never published).
- The Play launch waits until the native app reaches parity with the web MVP.
- A personal Play account would still need the closed test; the organization account (decided
  2026-12-18) is exempt either way.
