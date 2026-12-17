#!/bin/bash
set -euo pipefail
cd "$(dirname "$0")"
mkdir -p build dist
stage=$(mktemp -d "$PWD/build/release-XXXXXX")
trap 'rm -rf "$stage"' EXIT
app="$stage/LensLink"
mkdir -p "$app/runtime"
cp -R mac LensLink.apk 'Start LensLink.command' 'START HERE.txt' WebRTC-LICENSE.txt THIRD-PARTY.txt "$app/"
for arch in arm64 x64; do
  file="build/node-$arch.tar.gz"
  base="node-v22.24.0-darwin-$arch"
  if [[ ! -f $file ]]; then curl -fSL "https://nodejs.org/dist/v22.24.0/$base.tar.gz" -o "$file"; fi
  hash=3c50870c74752340f1413be9b5005f1b1d71dbbe8e1a890a9425568614a75b5b
  if [[ $arch == x64 ]]; then hash=c31d8e8e0312aa534472f9bbc08745cc00df11ec32038a29a52c34a486478741; fi
  echo "$hash  $file" | shasum -a 256 -c -
  mkdir "$app/runtime/$arch"
  tar -xOf "$file" "$base/bin/node" > "$app/runtime/$arch/node"
  chmod 755 "$app/runtime/$arch/node"
  tar -xOf "$file" "$base/LICENSE" > "$app/runtime/LICENSE"
done
chmod 644 "$app/LensLink.apk"
export COPYFILE_DISABLE=1
(cd "$stage" && zip -q -X -r LensLink-Mac.zip LensLink -x '*.DS_Store' '*/._*')
mv "$stage/LensLink-Mac.zip" dist/
cp LensLink.apk dist/
(cd dist && shasum -a 256 LensLink-Mac.zip LensLink.apk > SHA256SUMS.txt)
