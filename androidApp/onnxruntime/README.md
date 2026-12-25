# ONNX Runtime

Receipt scanning runs PaddleOCR on ONNX Runtime, which is built from source here so the app stays buildable on F-Droid.
The build only includes the operators the OCR models actually use.

## Models

The OCR models in `models/ocr` are PaddleOCR PP-OCRv6 tiny (Apache-2.0). The Android app bundles them, and the web app
serves them and loads them the first time someone scans a receipt.

`nix/ocr-models.nix` converts them from PaddlePaddle's ONNX exports, together with the list of operators the runtime has
to include. `nix run .#update-ocr-models` writes the result into the repository, and `nix flake check` fails when the
committed files differ from it.

If you ever swap a model, use a new folder and point `OCR_MODELS` at it, so browsers don't mix the files with cached old
ones. Then scan a receipt on a phone, since the tests replay recorded text and don't notice a missing operator.
