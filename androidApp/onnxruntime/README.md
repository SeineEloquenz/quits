# ONNX Runtime

Receipt scanning runs PaddleOCR on ONNX Runtime, which is built from source here so the app stays buildable on F-Droid.
The build only includes the operators the OCR models actually use.

## Models

The OCR models in `models/ocr` are PaddleOCR PP-OCRv5 (Apache-2.0). They aren't part of the app. The web app
serves them, and the app downloads them the first time someone scans a receipt and checks them against checksums
it gets at build time.

They were taken from the ONNX exports Ente hosts at https://models.ente.io/PP-OCRv5/ and converted to ORT format
with the onnxruntime 1.27.1 Python package:

```sh
python -m onnxruntime.tools.convert_onnx_models_to_ort --target_platform arm <dir with the .onnx files>
```

The conversion also produces the list of required operators, so if you ever swap a model, commit the new
`required_operators.config` along with it, or the runtime won't be able to load the model.
