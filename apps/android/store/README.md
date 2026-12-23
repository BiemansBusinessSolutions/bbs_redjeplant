# Google Play

What the store entry needs, next to the texts that are kept in Play Console.

## Images

Per language (`nl/`, `en/`): `feature-graphic.png` (1024 × 500) and seven phone screenshots (1080 × 1920), in the order to
upload them. `icon-512.png` is the store icon. They are made from the app itself; after a visible change, make them again:

```sh
./gradlew :app:testDebugUnitTest --tests '*ScreenshotTest*store*'
node scripts/store-images.mjs
```

A store image has no room for a photographer's name, so every photo in it must be CC0, also those of the plants the app
shows next to it. `papaver.jpg` (iNaturalist [62973896](https://www.inaturalist.org/photos/62973896)) is chosen for that.
Check it again when the reference photo of Papaver orientale or Papaver rhoeas changes.

## Data safety form

Answers for version 0.1, by [Google's definitions](https://support.google.com/googleplay/android-developer/answer/10787469)
(checked 2026-12-22). Checked again 2026-12-23 for the plant data updates: the answers stay the same. Check them again when the app starts to send
anything, such as sync or photos.

| Question | Answer | Why |
|---|---|---|
| Does the app collect or share any of the required user data types? | No | Plants, names, places, the care log and reminders stay in the app's own storage. There is no account, no analytics, no crash reporting and no advertising library. |
| Privacy policy | https://redjeplant.nl/privacy.html | Also linked in the app: Settings, under About. |

- The app only gets files from https://redjeplant.nl: `/v1/legal` when Settings opens, and newer plant data
  (`/data/plant-db/`) when the app opens, at most once a day. The requests carry no user data. The server
  sees the IP address, as with any request; it is not used to find a location or to follow anyone, so it is not declared.
- A photo to identify a plant is compared on the phone, and deleted when the user leaves the result. It comes from the
  camera app or Android's photo picker, without a permission. ONNX Runtime 1.23 sends nothing (ADR 0018).
- A backup is a file the user saves where they choose, with Android's own file picker.
- Android's own backup is off (`allowBackup`, `data_extraction_rules.xml`).

Permissions in the release: `INTERNET` (the requests above), `POST_NOTIFICATIONS` (reminders, asked when the first one goes
on), and what WorkManager adds for the daily check (`WAKE_LOCK`, `ACCESS_NETWORK_STATE`, `RECEIVE_BOOT_COMPLETED`,
`FOREGROUND_SERVICE`). None of these needs a declaration in Play Console.

## Accessibility

- Text contrast is at least 4.5 : 1 in light and dark.
- Up to twice the text size nothing is cut off; the species page then lists its facts below the drawing.
- The emulator tests run Google's accessibility checks on every press. Still to do by hand on a phone: a round with TalkBack.
