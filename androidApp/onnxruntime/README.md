# ONNX Runtime

Receipt scanning runs PaddleOCR on ONNX Runtime, which is built from source here so the app stays buildable on F-Droid.
The build only includes the operators the OCR models actually use.

## Models

The models in `androidApp/src/debug/assets/ocr` are PaddleOCR PP-OCRv5 (Apache-2.0), converted from the
ONNX exports Ente hosts at `https://models.ente.io/PP-OCRv5/`.

| File | Source | SHA-256 of source |
|---|---|---|
| `det.ort` | `det.onnx` | `d7fe3ea74652890722c0f4d02458b7261d9f5ae6c92904d05707c9eb155c7924` |
| `rec.ort` | `rec.onnx` | `bf66820f48fa99f779974c4df78e5274a9d8e0458c4137e8c5357e40e2c3faf2` |
| `cls.ort` | `cls.onnx` | `f4bb53707100c5f3d59ba834eb05bb400369f20aed35d4b26807b1bfadd2a70e` |
| `ppocrv5_dict.txt` | `ppocrv5_dict.txt` | `d1979e9f794c464c0d2e0b70a7fe14dd978e9dc644c0e71f14158cdf8342af1b` |

Conversion with the `onnxruntime` 1.27.1 Python package, which also writes `required_operators.config`:

```sh
python -m onnxruntime.tools.convert_onnx_models_to_ort --target_platform arm <dir with the .onnx files>
```

The conversion also produces the list of required operators, so if you ever swap a model, commit the new
`required_operators.config` along with it, or the runtime won't be able to load the model.
