# ADR 0020: Cutting a plant out of its photo with MobileSAM

- **Status:** accepted
- **Date:** 2026-12-23

## Context
Someone can show their own photo of a plant in My plants. Without its background it fits between the drawings. The photo
must stay on the device (charter §7.1), in the Android app and on the site.

## Decision
- **Model:** MobileSAM (Apache License 2.0), in 8 bits, 19 MB. Prompts around the middle of the photo find the plant; a tap on the
  photo adds or takes away the part at that point. The steps are in [`shared/cutout/`](../../shared/cutout/README.md), and are
  the same in both apps.
- **What we keep:** which part of the photo is the plant, 8 kB (`photo.cutout`). The photo itself does not change.
- **The files are in this repository**, with their SHA-384, because they are small and hardly ever change.
- **Android:** the model comes with the app and cuts out each new photo by itself, with ONNX Runtime 1.23
  ([ADR 0018](0018-onnx-runtime-on-android.md)).
- **Site:** ONNX Runtime Web 1.23, on the processor in a worker. The runtime and the model (about 22 MB to download) load only when someone asks for a
  cut-out, and are not part of the offline cache.
- **The photo in its frame is always available**, because a cut-out does not always work.

## Alternatives considered
Judged by eye on 14 open-licensed photos of plants at home.
- **U²-Net small (4.6 MB):** 3 clean, and no way to correct the others.
- **Open RMBG, IS-Net (44 MB):** 4 and 5 clean, larger, and the licence of IS-Net's weights is unclear.
- **SlimSAM (14 MB in 8 bits):** worse than MobileSAM on almost every photo.
- **ML Kit:** sends usage data to Google.

## Consequences
- About 6 of the 14 photos came out clean by themselves. Hanging plants, plants with the pot partly out of view and dark photos
  often need a tap or do not work.
- The speed on a phone still has to be measured.
- The site archive grows by about 14 MB to 52 MB, just under the 50 MiB that the deploy hook accepted. The hook now accepts
  100 MiB, and 200 MiB unpacked. It is not part of what it deploys, so `scripts/setup-deploy.sh` has to run once.
- Before an upgrade of ONNX Runtime Web, check the new version for usage reporting, as on Android.
