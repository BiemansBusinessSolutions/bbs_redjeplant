# 0017. Identification only on the device, all plants for everyone, optional photo packs

- Status: accepted
- Date: 2026-12-22
- Amends: [0008](0008-launch-content.md) (about 410 plants instead of 200–300), [0014](0014-reference-photos.md) (photo packs), [0015](0015-on-device-identification-model.md) (no online service; new species need training)
- Relates to: charter P5, §7.1, D8; [design and plant list](../superpowers/specs/2026-12-22-on-device-identification-design.md)

## Context and problem statement
The plan was to identify on the device first and, with consent, ask Pl@ntNet when the device was unsure. The
on-device model now reaches 79.3% top-1 / 92.5% top-5 on our 282 plants ([ADR 0015](0015-on-device-identification-model.md)).
The owner wants identification without any external service. The plant list then has to cover what people here
grow, and it is thin on garden plants.

## Decision drivers
- Identification works offline and does not depend on another company's quota or terms
- A plant is recognised whatever the user chose at setup
- Small download
- Accuracy on added plants, measured

## Considered options
- A. On-device model plus opt-in Pl@ntNet (the plan until now)
- B. On-device only, with recognition packs per interest or region
- C. On-device only, recognition data and care information of all plants for everyone; only large photos are optional

## Decision outcome
Option C.
- **No online service.** No proxy, quota, API key or consent screen. If the model is unsure, the app shows the likely
  plants, and "none of these" leads to search or a plant with a name of the user's own.
- **Everyone gets all plants.** Recognition data costs 1.5 KB per plant, so packs would save nothing and could make a
  plant unrecognisable.
- **Photos:** thumbnails of all plants (about 6 MB) come with the app, so people can compare the likely plants offline
  (decided by the owner on 2026-12-22). Large photos load from our server when shown, then stay on the device. Photo packs
  (houseplants, garden) download the large photos in one go for offline use. That is their only benefit, and what the app says about them.
- **No ranking by interest or region.** Measured on the test photos, a boost for the right interest adds at most 2
  points of top-1. The same boost costs 2 to 19 points when the photo shows a plant from the other group.
- **About 130 garden plants are added**, for the Netherlands first, then Belgium, Germany and France.
- **Added plants go through training before release.** The current model scores 15.5% top-1 / 55.7% top-5 on them
  without training. Its teacher scores 88% / 93% on a sample, so the photos and names are usable.

### Consequences
- A plant outside the list cannot be identified. Pl@ntNet would have covered many of those.
- Every extension of the list needs a GPU run (about 4 hours for the first one) and test photos.
- The go criterion of ADR 0015 applies to the existing and the added plants separately.
- `POST /v1/identify`, `identify_quota`, and Turnstile and App Attest for identification are not built.
