"""Makes the two model files of shared/cutout/ from the ONNX export of MobileSAM, and writes shared/cutout/model.json.

python ml/cutout/export.py
"""
import hashlib
import json
import tempfile
import urllib.request
from pathlib import Path

import onnx
from onnxruntime.quantization import QuantType, quantize_dynamic

OUT = Path(__file__).resolve().parents[2] / "shared/cutout"
SOURCE = "https://huggingface.co/Acly/MobileSAM/resolve/0d3b403339b4674a82493d5e97964dd78089ddc8/"
FILES = {
    "mobile_sam_image_encoder.onnx": "580f5fb648ea1062c0aabc26217aed56921985f03f0cbbd852bba81d760cc749",
    "sam_mask_decoder_multi.onnx": "8976b90a87ba50a6a72217a5ff994f7d25ce16f2229fcc1ed259e1294c622ffe",
}


def main() -> None:
    with tempfile.TemporaryDirectory() as folder:
        tmp = Path(folder)
        for name, sha in FILES.items():
            urllib.request.urlretrieve(SOURCE + name, tmp / name)
            assert hashlib.sha256((tmp / name).read_bytes()).hexdigest() == sha, f"{name} is not the file we know"
        # The app only needs the small masks. The other output makes them as large as the photo, which costs time and memory.
        onnx.utils.extract_model(
            str(tmp / "sam_mask_decoder_multi.onnx"), str(tmp / "decoder.onnx"),
            ["image_embeddings", "point_coords", "point_labels", "mask_input", "has_mask_input"], ["iou_predictions", "low_res_masks"],
        )
        (tmp / "mobile_sam_image_encoder.onnx").rename(tmp / "encoder.onnx")
        for name in ("encoder.onnx", "decoder.onnx"):
            quantize_dynamic(tmp / name, OUT / name, weight_type=QuantType.QUInt8, op_types_to_quantize=["MatMul", "Gemm"])
    config = json.loads((OUT / "model.json").read_text(encoding="utf-8"))
    config["files"] = {name: hashlib.sha384((OUT / name).read_bytes()).hexdigest() for name in ("encoder.onnx", "decoder.onnx")}
    (OUT / "model.json").write_text(json.dumps(config, indent=2) + "\n", encoding="utf-8")


if __name__ == "__main__":
    main()
