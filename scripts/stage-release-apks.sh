#!/usr/bin/env bash
# Copies an app's release APKs to release asset names for one tag.
#
#   stage-release-apks.sh <apk-dir> <tag>
#
# An app built per chip type (ABI splits) has app-<abi>-release.apk files: the arm64-v8a one, which
# every current phone runs, becomes <tag>.apk, and each other chip type's becomes <tag>-<abi>.apk
# (older 32-bit phones, Chromebooks and emulators). An app built as one file keeps it as <tag>.apk.
# Prints the path of <tag>.apk.
set -euo pipefail

dir="$1"
tag="$2"

shopt -s nullglob
splits=("$dir"/app-*-release.apk)
main=""
for apk in "${splits[@]}"; do
  name=$(basename "$apk")
  abi=${name#app-}
  abi=${abi%-release.apk}
  case "$abi" in
    arm64-v8a) main="$apk" ;;
    armeabi-v7a|x86|x86_64) cp "$apk" "$tag-$abi.apk" ;;
  esac
done

if [ -z "$main" ]; then
  # One file for every chip type (or a build without splits).
  all=("$dir"/app-*release*.apk)
  if [ ${#all[@]} -eq 0 ]; then
    echo "No release APK in $dir" >&2
    exit 1
  fi
  main="${all[0]}"
fi

cp "$main" "$tag.apk"
echo "$tag.apk"
