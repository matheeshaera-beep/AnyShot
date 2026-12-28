#!/usr/bin/env bash
set -euo pipefail
shopt -s nullglob

tag=${1:?Expected a release tag}
readonly expected_cert=6db42dcc7091c2deb525245949d0776fec7166b88752203c742aaf872e44c41e
mapfile -t signers < <(printf '%s\n' "${ANDROID_HOME:?}/build-tools/"*/apksigner | sort -V)
apksigner=${signers[-1]}
if [[ ! -x "$apksigner" ]]; then
  echo "Android SDK apksigner is required." >&2
  exit 1
fi

# Only expose a distribution directory once both exact files have passed.
stage=$(mktemp -d .release.XXXXXXXX)
trap 'rm -rf "$stage"' EXIT
for edition in standard power; do
  files=(app/build/outputs/apk/"$edition"/release/*.apk)
  if (( ${#files[@]} != 1 )); then
    echo "Expected one $edition release APK, found ${#files[@]}." >&2
    exit 1
  fi
  suffix=""
  if [[ "$edition" == power ]]; then suffix="-power"; fi
  apk="$stage/AnyShot-$tag$suffix.apk"
  cp "${files[0]}" "$apk"
  report=$("$apksigner" verify --print-certs "$apk")
  # Build Tools 36 prints "Signer #1", while 37 prints "V3.0 Signer".
  digest=$(awk '/certificate SHA-256 digest:/ && /Signer/ {print tolower($NF)}' <<< "$report")
  if [[ "$digest" != "$expected_cert" ]]; then
    echo "Expected exactly one AnyShot release certificate for $edition." >&2
    exit 1
  fi
  echo "Verified $edition release signature."
done
(cd "$stage" && sha256sum ./*.apk > SHA256SUMS.txt)
mv -T "$stage" dist
