#!/usr/bin/env bash
# Assembles the GitHub Pages site into _site/ (or the directory given).
# Run from the repository root: site/build.sh [outdir]
# Static files only: it never runs Gradle or builds the app. The phone screens are
# the store screenshots in fastlane/ (cropped to WebP with cwebp when available,
# otherwise copied as PNG); site/render.py renders PRIVACY.md into privacy.html and
# checks the page's permission table against the manifest and the CI allowlist.
set -euo pipefail
out=${1:-_site}
shots=fastlane/metadata/android/en-US/images/phoneScreenshots

rm -rf "$out"
mkdir -p "$out/shots"
cp site/index.html site/style.css site/app.js site/favicon.svg site/og.png \
   site/404.html site/privacy.html site/robots.txt site/sitemap.xml "$out"/

# Latest release tag, when tags are available (CI fetches them).
tag=$(git describe --tags --abbrev=0 2>/dev/null || true)

# The store screenshots are 1200x2400 with 60 px of padding on each side; the
# phone frames on the page want the bare 1080x2400 screen, at half size.
fallback=()
if command -v cwebp >/dev/null; then
  for f in "$shots"/[0-9].png; do
    n=$(basename "$f" .png)
    cwebp -quiet -q 82 -crop 60 0 1080 2400 -resize 540 0 "$f" -o "$out/shots/$n.webp" || fallback+=("$n")
  done
  # The share sheet alone, 4:5, for the features list.
  cwebp -quiet -q 82 -crop 60 1050 1080 1350 -resize 540 0 "$shots/4.png" -o "$out/shots/4-sheet.webp" || fallback+=("4-sheet")
else
  echo "cwebp not found: the page will use the PNG screenshots as they are" >&2
  for f in "$shots"/[0-9].png; do fallback+=("$(basename "$f" .png)"); done
  fallback+=("4-sheet")
fi
for n in ${fallback[@]+"${fallback[@]}"}; do
  src=${n%-sheet}
  cp "$shots/$src.png" "$out/shots/$src.png"
  sed -i.bak "s|shots/$n\\.webp|shots/$src.png|g" "$out/index.html" && rm -f "$out/index.html.bak"
done

python3 site/render.py "$out" "$tag"
ls -la "$out" "$out/shots"
