# Spike D5: identification model comparison

Throwaway code for the [D5 spike](../../docs/spikes/2026-12-18-d5-identification-model.md). It is not part of the
apps and is not run in CI. `eval-set.tsv` is the shared evaluation set (iNaturalist observation and photo ids,
split by photographer); keep using it to compare future models.

Run from an empty work directory (`WORK`), with `REPO` pointing at this repository. Python 3.12+, about 3 hours on
a 4-core CPU.

```sh
python -m venv venv && . venv/bin/activate
pip install torch torchvision open_clip_torch timm onnx onnxruntime pillow huggingface_hub
S=$REPO/ml/spike-d5/scripts; P=$REPO/data/curated/plants.tsv
python -I $S/fetch_inat.py $REPO data/candidates.json            # ~50 min, iNaturalist API at ~1 request/s
python -I $S/split_download.py data/candidates.json data/img data/split.json
python $S/embed_clip.py imageomics/bioclip   data/split.json data/img $P emb/bioclip  test,train
python $S/embed_clip.py imageomics/bioclip-2 data/split.json data/img $P emb/bioclip2 test
python $S/probe.py emb/bioclip
python $S/train_compact.py data/split.json data/img runs/mnv4 mobilenetv4_conv_medium.e500_r256_in1k 8 224
python $S/analyse.py $P
python $S/export_onnx.py onnx mnv4 runs/mnv4/model.pt && python $S/export_onnx.py onnx bioclip,bioclip-2
python $S/eval_onnx_int8.py onnx/bioclip.int8.onnx
```

Browser speed: copy `bench.html`, `serve.js` and `run.js` into a directory with `npm i onnxruntime-web playwright`,
link `models` to the `onnx` directory, start `node serve.js` and run `node run.js a.onnx,b.onnx`.

Note: `split_download.py` rebuilds the split from the fetched candidates. iNaturalist data changes over time, so
for an exact comparison use the ids in `eval-set.tsv` instead of fetching again.
