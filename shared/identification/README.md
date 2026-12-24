# Plant identification

`model.json` names the model that the apps ship ([ADR 0015](../../docs/adr/0015-on-device-identification-model.md),
[ADR 0017](../../docs/adr/0017-on-device-identification-only.md)): the GitHub release, the SHA-384 of each file, and
when an app may call one plant the probable one.

## How a photo is compared
1. Turn the photo upright, cut out the centre square and resize it to `size` with an antialiased bicubic filter
   (Pillow's `BICUBIC`), as sRGB.
2. Per channel: `(value / 255 - mean) / std`, with the numbers in the release's `preprocess.json`.
3. The model gives an embedding of length 1. Its similarity with a plant is the dot product with that plant's row in
   `text_vectors.npy`; the rows follow `species.json`.
4. Probability: softmax over all plants of `logit_scale` × similarity.

The app shows the five most similar plants, always with "none of these".

## When the app is sure
The first plant is presented as the probable one if its probability **and** its similarity reach `sure`. Otherwise the app
asks which of the five looks most like it. Measured for `id-model-2026.12.24` (2026-12-23) with
`ml/distill/threshold.py`:

| Photos | Presented as probable | Of those, correct |
|---|---|---|
| 3,794 test photos of the 412 plants the model knows | 55.1% | 98.5% |
| 603 photos of 76 garden plants it does not know (`ml/distill/unknown-plants.tsv`) | 9.6% | 0% |

## Another model
1. Set `release` and the SHA-384 of the files in `model.json`.
2. Run `ml/distill/threshold.py`, choose `sure` again and update the table above.
3. Run `ml/distill/reference.py`, which renews the expected result in `shared/conformance/identification/`.

The apps read the input size, the colour numbers and the length of the vectors from the release, so another architecture
needs no change in the apps.
