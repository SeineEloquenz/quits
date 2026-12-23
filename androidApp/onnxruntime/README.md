# ONNX Runtime

Receipt scanning runs PaddleOCR on ONNX Runtime, which is built from source here so the app stays buildable on F-Droid.
The build only includes the operators the OCR models actually use.

## Models

The OCR models in `models/ocr` are PaddleOCR PP-OCRv6 tiny (Apache-2.0). The Android app bundles them, and the web app
serves them and loads them the first time someone scans a receipt.

They were taken from PaddlePaddle's ONNX exports, [detection](https://huggingface.co/PaddlePaddle/PP-OCRv6_tiny_det_onnx)
and [recognition](https://huggingface.co/PaddlePaddle/PP-OCRv6_tiny_rec_onnx), and converted to ORT format with the
onnxruntime 1.27.1 Python package:

```sh
python -m onnxruntime.tools.convert_onnx_models_to_ort --target_platform arm <dir with the .onnx files>
```

`dict.txt` is the `character_dict` from the recognition model's `inference.yml`, one character per line.

The conversion also produces the list of required operators, so if you ever swap a model, commit the new
`required_operators.config` along with it, or the runtime won't be able to load the model. Put the new files in a new
folder and point `OCR_MODELS` at it, so browsers don't mix them with cached old ones. Then run `OcrDumpActivity` on a
phone, since the tests replay recorded text and don't notice a missing operator.
