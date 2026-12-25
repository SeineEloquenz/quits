{
  description = "Quits — expense-splitting app + sync relay";

  inputs = {
    nixpkgs.url = "github:NixOS/nixpkgs/nixos-unstable";
    rust-overlay = {
      url = "github:oxalica/rust-overlay";
      inputs.nixpkgs.follows = "nixpkgs";
    };
  };

  outputs =
    {
      self,
      nixpkgs,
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
            cp -r --no-preserve=mode ${pkgs.callPackage ./nix/ocr-models.nix { }}/. .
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
            cd ${pkgs.callPackage ./nix/ocr-models.nix { }}
            diff -r models ${./models}
            diff androidApp/onnxruntime/required_operators.config ${./androidApp/onnxruntime/required_operators.config}
            touch $out
          '';
        }
      );

      formatter = forAllSystems (system: (import nixpkgs { inherit system; }).nixfmt-rfc-style);
    };
}
