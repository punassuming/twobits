#!/usr/bin/env bash
# Copies an app's release APKs to release asset names for one tag.
#
#   stage-release-apks.sh <apk-dir> <tag>
#
# An app built per chip type (ABI splits) has app-<abi>-release.apk files, and each becomes
# <tag>-<abi>.apk. Every file carries its chip type in its name, the phone's arm64-v8a one too,
# because updaters such as Obtainium pick among a release's APKs by matching the phone's chip
# types in the names: a main file with no chip type lost to the 32-bit one, which a 64-bit-only
# phone can't install. An app built as one file keeps it as <tag>.apk.
# Prints the path of the file a phone installs.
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
    arm64-v8a)
      cp "$apk" "$tag-$abi.apk"
      main="$tag-$abi.apk"
      ;;
    armeabi-v7a|x86|x86_64) cp "$apk" "$tag-$abi.apk" ;;
  esac
done

if [ -n "$main" ]; then
  echo "$main"
  exit 0
fi

# One file for every chip type (or a build without splits).
all=("$dir"/app-*release*.apk)
if [ ${#all[@]} -eq 0 ]; then
  echo "No release APK in $dir" >&2
  exit 1
fi
cp "${all[0]}" "$tag.apk"
echo "$tag.apk"
