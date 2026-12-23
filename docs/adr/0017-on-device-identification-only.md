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

### Result of the training run (2026-12-23): go
One Kaggle run with all 412 plants (`ml/distill`, MobileNetV4 hybrid medium, 40 epochs, 8 views, about 5¾ hours;
114,193 photos in the pool, 105,776 used for training after leaving out every test photographer). Test photos of
`ml/spike-d5/eval-set.tsv`, 412 candidates; fp16 ONNX, 21.8 MB, re-checked on a CPU:

| Plants | Test photos | Top-1 | Top-5 |
|---|---|---|---|
| Existing (282) | 2,593 | 80.1% | 92.2% |
| Added (124 of 130 with test photos) | 1,204 | 86.0% | 94.6% |
| All | 3,797 | 82.0% | 93.0% |

- Both sets pass the go criterion. Before this run the added plants scored 14.5% / 60.5%.
- 28 plants have a top-1 below 50% (at least 3 test photos), 4 of them added: Anemonoides blanda (taken for
  Anemone × hybrida), Acer platanoides, Chamaecyparis lawsoniana and Prunus avium (mostly taken for close relatives).
  They stay in the list and are named in the model card.
- 6 added plants have no test photo yet, so their accuracy is unknown (see `ml/spike-d5/README.md`).
- Model, vectors, model card and attribution list: release `id-model-2026.12.23`.

### Second run with species labels (2026-12-23): better, replaces the first
BioCLIP 2 itself gets 11 of the 28 weak plants nearly always wrong (46% top-1 on their 252 test photos), mostly
by picking a relative or another name for the same plant. Distillation alone cannot do better than the teacher, so
a second run added cross-entropy on each training photo's iNaturalist species (`--ce 0.5`; test photographers stay
excluded). Same architecture, photos and settings otherwise; re-checked on a CPU:

| Plants | Test photos | Top-1 | Top-5 | First run |
|---|---|---|---|---|
| Existing (282) | 2,593 | 80.9% | 93.8% | 80.1% / 92.2% |
| Added | 1,204 | 86.0% | 95.2% | 86.0% / 94.6% |
| All | 3,797 | 82.5% | 94.2% | 82.0% / 93.0% |

- Teacher on the same photos: 90.0% / 97.2%.
- 31 plants below 50% top-1 (28 before): 6 recovered (for example Alocasia × amazonica, Cyperus involucratus,
  Chamaedorea elegans), 9 dropped to just under 50% from just above. Mentha × piperita and Tagetes patula stay at 0%.
- Measured with the Android app's own code path (3,794 test photos), with that model and the same limits as the app:
  82.8% top-1 (was 82.1%); the app names one plant in 55.1% of photos and 98.5% of those are right (was 55.5% and
  97.9%); photos of plants outside the guide get a name in 9.6% (was 9.8%).
- Release `id-model-2026.12.24`, same files, layout and preprocessing as `id-model-2026.12.23`.

### Consequences
- A plant outside the list cannot be identified. Pl@ntNet would have covered many of those.
- Every extension of the list needs a GPU run (about 4 hours for the first one) and test photos.
- The go criterion of ADR 0015 applies to the existing and the added plants separately.
- `POST /v1/identify`, `identify_quota`, and Turnstile and App Attest for identification are not built.
