# 0013. Google Play app as a Trusted Web Activity

- Status: superseded by [0016](0016-native-android-app.md) (2026-12-21)
- Date: 2026-12-16
- Amends: [0009](0009-release-order.md) (release 1 adds the Play app), [0010](0010-subscription-rules.md) (Play Billing joins the single subscription)

## Context and problem statement
The owner wants Red je plant in the Google Play Store. Until now the full, mobile-first web app was
the Android app ([0002](0002-web-app-is-full-app.md)), and a native Android app was deferred.

## Decision drivers
- A small team: a third implementation of the care engine, crypto and sync is a large, lasting cost
- Identical behaviour on all platforms
- The web app already works offline and installs on Android
- Google Play rules for payments and new developer accounts

## Considered options
- A. The PWA packaged as a [Trusted Web Activity](https://developer.chrome.com/docs/android/trusted-web-activity) (TWA)
- B. A native Kotlin / Jetpack Compose app that shares specs and data, like the iOS app
- C. A Kotlin Multiplatform app sharing code with iOS (contradicts [0001](0001-two-native-clients.md))

## Decision outcome
Option A. The Play app is a thin Android shell that opens redjeplant.nl full screen in Chrome. All
features, storage and on-device AI come from the web app. Unlike Apple, Google Play accepts web apps
packaged this way. Option B stays open if a TWA ever proves too limited (for example for on-device
identification speed).

- The package is built with [Bubblewrap](https://github.com/GoogleChromeLabs/bubblewrap) from the web
  manifest and lives in `apps/android/`. Signing uses Play App Signing; the upload key never enters the repo.
- `/.well-known/assetlinks.json` (Digital Asset Links) on redjeplant.nl names the app's signing
  certificate fingerprint, so the app runs without a browser bar.
- In release 1.1, sync bought inside the Play app uses Google Play Billing through the Digital Goods
  API and Payment Request API. The server verifies purchases with the Google Play Developer API and
  real-time developer notifications. It is the same single subscription as on the web and iOS.

### Consequences
- One web codebase serves the browser, the installed PWA and the Play app.
- The Play app needs a recent Chrome (or another browser that supports TWAs) on the device.
- A personal Play account must run a closed test with at least 12 testers for 14 days before it
  can publish ([Play Console Help](https://support.google.com/googleplay/android-developer/answer/14151465)).
- The web app must detect the Play context and show Play Billing there instead of Stripe.
