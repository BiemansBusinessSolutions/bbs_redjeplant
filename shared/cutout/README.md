# Cutting a plant out of its photo

`encoder.onnx` and `decoder.onnx` find the plant in a photo of someone's own plant, on the device. `ml/cutout/export.py`
makes them.

- **Source:** [MobileSAM](https://github.com/ChaoningZhang/MobileSAM) (Apache License 2.0), exported to ONNX by
  [Acly/MobileSAM](https://huggingface.co/Acly/MobileSAM) (MIT). The export script pins the version and its checksums.
- **Changed by us:** weights of matrix products in 8 bits, and the decoder without its full-size output. Together 19 MB.
- **Why this one:** on 14 photos of plants at home, judged by eye, about 6 came out clean by themselves, and a tap adds
  or removes a part of the others. U²-Net small (4.6 MB) had 3 and cannot be corrected.

## How a photo is cut out
Points and boxes are fractions of the photo: `[x, y, label]`, with label 1 for the plant, 2 and 3 for the top left and bottom
right corner of a box.

1. Scale the photo so that its long side is `side` pixels. The encoder takes RGB from 0 to 255, height × width × 3.
2. Run the decoder for each of `prompts`, with the points in pixels. Without a box, add the point (0, 0) with label -1. Each run gives four masks of
   256 × 256 numbers, positive on the plant, and how good it thinks each is (`iou`). Only the part that the photo covers counts:
   its sides × 256 / `side`, rounded.
3. Smooth each mask with `[1 4 6 4 1] / 16` in both directions, repeating the edge.
4. Its area is what is above 1, without loose parts smaller than 5% of the largest one, and with holes under 25 pixels filled. Pixels
   touch when they share a side.
5. Its score is `sure + 0.5 iou - 0.6 edges + 0.3 min(share, 0.4)`, minus 0.6 if `share` is under 0.1 or over 0.75. `sure` is
   the number of pixels above 2 divided by the number above -2, `share` the part of the photo it covers, and `edges` the average
   part it covers of the top, left and right edge.
6. The area with the highest score is the cut-out. If it is empty, the photo cannot be cut out.

**A tap** runs the decoder with only that point (label 1). Of each mask, smoothed, take the connected area above 0.5 that holds the
point, and fill its holes. The one with the highest `sure + 0.3 iou + 0.2 min(1, 4 share)` counts, with `sure` between 1.5 and
-1.5. If the point was in the cut-out, that area and one pixel around it (above, below, left, right) are taken away; otherwise
the area is added.

## How it is kept
As 256 × 256 bits, stretched over the whole photo: pixel (x, y) is `(x × width / 256, y × height / 256)` of the mask, rounded down.
Row by row from the top, the first pixel in the highest bit: 8192 bytes. See `photo.cutout` in [`shared/user-db/`](../user-db/README.md).

`shared/conformance/cutout/` holds the results that every app must get. `ml/cutout/reference.py` writes them, and is the
same steps in Python.

## Another model
Change `ml/cutout/export.py` and run it, then `ml/cutout/reference.py`. A model with the same inputs and outputs (any
"segment anything" model) needs no change in the apps.
