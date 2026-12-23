#!/usr/bin/env bash
set -euo pipefail

HERE=$(cd "$(dirname "$0")" && pwd)
[ -f "$HERE/build.local.sh" ] && . "$HERE/build.local.sh"
CAR_LIBS=${CAR_LIBS:-$HERE/libs/car-app}
GOOGLE=https://dl.google.com/android/maven2
CENTRAL=https://repo1.maven.org/maven2

mkdir -p "$CAR_LIBS"
grep -v '^#' "$HERE/car-libs.txt" | while read -r coordinate type repository sha256; do
  IFS=: read -r group artifact version <<< "$coordinate"
  file=$artifact-$version.$type
  if [ -f "$CAR_LIBS/$file" ] && echo "$sha256  $CAR_LIBS/$file" | sha256sum -c --quiet - >/dev/null 2>&1; then
    continue
  fi
  base=$GOOGLE
  [ "$repository" = central ] && base=$CENTRAL
  curl -fsS -o "$CAR_LIBS/$file" "$base/${group//.//}/$artifact/$version/$file"
  echo "$sha256  $CAR_LIBS/$file" | sha256sum -c --quiet - || { rm -f "$CAR_LIBS/$file"; echo "checksum mismatch: $file" >&2; exit 1; }
done
echo "CAR LIBS READY $CAR_LIBS"
