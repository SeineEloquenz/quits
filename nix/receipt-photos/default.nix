# The photos behind the receipt benchmark, named like its labels and scaled the way the app scales a photo.
{
  fetchFromGitHub,
  fetchurl,
  poppler-utils,
  python3,
  runCommand,
  unzip,
}:
let
  myReceipts = fetchFromGitHub {
    owner = "JensWalter";
    repo = "my-receipts";
    rev = "0b875ba0d5e50b9dda57c33dceb253a3503b9241";
    hash = "sha256-4/T0SHbmTp7KH18CrhjtJuUtdxsAHF69iygEg8Zyu7w=";
  };
  cord = fetchurl {
    url = "https://huggingface.co/datasets/naver-clova-ix/cord-v2/resolve/7f0115a4b758a71d6473b8d085751692da2fef98/data/test-00000-of-00001-9c204eb3f4e11791.parquet";
    hash = "sha256-UcZfF4j6/zkqvioLVbAj6yPpvlUcUJE46qOoMlFCJOc=";
  };
  wildReceipt = fetchurl {
    url = "https://huggingface.co/datasets/kaydee/wildreceipt/resolve/cedafaf3c8b0246c9fad68af29324d655715ad12/data/test-00000-of-00001.parquet";
    hash = "sha256-QyVHeKM7g65l+aFSsrVZoEP01COcTZA7SsoxXRKe/KA=";
  };
  expressExpense = fetchurl {
    url = "https://zenodo.org/api/records/13688441/files/Dataset.zip/content";
    name = "express-expense.zip";
    hash = "sha256-Lf0seIQarr/J7zg1glcamghaOQXXYeazOCkIxD5wj88=";
  };
  python = python3.withPackages (p: [
    p.opencv4
    p.pyarrow
  ]);
in
runCommand "receipt-photos"
  {
    nativeBuildInputs = [
      poppler-utils
      python
      unzip
    ];
  }
  ''
    unzip -q ${expressExpense} -d express
    mkdir $out
    python ${./prepare.py} ${../../composeApp/src/androidHostTest/resources/receipts/labels.jsonl} \
      ${myReceipts} ${cord} ${wildReceipt} express $out
  ''
