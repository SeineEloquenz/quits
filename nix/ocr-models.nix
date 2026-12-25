# The OCR models and the operators ONNX Runtime needs for them, converted from PaddlePaddle's exports.
# The paths are those in the repository, where both are committed so that F-Droid can build without Nix.
{
  fetchurl,
  python3,
  runCommand,
}:
let
  fetch =
    {
      model,
      rev,
      file,
      hash,
    }:
    fetchurl {
      url = "https://huggingface.co/PaddlePaddle/PP-OCRv6_tiny_${model}_onnx/resolve/${rev}/${file}";
      inherit hash;
    };
  recRev = "2612ab37152ae0a677521bae4e1e3d4fb4cf7c30";

  detection = fetch {
    model = "det";
    rev = "2ba1506c0380b8f0b03dd142459aac66d4421f6c";
    file = "inference.onnx";
    hash = "sha256-GTuregT8ppmmyC5qu1uBvbKBd/Cr1AYlUrBJCNr7Gfg=";
  };
  recognition = fetch {
    model = "rec";
    rev = recRev;
    file = "inference.onnx";
    hash = "sha256-nvZ21u08iCVqLZLGQMRPJbDECUfhEbFLi+j1lAkVY+Y=";
  };
  recognitionConfig = fetch {
    model = "rec";
    rev = recRev;
    file = "inference.yml";
    hash = "sha256-ZhcCELrVOOg//zxKOGflR9a/ILUNZLIDR8S5E/MDTqE=";
  };

  python = python3.withPackages (p: [
    p.flatbuffers
    p.onnx
    p.onnxruntime
    p.pyyaml
  ]);
in
runCommand "ocr-models" { nativeBuildInputs = [ python ]; } ''
  cp ${detection} det.onnx
  cp ${recognition} rec.onnx
  python -m onnxruntime.tools.convert_onnx_models_to_ort --target_platform arm .
  python - ${recognitionConfig} > dict.txt <<'PY'
  import sys, yaml
  print(*yaml.safe_load(open(sys.argv[1]))["PostProcess"]["character_dict"], sep="\n")
  PY
  install -Dm644 -t $out/models/ocr/v6-tiny det.ort rec.ort dict.txt
  mkdir -p $out/androidApp/onnxruntime
  {
    echo "# Operators the OCR models use, written by nix run .#update-ocr-models."
    grep -v '^#' required_operators.config
  } > $out/androidApp/onnxruntime/required_operators.config
''
