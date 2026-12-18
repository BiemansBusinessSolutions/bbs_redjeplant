"""Export BioCLIP / BioCLIP-2 vision towers and MobileNetV4 (282 classes) to ONNX, plus int8 dynamic-quantised copies."""
import sys, torch, timm, open_clip
from pathlib import Path
from onnxruntime.quantization import quantize_dynamic, QuantType
OUT = Path(sys.argv[1]); OUT.mkdir(parents=True, exist_ok=True)
which = sys.argv[2].split(",")
ckpt = sys.argv[3] if len(sys.argv) > 3 else None
class Vision(torch.nn.Module):
    def __init__(s, m): super().__init__(); s.v = m.visual
    def forward(s, x): e = s.v(x); return e / e.norm(dim=-1, keepdim=True)
def export(m, name, size):
    m.eval(); p = OUT / f"{name}.onnx"
    torch.onnx.export(m, torch.randn(1, 3, size, size), p, input_names=["pixels"], output_names=["out"], opset_version=17, dynamo=False)
    quantize_dynamic(str(p), str(OUT / f"{name}.int8.onnx"), weight_type=QuantType.QInt8)
    print(name, "exported")
for w in which:
    if w == "mnv4":
        m = timm.create_model("mobilenetv4_conv_medium.e500_r256_in1k", pretrained=ckpt is None, num_classes=282)
        if ckpt: m.load_state_dict(torch.load(ckpt, map_location="cpu"))
        export(m, "mnv4_conv_medium", 224)
    else:
        m, _, _ = open_clip.create_model_and_transforms(f"hf-hub:imageomics/{w}")
        export(Vision(m), w, 224)
