"""The cut-out of shared/cutout/README.md in Python: the reference that the apps are compared with.

python ml/cutout/reference.py                      writes shared/conformance/cutout/
python ml/cutout/reference.py photo.jpg [...]      writes photo.cutout.png next to each photo, to look at
"""
import base64
import json
import sys
from pathlib import Path

import numpy as np
import onnxruntime as ort
from PIL import Image, ImageOps
from scipy import ndimage

ROOT = Path(__file__).resolve().parents[2]
MODEL = ROOT / "shared/cutout"
VECTORS = ROOT / "shared/conformance/cutout"
CONFIG = json.loads((MODEL / "model.json").read_text(encoding="utf-8"))
SIDE = 256
KERNEL = np.array([1, 4, 6, 4, 1], np.float32) / 16


def smooth(logits: np.ndarray) -> np.ndarray:
    for axis in (1, 0):
        logits = ndimage.correlate1d(logits, KERNEL, axis=axis, mode="nearest")
    return logits


def without_small(mask: np.ndarray, least) -> np.ndarray:
    """Only the 4-connected areas of at least this many pixels."""
    labels, n = ndimage.label(mask)
    sizes = np.bincount(labels.ravel(), minlength=n + 1)
    sizes[0] = 0
    return (sizes >= max(1, least(sizes.max(initial=0))))[labels] & mask


def filled(mask: np.ndarray) -> np.ndarray:
    return ~without_small(~mask, lambda _: 25)


def solid(smoothed: np.ndarray) -> np.ndarray:
    return filled(without_small(smoothed > 1, lambda largest: 0.05 * largest))


def score(smoothed: np.ndarray, mask: np.ndarray, iou: float) -> float:
    sure = (smoothed > 2).sum() / max(1, (smoothed > -2).sum())
    share = mask.mean()
    edges = (mask[0].mean() + mask[:, 0].mean() + mask[:, -1].mean()) / 3
    return float(sure + 0.5 * iou - 0.6 * edges + 0.3 * min(share, 0.4) - (0.6 if share < 0.1 or share > 0.75 else 0))


def best(candidates: list[tuple[np.ndarray, float]]) -> np.ndarray:
    top = None
    for logits, iou in candidates:
        smoothed = smooth(logits)
        mask = solid(smoothed)
        value = score(smoothed, mask, iou)
        if top is None or value > top[0]:
            top = value, mask
    return top[1]


def part(candidates: list[tuple[np.ndarray, float]], x: float, y: float) -> np.ndarray:
    """What belongs to the tapped point, or nothing."""
    top = None
    for logits, iou in candidates:
        smoothed = smooth(logits)
        height, width = smoothed.shape
        px, py = min(width - 1, int(x * width)), min(height - 1, int(y * height))
        labels, _ = ndimage.label(smoothed > 0.5)
        if labels[py, px] == 0:
            continue
        mask = filled(labels == labels[py, px])
        sure = (smoothed > 1.5).sum() / max(1, (smoothed > -1.5).sum())
        value = float(sure + 0.3 * iou + 0.2 * min(1, 4 * mask.mean()))
        if top is None or value > top[0]:
            top = value, mask
    return top[1] if top else np.zeros(candidates[0][0].shape, bool)


def stretched(mask: np.ndarray) -> np.ndarray:
    rows = np.arange(SIDE) * mask.shape[0] // SIDE
    columns = np.arange(SIDE) * mask.shape[1] // SIDE
    return mask[rows][:, columns]


def wider(mask: np.ndarray) -> np.ndarray:
    return ndimage.binary_dilation(mask)


def tapped(cutout: np.ndarray, area: np.ndarray, x: float, y: float) -> np.ndarray:
    """Adds the tapped part, or takes it away when that point was in the cut-out."""
    at = min(SIDE - 1, int(y * SIDE)), min(SIDE - 1, int(x * SIDE))
    return cutout & ~wider(area) if cutout[at] else cutout | area


class Cutter:
    def __init__(self, photo: Image.Image):
        self.encoder, self.decoder = (
            ort.InferenceSession(str(MODEL / f"{name}.onnx"), providers=["CPUExecutionProvider"]) for name in ("encoder", "decoder"))
        scale = CONFIG["side"] / max(photo.size)
        self.width, self.height = (max(1, int(side * scale + 0.5)) for side in photo.size)
        pixels = np.asarray(photo.resize((self.width, self.height), Image.BILINEAR), np.float32)
        self.embedding = self.encoder.run(None, {"input_image": pixels})[0]

    def masks(self, prompt) -> list[tuple[np.ndarray, float]]:
        points = [(x * self.width, y * self.height) for x, y, _ in prompt]
        labels = [label for _, _, label in prompt]
        if 2 not in labels:  # The model wants an empty point when there is no box.
            points.append((0, 0))
            labels.append(-1)
        iou, masks = self.decoder.run(["iou_predictions", "low_res_masks"], {
            "image_embeddings": self.embedding, "point_coords": np.array([points], np.float32), "point_labels": np.array([labels], np.float32),
            "mask_input": np.zeros((1, 1, 256, 256), np.float32), "has_mask_input": np.zeros(1, np.float32),
        })
        height, width = (max(1, int(side * 256 / CONFIG["side"] + 0.5)) for side in (self.height, self.width))
        return [(masks[0, i, :height, :width], float(iou[0, i])) for i in range(masks.shape[1])]

    def cut(self) -> np.ndarray:
        return stretched(best([mask for prompt in CONFIG["prompts"] for mask in self.masks(prompt)]))

    def tap(self, cutout: np.ndarray, x: float, y: float) -> np.ndarray:
        return tapped(cutout, stretched(part(self.masks([[x, y, 1]]), x, y)), x, y)


def packed(mask: np.ndarray) -> str:
    return base64.b64encode(np.packbits(mask).tobytes()).decode()


def picture(photo: Image.Image, cutout: np.ndarray) -> Image.Image:
    alpha = Image.fromarray(cutout.astype(np.uint8) * 255).resize(photo.size, Image.BILINEAR)
    out = Image.new("RGB", photo.size, "#E4DAFA")
    out.paste(photo, (0, 0), alpha)
    return out


def main(photos: list[str]) -> None:
    for name in photos:
        photo = ImageOps.exif_transpose(Image.open(name)).convert("RGB")
        picture(photo, Cutter(photo).cut()).save(Path(name).with_suffix(".cutout.png"))
    if photos:
        return
    # Small made-up masks: round shapes, a hole, loose bits. In tenths, so that every language reads the same numbers.
    random = np.random.default_rng(1)
    rows, columns = np.mgrid[0:64, 0:48]

    def blob(y, x, r, height):
        return height * np.tanh((r - np.hypot(rows - y, columns - x)) / 3)

    shapes = [np.maximum(blob(24, 24, 14, 6), blob(48, 24, 10, 5)), np.maximum(blob(20, 14, 9, 8), blob(52, 40, 5, 4)),
              np.minimum(blob(30, 24, 18, 7), -blob(30, 24, 5, 5)), blob(10, 40, 20, 3)]
    masks = [np.round(10 * (shape + random.normal(0, 1.5, shape.shape))).astype(int) for shape in shapes]
    ious = [0.9, 0.7, 0.8, 0.95]
    candidates = [((mask / 10).astype(np.float32), iou) for mask, iou in zip(masks, ious)]
    cut = stretched(best(candidates))
    taps = []
    for x, y in ((0.3, 0.3), (0.85, 0.8), (0.02, 0.98)):
        area = stretched(part(candidates, x, y))
        taps.append({"x": x, "y": y, "part": packed(area), "cutout": packed(tapped(cut, area, x, y))})
    photos = {}
    for name in ("monstera.jpg", "spathiphyllum.jpg"):
        cutter = Cutter(ImageOps.exif_transpose(Image.open(ROOT / "shared/conformance/identification" / name)).convert("RGB"))
        photos[name] = packed(cutter.cut())
    VECTORS.mkdir(exist_ok=True)
    (VECTORS / "cutout.json").write_text(json.dumps({
        "width": 48, "height": 64, "masks": [{"tenths": mask.ravel().tolist(), "iou": iou} for mask, iou in zip(masks, ious)],
        "cutout": packed(cut), "taps": taps, "photos": photos,
    }, separators=(",", ":")) + "\n", encoding="utf-8")


if __name__ == "__main__":
    main(sys.argv[1:])
