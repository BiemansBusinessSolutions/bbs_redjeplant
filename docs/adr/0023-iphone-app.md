# ADR 0023: How the iPhone app is built

- **Status:** accepted
- **Date:** 2026-12-24

The iPhone app is native SwiftUI for iOS 26 and later ([ADR 0001](0001-two-native-clients.md), [ADR 0007](0007-minimum-ios-26.md)). It was built before there was a paid Apple
account or a Mac at hand, and after the Android app. That changed some choices of the first plan.

## Decision
- **As much as possible in a package without screens** (`RJPCore`), which also builds on Linux. The shared conformance vectors run there, and on a Mac in CI.
- **Our own thin layer on SQLite** instead of GRDB. The queries and migrations are shared with the other apps, so an ORM or observation layer adds little.
- **ONNX Runtime 1.23** instead of Core ML. The site, Android and the iPhone then use the same model file and vectors, with the measured limits of
  `shared/identification`, and a new model needs no conversion. 1.23 for the reason in [ADR 0018](0018-onnx-runtime-on-android.md). It comes from Microsoft's NuGet package, with a fixed checksum: the server for CocoaPods has no valid certificate any more.
- **ML-DSA-65 from CryptoKit** checks the signature of the plant data.
- **libsodium** for sync, through swift-sodium ([ADR 0022](0022-sync-with-a-plant-code.md)). The plant code and keys are in the keychain, readable after the first unlock and only on this device.
- **Reminders are planned ahead.** iOS gives no moment to work out each morning what is due, so the app plans the notifications of the coming days, again after every change. With sync on, it also asks for a
  round in the background each day.
- **StoreKit 2** for the subscription, without a library in between.
- **Texts and data are put in at build time** from the Android app, the site and `shared`, by one script.

## Consequences
- The app has the runtime (about 15 MB) that Core ML would not need. Recognition runs on the processor.
- Notifications can be behind on what happened on another device when iOS gave the app no time in the background.
- Texts in the Android app are also texts of the iPhone app. `resources.py --check` in the build finds one that is missing.
- The user's data is not in the iCloud backup. A backup file or sync brings it to a new phone, as on Android.
