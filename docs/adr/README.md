# Architecture Decision Records

Format: [MADR](https://adr.github.io/madr/). Template: [0000-template.md](0000-template.md).

| # | Decision | Status |
|---|----------|--------|
| [0001](0001-two-native-clients.md) | Two native clients sharing specifications and data | accepted |
| [0002](0002-web-app-is-full-app.md) | The web app is a full, mobile-first app | accepted |
| [0003](0003-identifiers.md) | UUIDv7 for user data, UUIDv5 for plant data, random values for secrets | accepted |
| [0004](0004-crypto-libsodium-symmetric.md) | libsodium everywhere; symmetric-only encryption of user data | accepted |
| [0005](0005-care-rules-jsonlogic.md) | Care rules as JsonLogic data over a shared facts object | accepted |
| [0006](0006-technology-stack.md) | Technology stack | accepted |
| [0007](0007-minimum-ios-26.md) | Minimum iOS version 26 | accepted |
| [0008](0008-launch-content.md) | Launch content: 200–300 common plants, owner-reviewed | accepted |
| [0009](0009-release-order.md) | Release 1 local-only, release 1.1 sync | accepted |
| [0010](0010-subscription-rules.md) | One subscription for all platforms | accepted |
| [0011](0011-no-scraping.md) | No scraping; open data sources only | accepted |
| [0012](0012-monorepo.md) | One repository (monorepo) | accepted |
| [0013](0013-android-trusted-web-activity.md) | Google Play app as a Trusted Web Activity | superseded by 0016 |
| [0014](0014-reference-photos.md) | Reference photos: open-licensed, garden-centre look, self-hosted WebP | accepted |
| [0015](0015-on-device-identification-model.md) | On-device identification: a compact student distilled from BioCLIP 2 | accepted |
| [0016](0016-native-android-app.md) | A native Android app (Kotlin + Jetpack Compose) replaces the Trusted Web Activity | accepted |
| [0017](0017-on-device-identification-only.md) | Identification only on the device, all plants for everyone, optional photo packs | accepted |
| [0018](0018-onnx-runtime-on-android.md) | ONNX Runtime instead of LiteRT on Android | accepted |
| [0019](0019-plant-check-routes.md) | The plant check ships as ready-made question routes | accepted |
| [0020](0020-plant-cutouts.md) | Cutting a plant out of its photo with MobileSAM | accepted |
| [0021](0021-plant-data-updates-on-android.md) | The Android app fetches newer plant data itself | accepted |
| [0022](0022-sync-with-a-plant-code.md) | Sync with a plant code instead of an account | accepted |
| [0023](0023-iphone-app.md) | How the iPhone app is built | accepted |
| [0024](0024-plant-gallery.md) | More photos per plant, ordered by likes without accounts | accepted |
| [0025](0025-devices-and-reversed-qr.md) | A list of devices, and a QR code on the new device | accepted |
