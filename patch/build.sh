#!/usr/bin/env bash
set -euo pipefail

if [[ $# != 5 ]]; then
    echo "Usage: bash patch/build.sh TOOLS_DIR BUILD_DIR BASELINE_APK KEYSTORE OUTPUT_APK" >&2
    exit 2
fi
tools_dir=$(realpath "$1")
mkdir -p "$2"
build_dir=$(realpath "$2")
baseline=$(realpath "$3")
key_store=$(realpath "$4")
output=$(realpath -m "$5")
patch_dir=$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)
morphe="$tools_dir/morphe-desktop-2.6.3-all.jar"
android="$tools_dir/android-4.1.1.4.jar"
compiler="$tools_dir/ecj-3.40.0.jar"
jadx="$tools_dir/jadx/lib/jadx-1.5.7-all.jar"

java -jar "$compiler" -proc:none -17 -cp "$morphe" -d "$build_dir/host" "$patch_dir/PatchApk.java"
java -jar "$compiler" -proc:none -8 -cp "$android" -d "$build_dir/device" "$patch_dir/CtrlGesture.java" "$patch_dir/TextSelection.java"
java -cp "$jadx" com.android.tools.r8.D8 --no-desugaring --min-api 23 --lib "$android" \
    --output "$build_dir/bridge.zip" "$build_dir"/device/dev/gboard/ctrl/*.class
unzip -p "$build_dir/bridge.zip" classes.dex > "$build_dir/bridge.dex"
unzip -p "$baseline" classes.dex > "$build_dir/input.dex"
java -cp "$morphe:$build_dir/host" PatchApk inject \
    "$build_dir/input.dex" "$build_dir/bridge.dex" "$build_dir/patched.dex"
python3 "$patch_dir/repack.py" "$baseline" "$build_dir/patched.dex" \
    "$build_dir/bridge.dex" "$build_dir/unsigned.apk"
java -cp "$morphe:$build_dir/host" PatchApk sign \
    "$build_dir/unsigned.apk" "$output" "$key_store" "$baseline"
unzip -tq "$output"
