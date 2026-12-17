#!/usr/bin/env bash
set -euo pipefail
ROOT=/tmp/glenkart
APP=$ROOT/app
BUILD=$ROOT/build
SDK=/tmp/gta-apk-tools/android-sdk
BT=$SDK/build-tools/34.0.0
ANDROID_JAR=$SDK/platforms/android-34/android.jar
AAPT2=$BT/aapt2
D8=$BT/d8
ZIPALIGN=$BT/zipalign
APKSIGNER=$BT/apksigner
KEYSTORE=/tmp/gta-apk-tools/keystore/debug.keystore

rm -rf "$BUILD"
mkdir -p "$BUILD/rescomp" "$BUILD/obj" "$BUILD/dex" "$BUILD/apk" "$BUILD/flats" "$BUILD/gen" "$BUILD/classes"

echo "[1] aapt2 compile"
$AAPT2 compile -o "$BUILD/flats/" --dir "$APP/res"

echo "[2] aapt2 link"
$AAPT2 link -o "$BUILD/apk/base.apk" \
  -I "$ANDROID_JAR" \
  --manifest "$APP/AndroidManifest.xml" \
  --java "$BUILD/gen" \
  --auto-add-overlay \
  "$BUILD/flats"/*.flat

echo "[3] javac"
javac --release 11 -cp "$ANDROID_JAR" -d "$BUILD/classes" \
  $(find "$BUILD/gen" -name '*.java') \
  "$APP/src/com/glencraft/glenkart/"*.java

echo "[4] d8 dex"
$D8 --lib "$ANDROID_JAR" --output "$BUILD/dex" $(find "$BUILD/classes" -name '*.class')

echo "[5] inject classes.dex"
python3 - <<'PY'
import zipfile, shutil
base='/tmp/glenkart/build/apk/base.apk'
out='/tmp/glenkart/build/apk/unsigned.apk'
shutil.copy(base, out)
with zipfile.ZipFile(out, 'a', compression=zipfile.ZIP_DEFLATED) as z:
    z.write('/tmp/glenkart/build/dex/classes.dex', 'classes.dex')
print('dex injected')
PY

echo "[6] zipalign"
$ZIPALIGN -f 4 "$BUILD/apk/unsigned.apk" "$BUILD/apk/aligned.apk"

echo "[7] sign"
$APKSIGNER sign --ks "$KEYSTORE" --ks-pass pass:android --key-pass pass:android \
  --ks-key-alias androiddebugkey --out "$ROOT/GlenKart-v0.1.apk" "$BUILD/apk/aligned.apk"

echo "[8] verify"
$APKSIGNER verify --verbose "$ROOT/GlenKart-v0.1.apk"
$AAPT2 dump badging "$ROOT/GlenKart-v0.1.apk" | head -25
ls -lh "$ROOT/GlenKart-v0.1.apk"
