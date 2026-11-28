# Receipt benchmark

These are real receipts the parser is tested against. For each one, `ocr/` has the text the app's OCR read from the
photo, and `labels.jsonl` has the item amounts, fees and total it should come out with.

| Set | Receipts | Source | License |
|---|---|---|---|
| `cord` | 100 | Test split of CORD v2, Clova AI ([naver-clova-ix/cord-v2](https://huggingface.co/datasets/naver-clova-ix/cord-v2)). Labels converted from its ground truth. | CC-BY-4.0 |
| `europe`, `north-america` | 84 | Restaurant, café and retail receipts from Jens Walter's [my-receipts](https://github.com/JensWalter/my-receipts), labelled by hand. | CC0 |

CORD citation: Park et al., "CORD: A Consolidated Receipt Dataset for Post-OCR Parsing", Document Intelligence
Workshop at NeurIPS 2019.
