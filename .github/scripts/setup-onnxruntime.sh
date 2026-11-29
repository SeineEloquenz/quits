#!/usr/bin/env bash
# Installs what the buildOnnxRuntime Gradle task needs on a GitHub Ubuntu runner.
set -euo pipefail

ndk=$(sed -n 's/^ *ndkVersion = "\(.*\)"$/\1/p' androidApp/build.gradle.kts)

sudo apt-get update -q
sudo apt-get install -qy ninja-build python3-flatbuffers
# yes is cut off once sdkmanager stops reading, which pipefail would otherwise count as a failure.
(yes || true) | "$ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager" --install \
    "ndk;$ndk" "platforms;android-34" "build-tools;34.0.0"
