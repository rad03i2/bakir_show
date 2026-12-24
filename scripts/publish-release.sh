#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
repo=rad03i2/bakir_show
[[ "$GITHUB_REPOSITORY" == "$repo" && "$GITHUB_REF" == refs/heads/main ]]
ver=$(grep -oP '(?<=<Version>)[^<]+' desktop/Directory.Build.props)
if gh release view "v$ver" --repo "$repo" >/dev/null 2>&1; then exit 0; fi
(cd build/dist && sha256sum BakirShow-win-Setup.exe "BakirShow-$ver-windows-x64.exe" "BakirShow-$ver.apk" > SHA256SUMS.txt && cat SHA256SUMS.txt)
gh release create "v$ver" build/dist/* --repo "$repo" --target "$GITHUB_SHA" --title "مخزن ئاڤا $ver" --notes-file RELEASE_NOTES.md
