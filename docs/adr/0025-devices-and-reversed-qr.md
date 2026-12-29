# ADR 0025: A list of devices, and a QR code on the new device

- **Status:** accepted
- **Date:** 2026-12-28

After some days of use, Bas asked for two things that [ADR 0022](0022-sync-with-a-plant-code.md) did not have: connecting a device by scanning a code **on the new device**, because a phone can
scan the screen of a computer and not the other way around, and removing a device from the sync, such as an old phone that somebody else has now, without a new code.

## Decision
- **Every device has a random id** that goes along with its requests. The server answers no request of an id that was removed, and the app then forgets the code. The name and the day on which it was last seen are encrypted.
- **Removing is not a new code.** A code is knowledge, and the server cannot take it back. So the app says that somebody who may have seen the code can still get in, and that a new code stops that.
- **The new device shows a public key** in a QR code. The device that scans it seals the plant code for that key, and the server passes it on. The user confirms on the device that gives the code, and both screens show the same two plant names.
- The protocol is in [`shared/sync/SPEC.md`](../../shared/sync/SPEC.md) §9 and §10.

## A public key after all
[ADR 0004](0004-crypto-libsodium-symmetric.md) keeps public-key cryptography out, because somebody could store the traffic and open it later with a quantum computer. X25519 is used here, so this needs a reason:
- The public key only exists on the screen of the new device. The server gets its hash, so it cannot compute the key, not with a quantum computer either.
- Who photographs the screen has the public key, but not the private one. X25519 keeps that person out today. To open it later they need the photo, a quantum computer **and** the sealed code, which is deleted within
  10 minutes and only travels over TLS.
- A secret in the QR code, without public keys, would be simpler, but then a photo of the screen would be enough to take over the garden within those minutes.

## What can go wrong
- **A link from somebody else** ("open this to fix your sync") would give them the plant code. That is why a tap is needed, why the screen says that the other device gets all plants, and why the names have to match.
- **A second answer** to the same QR code is refused, so somebody who saw it can at most connect the new device to another garden first. The new device then shows other plants, and nothing of the user leaks.

## Alternatives considered
- **Keys per device, and a new garden key when one is removed:** then removing would really shut somebody out, but only with a new plant code, because everything follows from it. That exists already as "replace the code".
- **Letting the server delete the garden and move it quietly on removal:** the paper on which somebody wrote the code would stop working without them knowing.

## Consequences
- The server sees how many devices a garden has, and which request comes from which one. It could tell them apart by address before.
- A device appears in the list after its app or the site was opened once in the new version.
- iPhone: a site on the home screen has its own storage. Scanning with the camera app opens Safari instead, so the site reads the QR code
  itself: live, with the camera (`getUserMedia` and jsQR, on the device), and from a photo where the camera is not allowed. Until 2026-12-28 there was only the photo, which was awkward (Bas).
- Android: the app scans live with CameraX and ZXing, on the phone. Google's own scanner would not need the camera permission, but it is closed and comes with Play Services. With the permission in the manifest, Android
  opens the camera app for a plant photo only once it is given, so those buttons ask for it too.
