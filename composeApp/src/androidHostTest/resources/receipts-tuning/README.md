# Receipt tuning set

`ReceiptTuningTest` fits the parser's parameters on these receipts. They're kept apart from the benchmark so the
benchmark's held-out sets stay unseen. The layout and the way labels are made are the same as in `../receipts`.

| Set | Source | License |
|---|---|---|
| `tune-wildreceipt` | Training split of WildReceipt, distributed by OpenMMLab with MMOCR | Not stated by the authors |
| `tune-cord` | Validation split of [CORD v2](https://huggingface.co/datasets/naver-clova-ix/cord-v2) by Clova AI | CC-BY-4.0 |

See `../receipts` for the citations and for how to update the OCR output.
