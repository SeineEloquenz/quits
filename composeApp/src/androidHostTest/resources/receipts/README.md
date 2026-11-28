# Receipt benchmark

These are real receipts the parser is tested against. For each one, `ocr/` has the text the app's OCR read from the
photo, and `labels.jsonl` has the item amounts, fees and total it should come out with.

| Set | Receipts | Source | License |
|---|---|---|---|
| `cord` | 100 | Test split of CORD v2, Clova AI ([naver-clova-ix/cord-v2](https://huggingface.co/datasets/naver-clova-ix/cord-v2)). Labels converted from its ground truth. | CC-BY-4.0 |
| `europe`, `north-america` | 84 | Restaurant, café and retail receipts from Jens Walter's [my-receipts](https://github.com/JensWalter/my-receipts), labelled by hand. | CC0 |

- Park et al., "CORD: A Consolidated Receipt Dataset for Post-OCR Parsing", Document Intelligence Workshop at
  NeurIPS 2019.
- Auad et al., "A Filtering and Image Preparation Approach to Enhance OCR for Fiscal Receipts", SIBGRAPI 2024.
- Sun et al., "Spatial Dual-Modality Graph Reasoning for Key Information Extraction", 2021.

## Updating the OCR output

When the OCR changes, the text in `ocr/` has to be read again. Shrink the images to 4 MP, the way the app does,
copy them into `files/ocr-dump/in` of the debug app, start `OcrDumpActivity`, and copy what it writes to
`files/ocr-dump/out` into `ocr/`.
