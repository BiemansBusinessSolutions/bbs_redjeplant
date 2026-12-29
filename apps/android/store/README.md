# Google Play

What the store entry needs, next to the texts that are kept in Play Console.

## Images

Per language (`nl/`, `en/`, `fr/`, `de/`): `feature-graphic.png` (1024 × 500) and seven phone screenshots (1080 × 1920), in the order to
upload them. `icon-512.png` is the store icon. They are made from the app itself; after a visible change, make them again:

```sh
./gradlew :app:testDebugUnitTest --tests '*ScreenshotTest*store*'
node scripts/store-images.mjs
```

A store image has no room for a photographer's name, so every photo in it must be CC0, also those of the plants the app
shows next to it. `papaver.jpg` (iNaturalist [62973896](https://www.inaturalist.org/photos/62973896)) is chosen for that.
Check it again when the reference photo of Papaver orientale or Papaver rhoeas changes.

## Data safety form

Two sets of answers, by [Google's definitions](https://support.google.com/googleplay/android-developer/answer/10787469).

**Up to version 0.1** (build 82), checked 2026-12-23: nothing is collected or shared.

**From version 1.0.0, the first with sync** (checked 2026-12-28). Put these in Play Console together with that release, not earlier.

| Question | Answer | Why |
|---|---|---|
| Does the app collect or share any of the required user data types? | Yes | Paying for sync, see below. |
| Is all of it encrypted in transit? | Yes | HTTPS only (`usesCleartextTraffic="false"`). |
| Can users ask for their data to be deleted? | Yes | Settings, Sync, "Delete everything from the server"; and by email. |
| Financial info: Purchase history | Collected, not shared, optional, for app functionality | The server keeps the purchase token and until when is paid (`server/GOOGLE_PLAY.md`). |
| Personal info: User IDs | Collected, not shared, optional, for app functionality | A random number per garden goes along with the purchase, and Google shows it to us with the order. |
| Device or other IDs | Collected, not shared, optional, for app functionality | With sync, every device has a random id, so that it can be removed from the list ([ADR 0025](../../../docs/adr/0025-devices-and-reversed-qr.md)). |
| App activity: Other user-generated content | Collected, not shared, optional, for app functionality | A like or dislike of a photo in the plant guide. The server keeps it with a random number that is another one for every photo. |
| Everything else | Not collected | See below. |
| Privacy policy | https://redjeplant.nl/privacy.html | Also linked in the app: Settings, under About. |

- **Plants, photos, log and reminders** go to the server only with sync, encrypted with a key that the server never gets
  ([sync spec](../../../shared/sync/SPEC.md)). By Google's rules, data that only the user can read because of end-to-end encryption is not declared.
- **Payment details** go straight to Google Play. The app never sees them, so Google does not ask for them here.
- Without sync, the app only gets files from https://redjeplant.nl: `/v1/legal` and whether there is sync when Settings opens, newer plant data
  (`/data/plant-db/`) when the app opens, at most once a day, and the photos of a plant and their scores (`/data/plant-images/`,
  `/data/gallery/`, `/v1/gallery/`) when the user opens them. The requests carry no user data. The server
  sees the IP address, as with any request; it is not used to find a location or to follow anyone, so it is not declared.
- A photo to identify a plant is compared on the phone, and deleted when the user leaves the result. It comes from the
  camera app or Android's photo picker. What the camera sees while scanning a QR code (CameraX, ZXing) is read on the phone and not kept. ONNX Runtime 1.23 sends nothing (ADR 0018).
- Android's own backup is off (`allowBackup`, `data_extraction_rules.xml`).

Permissions in the release: `INTERNET` (the requests above), `POST_NOTIFICATIONS` (reminders, asked when the first one goes
on), `CAMERA` (scanning a QR code and taking a photo, asked at the first tap), `com.android.vending.BILLING` (paying for sync), and what WorkManager adds for the daily check (`WAKE_LOCK`, `ACCESS_NETWORK_STATE`,
`RECEIVE_BOOT_COMPLETED`, `FOREGROUND_SERVICE`). None of these needs a declaration in Play Console.

## The first release with sync

In Play Console, next to the new images, the release notes and the Data safety answers:

1. **Content rating:** fill in the questionnaire again, with digital purchases: yes.
2. **App access:** sync is behind a subscription, so Google's reviewers need a way in: a plant code of an empty garden, kept free with
   [`gift.php`](../../../server/SYNC.md). The code itself is not in this repository.
3. **App integrity:** the SHA-256 of the app signing key, for `assetlinks.json` on the site. Until then a plant code's QR code opens the site.
4. **Release notes:** [release-notes.md](release-notes.md).

## Accessibility

- Text contrast is at least 4.5 : 1 in light and dark.
- Up to twice the text size nothing is cut off; the species page then lists its facts below the drawing.
- The emulator tests run Google's accessibility checks on every press. Still to do by hand on a phone: a round with TalkBack.
