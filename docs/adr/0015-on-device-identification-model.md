# 0015. On-device identification model: a compact student distilled from BioCLIP 2

- Status: accepted
- Date: 2026-12-18
- Relates to: charter §7.1 and decision D5; [spike report](../spikes/2026-12-18-d5-identification-model.md)

## Context and problem statement
Identification runs on the device first and only goes to Pl@ntNet with consent when the device is unsure
(charter §7.1). The Pl@ntNet quota (500 a day) is shared by all users, so the on-device model must answer most
photos by itself. The web budget for the model is ≤ 30 MB, loaded lazily.

## Decision drivers
- Accuracy on our species, in particular houseplant cultivars with few public photos
- Download size on the web (≤ 30 MB) and speed on phones
- New species in `plant.db` should not need retraining
- Licences of weights and training data (charter §8.3)
- Same answers on web and iOS

## Considered options
- A. BioCLIP 2 zero-shot: 87.2% top-1 / 96.8% top-5 on our evaluation set, 306 MB at int8
- B. BioCLIP zero-shot: 75.5% / 90.6%, 87 MB at int8 (61 MB gzip), 172 MB at fp16
- C. MobileNetV4-M fine-tuned on open-licensed iNaturalist photos: 54.5% / 75.3%, 9–17 MB; 2% top-1 on species
  with fewer than 10 training photos
- D. A compact student (MobileNetV4-M class) trained to reproduce BioCLIP 2's image embedding, used with
  BioCLIP 2 text vectors per species (≤ 30 MB)

## Decision outcome
Chosen option: D, with option B as the fallback (accepted by the owner on 2026-12-18).
- D keeps the zero-shot property (a new species only needs a text vector, computed by the data pipeline) and fits
  the size budget. Distillation needs plant photos but no labels, which removes the data gap that limits C.
- Go criterion for D: top-1 ≥ 75% and top-5 ≥ 90% on the shared evaluation set (`ml/spike-d5/eval-set.tsv`).
- If D misses it, ship B's image encoder as an opt-in download and amend the 30 MB budget for this model.
- Both clients use the same model (ONNX for the web, Core ML for iOS).

### Consequences
- Phase 5 needs GPU time for distillation, and a pool of open-licensed plant photos for it.
- We publish a model card with the teacher (BioCLIP 2, MIT) and an attribution list of training photos.
- The species text vectors (282 × 512) become part of the plant data release.
- Whether D or the fallback B ships is settled when the student is measured against the go criterion.
