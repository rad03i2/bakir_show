#!/usr/bin/env bash
# Create a separate per-user installation. The managed assembly keeps its name for Avalonia resources.
set -euo pipefail
cd "$(dirname "$0")/.."
export PATH="$PATH:$HOME/.dotnet/tools"
VER=$(grep -oP '(?<=<Version>)[^<]+' desktop/Directory.Build.props)
command -v vpk >/dev/null || dotnet tool install -g vpk --version 1.2.161
rm -rf build/publish-win build/vpk
dotnet publish desktop/src/Makhzan.App -c Release -r win-x64 -o build/publish-win
rm -f build/publish-win/*.pdb
mv build/publish-win/Makhzan.exe build/publish-win/BakirShow.exe
vpk '[win]' pack --packId BakirShow --packVersion "$VER" --packDir build/publish-win --mainExe BakirShow.exe \
  --runtime win-x64 --packTitle "مخزن ئاڤا" --packAuthors "رضوان عبد الهادي" --shortcuts StartMenu --icon desktop/src/Makhzan.App/Assets/icon.ico --outputDir build/vpk
mkdir -p build/dist
cp build/vpk/BakirShow-win-Setup.exe build/dist/
cp build/publish-win/BakirShow.exe "build/dist/BakirShow-$VER-windows-x64.exe"
