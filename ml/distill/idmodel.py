"""The shipped identification model in Python: the reference that the apps are compared with (shared/identification/README.md)."""
import json
from pathlib import Path

import numpy as np
import onnxruntime as ort
from PIL import Image, ImageOps

ROOT = Path(__file__).resolve().parents[2]
CONFIG = json.loads((ROOT / "shared/identification/model.json").read_text(encoding="utf-8"))


class IdModel:
    def __init__(self, folder: Path):
        self.pre = json.loads((folder / "preprocess.json").read_text(encoding="utf-8"))
        self.species = json.loads((folder / "species.json").read_text(encoding="utf-8"))
        self.vectors = np.load(folder / "text_vectors.npy").astype(np.float32)
        options = ort.SessionOptions()
        options.intra_op_num_threads = 1
        self.session = ort.InferenceSession(str(folder / CONFIG["model"]), options, providers=["CPUExecutionProvider"])

    def similarities(self, photo) -> np.ndarray:
        img = ImageOps.exif_transpose(Image.open(photo)).convert("RGB")
        side, size = min(img.size), self.pre["size"]
        left, top = (img.width - side) // 2, (img.height - side) // 2
        img = img.crop((left, top, left + side, top + side)).resize((size, size), Image.BICUBIC, reducing_gap=3.0)
        x = (np.asarray(img, np.float32) / 255 - np.array(self.pre["mean"], np.float32)) / np.array(self.pre["std"], np.float32)
        return self.vectors @ self.session.run(None, {self.pre["input"]: x.transpose(2, 0, 1)[None]})[0][0]

    def probabilities(self, similarities: np.ndarray) -> np.ndarray:
        logits = self.pre["logit_scale"] * similarities
        p = np.exp(logits - logits.max(axis=-1, keepdims=True))
        return p / p.sum(axis=-1, keepdims=True)
