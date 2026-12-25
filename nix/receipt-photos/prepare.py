import json
import math
import subprocess
import sys
from pathlib import Path

import cv2
import numpy
import pyarrow.parquet

MAX_PIXELS = 4_000_000

labels, my_receipts, cord, wild_receipt, express, out = map(Path, sys.argv[1:])


def images(parquet):
    return [row["image"] for row in pyarrow.parquet.read_table(parquet, columns=["image"]).to_pylist()]


def rendered(pdf):
    return subprocess.run(["pdftoppm", "-r", "300", "-f", "1", "-l", "1", "-png", pdf], check=True, capture_output=True).stdout


sources = {f"c{i:03}": image["bytes"] for i, image in enumerate(images(cord))}
sources |= {"w" + Path(image["path"]).stem[:12]: image["bytes"] for image in images(wild_receipt)}
sources |= {f"x{photo.stem}": photo.read_bytes() for photo in express.rglob("*.jpg")}
pdfs = {
    str(pdf.relative_to(my_receipts).with_suffix("")).replace("/", "_"): pdf
    for pdf in my_receipts.rglob("*")
    if pdf.suffix.lower() == ".pdf"
}

for line in labels.read_text().splitlines():
    name = json.loads(line)["name"]
    data = sources[name] if name in sources else rendered(pdfs[name])
    image = cv2.imdecode(numpy.frombuffer(data, numpy.uint8), cv2.IMREAD_COLOR)
    height, width = image.shape[:2]
    scale = math.sqrt(MAX_PIXELS / (width * height))
    if scale < 1:
        image = cv2.resize(image, (int(width * scale), int(height * scale)), interpolation=cv2.INTER_AREA)
    cv2.imwrite(str(out / f"{name}.png"), image)
