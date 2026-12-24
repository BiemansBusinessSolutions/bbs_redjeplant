# iPhone app

The native iPhone app of Red je plant: Swift 6 and SwiftUI, iOS 26 and later. It does what the Android app does, with the same data, rules and texts.
Why it is built this way: [ADR 0023](../../docs/adr/0023-iphone-app.md).

## Building

You need a Mac with Xcode 26.6 or later and the [GitHub CLI](https://cli.github.com/).

```sh
bash scripts/fetch-releases.sh   # plant data, recognition model and ONNX Runtime, checked against their sums
open RedJePlant.xcodeproj
```

| Folder | What |
|---|---|
| `Packages/RJPCore` | Everything without a screen: databases, care rules, reminders, backup, signature check, sync. Runs and is tested on Linux too |
| `Packages/RJPVision` | Recognising plants and cutting out photos, with ONNX Runtime |
| `RedJePlant` | The app |
| `RedJePlantUITests` | One round through the app, with a picture of every screen |
| `Resources` | Texts and licences that only this app has |
| `scripts/resources.py` | Puts the shared data in the app at every build. `--check` only looks whether every text exists |

Texts come from the Android app (`strings.xml`), the site (`sync.*` and `pay.*`), `shared/i18n` and `Resources/strings`, in that order of use: a text is written once.

```sh
swift test --package-path Packages/RJPCore   # on Linux: apt install libsodium-dev libsqlite3-dev
```

`ci-ios` runs these tests, builds the app and makes the round. Its pictures are in the artifact `round-through-the-app`. The round starts the app with `-fakeSync`: a sync
server in memory that is only in debug builds.

## Paying through Apple

The app side is ready. The server side is not built: it needs keys from the paid Apple account. Until it is, the app says that sync can't be paid for yet, and shows no button to pay.
How a payment belongs to a garden, for all shops: [sync spec §6](../../shared/sync/SPEC.md).

1. The app asks `GET /v1/billing/apple`, with the `Authorization` header of the garden. Only the answer `{"ready": true}` makes it offer the subscription.
2. It opens Apple's payment sheet with the garden's `billing_ref` as `appAccountToken`. Apple gets nothing else from us.
3. It sends what Apple signed: `POST /v1/billing/apple` `{transaction, move}`. `transaction` is the JWS of StoreKit 2.
4. The server checks the signature up to Apple's root certificate, the bundle id, the product and the environment, asks the App Store Server API about the subscription, and connects its
   `originalTransactionId` to the garden. The answer is `{subscription}`, as in `GET /v1/sync/garden`.
5. Only then the app finishes the transaction. Until then Apple gives it to the app again at every start.

| Error | Means |
|---|---|
| `409 other_garden` | The subscription pays for another garden. With `move: true` it moves here; the app only sends that when the user chooses it |
| `409 has_subscription` | This garden is paid for in another way. Apple does not pay back by itself, so the app says to cancel |
| `404 unknown_purchase`, `503 apple_unavailable`, `503 not_configured` | The app tries again later |

An `appAccountToken` that is not this garden's is no error by itself: a garden with a new code keeps its `billing_ref`, but one that was deleted does not.

## After paying the Apple fee

1. **Account:** enrol as an organisation, then sign the Paid Apps agreement and fill in bank and tax details. Join the
   [Small Business Program](https://developer.apple.com/app-store/small-business-program/) (15% instead of 30%).
2. **Trader details** for the EU (Digital Services Act). Apple shows them on the store page.
3. **App:** make the app in App Store Connect with the bundle id `nl.redjeplant.app`. Choose the team in Xcode under Signing & Capabilities.
4. **Links:** switch on Associated Domains with `applinks:redjeplant.nl`, and serve `/.well-known/apple-app-site-association` for `/sync`. Then the QR code opens the app. Without it, the
   scanner in the app reads the code as well.
5. **Subscription:** a group with the product `nl.redjeplant.app.sync.monthly`, one month, at the price of the site. The app shows the price that is set there.
6. **Server:** an In-App Purchase key for the App Store Server API, and the endpoint above. Keys stay on the server, never in this repository.
7. **Privacy label:** purchases, not linked to the user, for how the app works; `RedJePlant/PrivacyInfo.xcprivacy` says the same. Plants and photos in sync are encrypted before they leave the phone
   and we can't read them, so they are not collected in [Apple's sense](https://developer.apple.com/app-store/app-privacy-details/). Add paying through Apple to the privacy page of the site.
8. **Encryption:** the app uses standard algorithms outside those of iOS (libsodium, ML-DSA). Answer the export questions in App Store Connect once, and then put the answer in `Info.plist`.
9. **Try it on a real iPhone** through TestFlight before the review: camera, recognition speed, notifications, paying in the sandbox, VoiceOver.
