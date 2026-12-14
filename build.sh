#!/bin/sh
# Build the APK with Debian/Ubuntu's arm64 Android tooling (no Gradle, no Android Studio).
# Requires: openjdk-17-jdk-headless, aapt2, apksigner, zipalign, dalvik-exchange (dx), python3, keytool.
set -e

ROOT=$(cd "$(dirname "$0")" && pwd)
cd "$ROOT"

SDK=${ANDROID_SDK:-/usr/lib/android-sdk}
AJAR="$SDK/platforms/android-23/android.jar"
BT="$SDK/build-tools/29.0.3"
DX="$BT/dx"

rm -rf classes out
mkdir -p classes out

echo "[1/6] javac"
javac -encoding UTF-8 -source 8 -target 8 -classpath "$AJAR" -d classes \
    $(find src -name '*.java')

echo "[2/6] dx"
"$DX" --dex --min-sdk-version=23 --output=out/classes.dex classes

echo "[3/6] aapt2 compile/link"
aapt2 compile --dir res -o out/res.zip
aapt2 link -I "$AJAR" --manifest AndroidManifest.xml -A assets -o out/base.apk out/res.zip

echo "[4/6] add classes.dex"
python3 - <<'PY'
import shutil, zipfile
shutil.copy('out/base.apk', 'out/unaligned.apk')
with zipfile.ZipFile('out/unaligned.apk', 'a') as archive:
    archive.write('out/classes.dex', 'classes.dex')
PY

echo "[5/6] zipalign"
zipalign -p -f 4 out/unaligned.apk out/aligned.apk

echo "[6/6] sign"
if [ ! -f pet.keystore ]; then
    keytool -genkeypair -keystore pet.keystore -alias pet -keyalg RSA -keysize 2048 \
        -validity 10000 -storepass android -keypass android \
        -dname "CN=PetFloat, O=DSHA, C=CN"
fi
apksigner sign --ks pet.keystore --ks-pass pass:android --key-pass pass:android \
    --out out/petfloat.apk out/aligned.apk
apksigner verify out/petfloat.apk

echo "built: $ROOT/out/petfloat.apk"
