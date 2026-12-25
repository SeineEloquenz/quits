{
  description = "Quits — expense-splitting app + sync relay";

  inputs = {
    nixpkgs.url = "github:NixOS/nixpkgs/nixos-unstable";
    # Converts the OCR models, whose bytes depend on the ONNX Runtime version.
    nixpkgs-ocr-models.url = "github:NixOS/nixpkgs/23bf3288d87fd6d46b0f2ef6e7050b770839f5d6";
    rust-overlay = {
      url = "github:oxalica/rust-overlay";
      inputs.nixpkgs.follows = "nixpkgs";
    };
  };

  outputs =
    {
      self,
      nixpkgs,
      nixpkgs-ocr-models,
      rust-overlay,
    }:
    let
      systems = [
        "x86_64-linux"
        "aarch64-linux"
      ];

      forAllSystems =
        f:
        builtins.listToAttrs (
          map (system: {
            name = system;
            value = f system;
          }) systems
        );

      ocrModels =
        system: nixpkgs-ocr-models.legacyPackages.${system}.callPackage ./nix/ocr-models.nix { };
    in
    {
      packages = forAllSystems (
        system:
        let
          pkgs = import nixpkgs { inherit system; };
          server = pkgs.callPackage ./nix/server.nix { };
        in
        {
          inherit server;
          default = server;
          server-image = pkgs.callPackage ./nix/image.nix { inherit server; };
        }
      );

      nixosModules = {
        quits-server = ./nix/module.nix;
        quits-web = ./nix/web-module.nix;
        default = self.nixosModules.quits-server;
      };

      apps = forAllSystems (
        system:
        let
          pkgs = import nixpkgs { inherit system; };
          app = program: {
            type = "app";
            inherit program;
          };
        in
        {
          default = app "${self.packages.${system}.server}/bin/quits-server";
          update-ocr-models = app "${pkgs.writeShellScript "update-ocr-models" ''
            cd "$(${pkgs.git}/bin/git rev-parse --show-toplevel)"
            cp -r --no-preserve=mode ${ocrModels system}/. .
          ''}";
          update-receipt-ocr = app "${pkgs.writeShellScript "update-receipt-ocr" ''
            cd "$(${pkgs.git}/bin/git rev-parse --show-toplevel)"
            export RECEIPT_PHOTOS=${pkgs.callPackage ./nix/receipt-photos { }}
            export LD_LIBRARY_PATH=${pkgs.stdenv.cc.cc.lib}/lib
            exec nix develop -c env -u LOCAL_COMPOSE_KIT ./gradlew :composeApp:testAndroidHostTest --rerun --tests '*ReceiptOcrRecorder'
          ''}";
        }
      );

      devShells = forAllSystems (
        system:
        import ./shell.nix {
          inherit system nixpkgs rust-overlay;
        }
      );

      checks = forAllSystems (
        system:
        let
          pkgs = import nixpkgs { inherit system; };
        in
        {
          otel = pkgs.callPackage ./nix/tests/otel.nix { module = ./nix/module.nix; };
          ocr-models = pkgs.runCommand "ocr-models-are-current" { } ''
            cd ${ocrModels system}
            diff -r models ${./models}
            diff androidApp/onnxruntime/required_operators.config ${./androidApp/onnxruntime/required_operators.config}
            touch $out
          '';
        }
      );

      formatter = forAllSystems (system: (import nixpkgs { inherit system; }).nixfmt-rfc-style);
    };
}
