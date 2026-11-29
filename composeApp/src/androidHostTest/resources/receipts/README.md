# Receipt benchmark

These are real receipts the parser is tested against. For each one, `ocr/` has the text the app's OCR read from the
photo, and `labels.jsonl` has the item amounts, fees and total it should come out with.

## Sources

| Set | Source | License |
|---|---|---|
| `europe`, `north-america` | Receipts from Jens Walter's [my-receipts](https://github.com/JensWalter/my-receipts), labelled by hand | CC0 |
| `cord` | Test split of [CORD v2](https://huggingface.co/datasets/naver-clova-ix/cord-v2) by Clova AI | CC-BY-4.0 |
| `held-out-my-receipts` | More receipts from my-receipts, labelled by hand | CC0 |
| `held-out-express` | Restaurant photos from the extended [Express Expense](https://zenodo.org/records/13688441) dataset | CC-BY-4.0 |
| `held-out-wildreceipt` | Test split of WildReceipt, distributed by OpenMMLab with MMOCR | Not stated by the authors |

Where the labels come from a dataset's own annotations, only receipts whose items and fees add up to the total are
included. The parser is never tuned on the `held-out-*` sets, so they show how well it does on receipts it hasn't
seen.

- Park et al., "CORD: A Consolidated Receipt Dataset for Post-OCR Parsing", Document Intelligence Workshop at
  NeurIPS 2019.
- Auad et al., "A Filtering and Image Preparation Approach to Enhance OCR for Fiscal Receipts", SIBGRAPI 2024.
- Sun et al., "Spatial Dual-Modality Graph Reasoning for Key Information Extraction", 2021.

## Updating the OCR output

When the OCR changes, the text in `ocr/` has to be read again. Shrink the images to 4 MP, the way the app does,
copy them into `files/ocr-dump/in` of the debug app, start `OcrDumpActivity`, and copy what it writes to
`files/ocr-dump/out` into `ocr/`.
