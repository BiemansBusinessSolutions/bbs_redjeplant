# 0015. On-device identification model: a compact student distilled from BioCLIP 2

- Status: accepted
- Date: 2026-12-18
- Amended by: [0017](0017-on-device-identification-only.md) (no online service; new species do need a training run)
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

### Result (2026-12-22): go
The student passes the go criterion, so option D ships and the fallback B is not needed. Measured with
[`ml/distill/`](../../ml/distill/) on a Kaggle T4 (about 3¾ hours), on the 2,593 test photos:

| Model | Top-1 | Top-5 | Size |
|---|---|---|---|
| **Student**, MobileNetV4-M, fp16 ONNX | **79.3%** | **92.5%** | **18.8 MB** |
| BioCLIP 2 (teacher) | 89.4% | 97.2% | 306 MB (int8) |
| BioCLIP fp16 (fallback B) | 74.9% | 89.8% | 173 MB |

- Cultivated photos 79.5 / 92.7, wild 78.0 / 91.1; indoor and both 77.1 / 92.3, outdoor 82.0 / 92.6.
- Weak spot: species with fewer than 10 training photos in the evaluation set (143 test photos) reach 53.1 / 80.4,
  against 82.5 / 95.8 for the teacher. These are mostly houseplant cultivars with few open-licensed photos.
- Trained on 79,485 iNaturalist photos (CC BY 60,526, CC0 18,959) without labels; no photographer of the test
  split is in the training pool, and no checkpoint was selected on the test set.
- The species vectors are 282 × 768 (BioCLIP 2's embedding size), from the prompt "a photo of ⟨scientific name⟩",
  chosen on non-test photos.
- Model, vectors, model card and attribution list: release `id-model-2026.12.22`.

### Consequences
- Phase 5 needs GPU time for distillation, and a pool of open-licensed plant photos for it.
- We publish a model card with the teacher (BioCLIP 2, MIT) and an attribution list of training photos.
- The species text vectors (282 × 768) become part of the plant data release.
- **Correction (2026-12-22):** the zero-shot property holds for the teacher, not for the student. On 130 species it was
  not trained on, the student reaches 15.5% top-1 / 55.7% top-5 (ADR 0017). New species need a training run.
- D ships (see Result). The opt-in BioCLIP download and the amendment of the 30 MB budget are not needed.
