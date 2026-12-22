# Spike D5: on-device identification model

- Date: 2026-12-18
- Decision: [D5 in the charter](../PROJECT_CHARTER.md#14-open-decisions), accepted in [ADR 0015](../adr/0015-on-device-identification-model.md)
- Code and evaluation set: [`ml/spike-d5/`](../../ml/spike-d5/)

## Question
Which model should identify a plant photo on the device: BioCLIP (zero-shot), a compact model fine-tuned on
our species, or both? Compared on size, accuracy for the 282 species in `plant.db`, speed in the browser and
licence. The charter's budget for a web model is **≤ 30 MB**, downloaded lazily (§7.1).

## Summary
| Model | Top-1 | Top-5 | Answered at 90% precision ¹ | Size (download) | Browser, 4 threads ² | Weights licence |
|---|---|---|---|---|---|---|
| **BioCLIP 2** (ViT-L/14) zero-shot | **87.2%** | **96.8%** | **95.8%** | 1,216 MB fp32 · 306 MB int8 | 1.4 s (int8) | MIT |
| **BioCLIP** (ViT-B/16) zero-shot | 75.5% | 90.6% | 73.4% | 345 MB fp32 · ~172 MB fp16 · 87 MB int8 (61 MB gzip) | 0.53 s fp32 · 0.47 s int8 | MIT |
| BioCLIP + light tune on our photos ³ | 78.8% | 92.8% | 80.0% | same as BioCLIP | same | MIT |
| BioCLIP int8 (ONNX, dynamic quantisation) | 71.1% | 87.9% | – | 87 MB | 0.47 s | MIT |
| **MobileNetV4-M fine-tuned** on our photos | 54.5% | 75.3% | 28.6% | 35 MB fp32 · 9 MB int8 (5.8 MB gzip) | 0.05 s fp32 · 0.50 s int8 | Apache-2.0 + photo licences |

¹ Share of test photos for which the model is confident enough to answer on its own while still being right
90% of the time; the rest would go to the candidate list or, with consent, to Pl@ntNet. The threshold was
picked on the test set, so read this as an upper bound.
² Median of 10 runs, ONNX Runtime Web 1.31.1, WASM backend with SIMD and threads, headless Chromium on a
4-core 2.1 GHz Xeon (cloud VM, no GPU). Phones will be slower (expect roughly 2–4×); WebGPU was not tested.
Only the image encoder runs on the device: the text side of BioCLIP is replaced by one precomputed vector per
species (282 × 512 floats ≈ 0.6 MB, which can live in `plant.db`).
³ A linear layer on the frozen BioCLIP embedding, initialised from the species text vectors, trained on the
7,164 training photos. It adds no size.

**Recommendation:** decide D5 as **"both", in the form of a compact student distilled from BioCLIP 2**, and
keep **BioCLIP (fp16 or int8) as the fallback** if the student misses its target. Details below.

## Evaluation set
- Built from iNaturalist observations of our 282 species with an open licence (CC0, CC BY, CC BY-SA, as in
  [ADR 0014](../adr/0014-reference-photos.md)) and a verified ID (at least one other person agrees, nobody
  disagrees). Observations whose photos we use as reference photos are excluded. One photo per observation.
- Split **by photographer**: no person has photos in both test and training. Up to 10 test photos per species,
  observers with cultivated (potted or garden) plants first, because those look most like our users' photos;
  up to 30 training photos per species.
- Result: **2,593 test photos for 270 species** (87% cultivated) and **7,164 training photos**.
  The list (observation id, photo id, licence) is in [`ml/spike-d5/eval-set.tsv`](../../ml/spike-d5/eval-set.tsv).
- Gaps: 12 species have no usable test photo (Aeschynanthus radicans, Alocasia zebrina, Astilbe × arendsii,
  Begonia rex, Bergenia cordifolia, Ctenanthe burle-marxii, Goeppertia crocata, Goeppertia orbifolia,
  Ludisia discolor, Peperomia prostrata, Rhaphidophora tetrasperma, Rhododendron japonicum), and 33 species have
  no training photo. These are mostly houseplant cultivars and hybrids: they are popular in shops but rarely
  posted on iNaturalist with an open licence and an agreed ID.
- The photos are iNaturalist photos, not photos taken by our users in a living room. The ranking between models
  should hold; the absolute numbers will be somewhat lower in real use.

## Results in detail
Top-1 / top-5 per group:

| Group (test photos) | BioCLIP 2 | BioCLIP | BioCLIP + tune | MobileNetV4-M |
|---|---|---|---|---|
| All (2,593) | 87.2 / 96.8 | 75.5 / 90.6 | 78.8 / 92.8 | 54.5 / 75.3 |
| Indoor and both (1,556) | 85.1 / 96.4 | 72.8 / 89.3 | 76.3 / 92.0 | 54.6 / 74.9 |
| Outdoor (1,037) | 90.5 / 97.4 | 79.7 / 92.5 | 82.4 / 94.1 | 54.4 / 76.0 |
| Cultivated photos (2,243) | 86.8 / 96.7 | 76.0 / 90.7 | 79.4 / 93.0 | 56.1 / 77.2 |
| Wild photos (350) | 90.0 / 97.4 | 72.6 / 89.7 | 75.1 / 92.0 | 44.3 / 63.1 |
| Species with < 10 training photos (143) | 82.5 / 95.8 | 51.7 / 76.2 | 50.3 / 75.5 | **2.1 / 8.4** |

Prompts: "a photo of ⟨scientific name⟩ with common name ⟨English name⟩", averaged over the first two English
names; chosen on the training split. For BioCLIP 2 the plain "a photo of ⟨scientific name⟩" scored 89.3 / 97.3,
which suggests more is available with prompt tuning.

### What this means
- **The compact fine-tuned model is held back by data, not by its size.** With at most 30 open-licensed photos per
  species it reaches 54.5%, and it knows nothing about species without photos. More epochs on a GPU would add a
  few points, not 20. It would also send about 70% of photos to the candidate list or Pl@ntNet, which works
  against the shared 500-per-day Pl@ntNet quota (charter §7.1).
- **Zero-shot models need no photos per species.** A new species in `plant.db` only needs a text vector, which
  the data pipeline can compute. That fits a database that grows.
- **BioCLIP 2 is far ahead on accuracy** but is too large for the web budget by a factor of 10 even at int8.
- **BioCLIP fits nothing either**, unless the budget is raised: 87 MB int8 (61 MB with gzip), and dynamic int8
  quantisation costs 4 points of top-1. Static (calibrated) quantisation or fp16 should recover most of that.
- Speed is not the problem on a desktop: every option runs in about half a second or less. Int8 CNNs are slower
  than fp32 in WASM (no fast integer convolutions), so a compact CNN should ship as fp16 weights rather than int8.

## Licences
| Item | Licence | Notes |
|---|---|---|
| BioCLIP, BioCLIP 2 weights | MIT | The authors ask (not require) that derivatives are open source. Our code is source-available (PolyForm Noncommercial); state this openly in the model card we ship. Training data (TreeOfLife) mixes image licences, including NC, but the weights are released under MIT. |
| MobileNetV4 ImageNet weights (timm) | Apache-2.0 | Pretrained on ImageNet-1k, whose images are licensed for research; using the weights is common practice, a small residual risk. |
| Training photos (iNaturalist) | CC BY 6,680 · CC0 2,254 · CC BY-SA 823 ⁴ | Whether trained weights are a derivative of CC BY(-SA) photos is legally unsettled. To be safe, publish an attribution list of the training photos with the model, and consider training on CC0 and CC BY only. |
| Pl@ntNet-300K (possible extra training data) | CC BY 4.0 for the dataset; per-image licences include NC | Filter to open licences before use. |
| ONNX Runtime Web | MIT | |

⁴ Counts over test and training photos together.

## Recommendation
1. **Target: a compact student distilled from BioCLIP 2** (for example MobileNetV4-M or a small ViT), trained to
   reproduce BioCLIP 2's image embedding. Because it outputs an embedding, not a fixed class list, new species keep
   working through BioCLIP 2 text vectors, and the "light tune" layer can be added on top. Distillation needs many
   plant photos but **no labels**, which removes the data gap that held back the fine-tuned model. Budget: ≤ 30 MB
   download (fp16 MobileNetV4-M is about 17 MB). Needs a GPU for a day or so; this spike did not test it.
   - Go: top-1 ≥ 75% and top-5 ≥ 90% on this evaluation set (BioCLIP's level).
2. **Fallback if the student misses that:** ship BioCLIP's image encoder (fp16 ≈ 172 MB, or calibrated int8 ≈ 87 MB)
   as an **opt-in download** ("download the offline recognition model, about 90 MB"), and amend the charter's
   30 MB budget for this one model. Pl@ntNet stays the default path for users who do not download it.
3. **Same model on web and iOS**, exported to ONNX and Core ML, so both clients give the same answers and share the
   evaluation set. iOS could later afford a bigger model (Neural Engine, on-demand resources), but that is a
   separate decision.
4. Use the confidence threshold from this evaluation set to decide when to answer on the device and when to show
   the candidate list or ask for Pl@ntNet. Re-measure it on held-out data, not on the test set.

## Follow-up (2026-12-22): the distilled student
The student recommended above was trained with [`ml/distill/`](../../ml/distill/) and reaches **79.3% top-1 /
92.5% top-5 at 18.8 MB** (fp16 ONNX) on this evaluation set, above the go criterion and above BioCLIP. Its
weak spot is species with fewer than 10 training photos: 53.1 / 80.4. Full numbers in
[ADR 0015](../adr/0015-on-device-identification-model.md#result-2026-12-22-go).

## How to reproduce
See [`ml/spike-d5/README.md`](../../ml/spike-d5/README.md). About 3 hours on a 4-core CPU without a GPU, plus
roughly 50 minutes to fetch observations from the iNaturalist API at its polite rate.
