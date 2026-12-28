#!/bin/bash
# Membangun APK rilis dan menulis versi.txt ke folder tujuan (cabang `rilis`).
# Pakai: MOVIE24_KUNCI=/folder/kunci ANDROID_HOME=/sdk alat/rilis.sh <folder tujuan> "catatan singkat" [opsi gradle...]
# Folder kunci berisi movie24.keystore, kunci.properties, lama-debug.keystore, dan silsilah.bin. Jangan diunggah.
set -euo pipefail
tujuan=$(realpath "$1"); catatan=$2; shift 2
cd "$(dirname "$0")/.."
export SANDI=$(sed -n 's/^password=//p' "$MOVIE24_KUNCI/kunci.properties")
alat=$(ls -d "$ANDROID_HOME"/build-tools/* | sort -V | tail -1)
lama=(--ks "$MOVIE24_KUNCI/lama-debug.keystore" --ks-pass pass:android --ks-key-alias androiddebugkey)
baru=(--ks "$MOVIE24_KUNCI/movie24.keystore" --ks-pass env:SANDI --ks-key-alias movie24)

./gradlew "$@" assembleRelease --console=plain -q
apk=app/build/outputs/apk/release/app-release.apk
versi=$("$alat/aapt2" dump badging $apk | sed -n "s/^package:.*versionName='\([^']*\)'.*/\1/p")
kode=$("$alat/aapt2" dump badging $apk | sed -n "s/^package:.*versionCode='\([^']*\)'.*/\1/p")

# Versi sampai 0.10.1 memakai kunci debug. Silsilah membuktikan ke Android bahwa kunci baru penerusnya.
silsilah=$MOVIE24_KUNCI/silsilah.bin
[ -f "$silsilah" ] || "$alat/apksigner" rotate --out "$silsilah" --old-signer "${lama[@]}" --new-signer "${baru[@]}"
file=Movie24-$versi.apk
"$alat/apksigner" sign --lineage "$silsilah" --min-sdk-version 29 --rotation-min-sdk-version 29 \
  --v1-signing-enabled false --v2-signing-enabled false --v4-signing-enabled false \
  "${lama[@]}" --next-signer "${baru[@]}" --out "$tujuan/$file" $apk
printf 'versionCode=%s\nversionName=%s\nfile=%s\nsha256=%s\nnotes=%s\n' \
  "$kode" "$versi" "$file" "$(sha256sum "$tujuan/$file" | cut -d' ' -f1)" "$catatan" > "$tujuan/versi.txt"
cat "$tujuan/versi.txt"
