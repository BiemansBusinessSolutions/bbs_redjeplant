# 0018. ONNX Runtime instead of LiteRT on Android

- Status: proposed
- Date: 2026-12-22
- Amends: [0016](0016-native-android-app.md) (LiteRT for identification)
- Relates to: [0015](0015-on-device-identification-model.md), [0017](0017-on-device-identification-only.md)

## Context and problem statement
[ADR 0016](0016-native-android-app.md) planned to export the identification model to LiteRT for Android, next to ONNX for
the web and Core ML for iOS. Training delivers and measures an ONNX file, and a new model with 412 plants, probably of
another architecture, follows soon.

## Decision drivers
- Replacing the model must be simple, and the measured accuracy must hold on the phone
- Nothing about the user or the device leaves the phone
- Download size

## Considered options
- A. LiteRT, with a conversion from ONNX for every model
- B. ONNX Runtime, the newest version (1.32)
- C. ONNX Runtime 1.23

## Decision outcome
Option C. The app runs the exact file that training measured, the same as the web app will.
- **Not the newest version.** The Android packages of 1.31.1 and 1.32.0 start a content provider with the app that sends
  usage data to Microsoft (`mobile.events.data.microsoft.com`). 1.23.0 has neither that code nor that address. A device test
  fails if the provider ever appears in the app.
- **Size:** 1.23.0 adds 6.9 MB to the download on a 64-bit phone; 1.32.0 would add 13.7 MB.
- **Not LiteRT:** its library is smaller, but every model would need a conversion and a second accuracy measurement.

### Consequences
- We stay on an older version. It only reads the model that comes with the app and pixels that Android has decoded, so
  a malformed file from outside never reaches it. Before an upgrade, check the new package for reporting.
- The model runs on the processor, without GPU or NNAPI. Speed on a phone still has to be measured.
- The list of training photos (5.4 MB) stays in the model's public release, and the app links to it (Settings, About).
