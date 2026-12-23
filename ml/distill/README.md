# Identification model: distil BioCLIP 2 into a compact student

Training and evaluation for [ADR 0015](../../docs/adr/0015-on-device-identification-model.md). A small image model
(`mobilenetv4_conv_medium`, 18.8 MB as fp16 ONNX) learns to reproduce BioCLIP 2's image embedding. It then
identifies a species by comparing that embedding with one BioCLIP 2 text vector per species, but it only does
this well for species it was trained on: add new species to `plant.db` first, then train ([ADR 0017](../../docs/adr/0017-on-device-identification-only.md)). The run also exports the fallback (BioCLIP's image encoder, fp16, about 173 MB)
in case the student misses the go criterion.

**Go criterion:** top-1 ≥ 75%, top-5 ≥ 90% and ≤ 30 MB on the test split of
[`ml/spike-d5/eval-set.tsv`](../spike-d5/eval-set.tsv), for the existing and the added plants separately (column
`plant_set`). `metrics.json` says `GO` or `NO GO` and which part failed.

**Result of the first run (2026-12-22, default settings):** GO, 79.3% top-1 / 92.5% top-5 at 18.8 MB. See
[ADR 0015](../../docs/adr/0015-on-device-identification-model.md#result-2026-12-22-go).
**412 plants (2026-12-23, `--arch mobilenetv4_hybrid_medium.ix_e550_r256_in1k --epochs 40 --views 8`):** GO, existing
plants 80.1% / 92.2%, added plants 86.0% / 94.6%, at 21.8 MB. See
[ADR 0017](../../docs/adr/0017-on-device-identification-only.md#result-of-the-training-run-2026-12-23-go).
**With species labels (2026-12-23, same settings plus `--ce 0.5`):** GO, existing plants 80.9% / 93.8%, added plants
86.0% / 95.2%, at 21.8 MB. See
[ADR 0017](../../docs/adr/0017-on-device-identification-only.md#second-run-with-species-labels-2026-12-23-better-replaces-the-first).

## Start it (one click, free GPU)

**Kaggle (recommended: it keeps running when you close the browser, up to 12 hours).** Needs a Kaggle account
with a verified phone number, for GPU and internet.

1. Open <https://www.kaggle.com/kernels/welcome?src=https://github.com/BiemansBusinessSolutions/bbs_redjeplant/blob/main/ml/distill/distill.ipynb>.
2. In the right panel, *Session options*: **Accelerator → GPU T4 x2** (not P100: current PyTorch no longer
   supports it) and **Internet → on**.
3. Click **Save Version**, choose **Save & Run All (Commit)**, and **Save**. You can close the tab.
4. After about 4–5 hours, open the notebook's version, tab **Output**: download `redjeplant-student/`.
   `metrics.json` holds the result, `run.log` the full log.

**Colab (alternative).** Free sessions can stop after a few hours or when the tab is idle.

1. Open <https://colab.research.google.com/github/BiemansBusinessSolutions/bbs_redjeplant/blob/main/ml/distill/distill.ipynb>.
2. *Runtime → Change runtime type → T4 GPU*. To survive a disconnect, set `USE_DRIVE = True` in the first
   code cell (it asks for Drive access); running the cells again then resumes where it stopped.
3. *Runtime → Run all*. At the end the browser downloads `redjeplant-student.zip`.

To try the notebook first without a GPU, set `SMOKE = True`: a few photos of three species, about 5 minutes.

## Build on an earlier run (Kaggle)

With `SAVE_STATE = True` (the default) a run keeps what a later run can reuse in its Output, folder `state/`
(about 5–7 GB: the photos, the teacher embeddings and the training checkpoint). To use it:

1. Open the notebook in Kaggle's editor (*Edit*), and in the right panel choose **Add Input → Your Work**, then this
   notebook. Kaggle attaches the output of its latest version.
2. Change `EXTRA_ARGS` if you want other settings, then **Save Version → Save & Run All**.

The run then skips the photo search and downloads, computes only teacher views it does not have yet (for example
views 4–7 when `--views` goes from 4 to 8), and continues training if the training settings are the same.
When `plant.db` has new species, only those are searched and downloaded; their photos are added to the pool, the
teacher embeds just the new photos, and the species text vectors are recomputed for the new list. The test split
is rebuilt from `eval-set.tsv` on every run; when the evaluation set has grown, pool photos of its observations or
photographers are marked `excluded` in `pool.tsv` and left out of training. The cell that
installs the packages prints the attached inputs, so you can see whether Kaggle found the earlier run.
New training settings (another `--arch`, `--epochs`, `--lr`, …) start training from scratch but still skip the
first two steps, which take about 1¾ hours.

An output from before this feature (only `redjeplant-student/`) works too: its `pool.tsv` and `test.tsv` skip the
photo search (about 25 minutes); the photos are downloaded again.

The first lines of the log show the code version and the settings used (`code … | settings {…}`). In the train
step, `training from scratch: {…}` means it trains; `resuming after epoch 40` with 40 epochs means the attached
checkpoint already has the same settings and nothing is trained again.

To download only the results to your computer, take the `redjeplant-student` folder from the Output, not `state/`.

## Use the species labels too (`--ce`)

By default the student learns only from the teacher, so it can never be better than BioCLIP 2 on a plant. On the
412-plant model, BioCLIP 2 itself gets 11 of the 28 weak plants (below 50% top-1) nearly always wrong, mostly by
picking a close relative or another name for the same plant (for example *Dracaena marginata* → *Yucca gigantea*,
*Tagetes patula* → *T. erecta*, *Cyperus involucratus* → *Rhapis excelsa*). `--ce 0.5` adds cross-entropy on each
training photo's own iNaturalist species (label smoothing 0.1; the extra "plantae" photos carry no label and are
left out of that term). The test photographers stay excluded, so the test split is still independent. With
`--ce` the checkpoint of a run without it is not reused: training starts again, but photos and teacher
embeddings are reused.

## What it does

| Step | What | Time on a T4 (estimate) |
|---|---|---|
| `pool` | Fetches iNaturalist observations with CC0 or CC BY photos: up to 400 per species (2 photos each) plus 20,000 of any plant, at the API's polite rate of 1 request per second. Stores photos at 320 px. Excludes the test photos, **every photographer in the test split**, and our reference-photo observations. No labels are needed. | 40–60 min |
| `teacher` | BioCLIP 2 text vectors per species (prompt style chosen on our own non-test photos) and image embeddings for 4 fixed views per photo (centre and 3 random crops). | about 1 h |
| `train` | Student = ImageNet MobileNetV4-M + linear head to 768-d. Loss: cosine distance to the teacher embedding + KL divergence to the teacher's species scores (τ = 2). 30 epochs, AdamW, one-cycle. Test accuracy is logged every 5 epochs for information; the last epoch is used, nothing is selected on the test set. | 1.5–2.5 h |
| `export` | `student.fp32.onnx`, `student.fp16.onnx`, `text_vectors.npy` (282 × 768, fp16), `species.json`, `preprocess.json`, `MODEL_CARD.md`, `training-photos.tsv` (attribution list) | 1 min |
| `fallback` | BioCLIP image encoder as fp16 ONNX with its text vectors, measured the same way | 5 min |
| `evaluate` | Top-1 / top-5 of the fp16 and fp32 ONNX student (all, cultivated, wild), teacher for reference, go / no-go | 2 min |

Every step can be resumed: API answers are cached, photos and teacher chunks are skipped when present, and
training continues from the last epoch.

## Run it elsewhere

```sh
pip install torch torchvision -r ml/distill/requirements.txt
python ml/distill/distill.py all --work /path/to/work            # GPU
python ml/distill/distill.py all --work /tmp/smoke --smoke       # CPU check, about 5 minutes
python ml/distill/distill.py train --work /path/to/work --epochs 40   # one step; see --help for all options
```

Useful knobs if the student misses the target: `--epochs`, `--per-species`, `--plantae`, `--views`, `--kd`, and a
larger student such as `--arch mobilenetv4_hybrid_medium.ix_e550_r256_in1k` (check that the fp16 file stays
under 30 MB).

## Notes

- Licences: BioCLIP 2 and BioCLIP weights are MIT; MobileNetV4 ImageNet weights Apache-2.0. Training photos
  are CC0 / CC BY only (`--licences`), listed with their attribution in `training-photos.tsv`, which must ship
  with the model. See the licence table in the [D5 spike report](../../docs/spikes/2026-12-18-d5-identification-model.md).
- The test numbers come from iNaturalist photos, not from our users' living rooms; expect real use to be
  somewhat lower.
- iNaturalist changes over time, so a new run fetches a slightly different pool. The test split is fixed by
  `eval-set.tsv`; a handful of its photos may have been deleted since, and the log lists those.
