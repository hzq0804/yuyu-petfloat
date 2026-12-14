#!/bin/sh
# 用法：
#   sh build-local.sh          出分装版（鱼鱼 + 鱼鱼的手）
#   sh build-local.sh public   出大众单包版
#   sh build-local.sh both     两个一起出
set -e
ROOT=$(cd "$(dirname "$0")" && pwd); cd "$ROOT"

if [ "$1" = "both" ]; then
  sh "$0" public
  sh "$0" split
  ls -l out/petfloat.apk out-split/petfloat-split.apk
  exit 0
fi

if [ "$1" = "split" ]; then MAN=AndroidManifest.xml; OUTDIR=out-split; OUT=petfloat-split.apk
else MAN=AndroidManifest-public.xml; OUTDIR=out; OUT=petfloat.apk; fi

SDK=/home/user/android-sdk
AJAR="$SDK/platforms/android-34/android.jar"
BT="$SDK/android-14"
rm -rf classes "$OUTDIR"; mkdir -p classes "$OUTDIR"
echo "[1/6] javac"
/home/user/jdk/bin/javac -encoding UTF-8 -source 8 -target 8 -nowarn -classpath "$AJAR:libs/xz-1.9.jar" -d classes $(find src -name '*.java') 2>&1 | grep -v "^Note" || true
echo "[2/6] d8"
"$BT/d8" --min-api 23 --lib "$AJAR" --output "$OUTDIR" libs/xz-1.9.jar $(find classes -name '*.class')
echo "[3/6] aapt2"
"$BT/aapt2" compile --dir res -o "$OUTDIR/res.zip"
"$BT/aapt2" link -I "$AJAR" --manifest "$MAN" -A assets -o "$OUTDIR/base.apk" "$OUTDIR/res.zip"
echo "[4/6] dex"
python3 -c "
import shutil,zipfile,os,glob
shutil.copy('$OUTDIR/base.apk','$OUTDIR/unaligned.apk')
z=zipfile.ZipFile('$OUTDIR/unaligned.apk','a',zipfile.ZIP_STORED)
z.write('$OUTDIR/classes.dex','classes.dex')
for so in glob.glob('libs/arm64-v8a/*.so'):
    z.write(so,'lib/arm64-v8a/'+os.path.basename(so))
z.close()"
echo "[5/6] zipalign"
"$BT/zipalign" -p -f 4 "$OUTDIR/unaligned.apk" "$OUTDIR/aligned.apk"
echo "[6/6] sign"
if [ ! -f pet.keystore ]; then /home/user/jdk/bin/keytool -genkeypair -keystore pet.keystore -alias pet -keyalg RSA -keysize 2048 -validity 10000 -storepass android -keypass android -dname "CN=PetFloat, O=DSHA, C=CN" 2>/dev/null; fi
java -jar "$BT/lib/apksigner.jar" sign --ks pet.keystore --ks-pass pass:android --key-pass pass:android --out "$OUTDIR/$OUT" "$OUTDIR/aligned.apk"
java -jar "$BT/lib/apksigner.jar" verify "$OUTDIR/$OUT" && echo OK
ls -l "$OUTDIR/$OUT"
