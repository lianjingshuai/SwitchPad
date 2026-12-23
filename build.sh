#!/usr/bin/env bash
set -euo pipefail

BASE="C:/Users/89703/AndroidTools"
JAVA="$BASE/jdk/bin/java.exe"
JAVAC="$BASE/jdk/bin/javac.exe"
KEYTOOL="$BASE/jdk/bin/keytool.exe"
BT="$BASE/sdk/android-14"
PLATFORM="$BASE/sdk/android-34-ext12/android.jar"
SRC="E:/手机手柄/app"
WORK="$BASE/switchpad"
OUT="E:/手机手柄"
VERSION_CODE=71
VERSION_NAME=4.0.11

rm -rf "$WORK"
mkdir -p "$WORK"
cp -r "$SRC/." "$WORK/"
cd "$WORK"

echo "[1/6] aapt2 compile"
"$BT/aapt2.exe" compile --dir res -o compiled.zip

echo "[2/6] aapt2 link"
"$BT/aapt2.exe" link -o unsigned.apk -I "$PLATFORM" \
  --manifest AndroidManifest.xml --java gen \
  --min-sdk-version 28 --target-sdk-version 34 \
  --version-code "$VERSION_CODE" --version-name "$VERSION_NAME" compiled.zip

echo "[3/6] javac"
mkdir -p classes
"$JAVAC" --release 8 -encoding UTF-8 -cp "$PLATFORM" -d classes \
  $(find src gen -name "*.java")

echo "[4/6] d8"
rm -rf dex
mkdir -p dex
"$JAVA" -cp "$BT/lib/d8.jar" com.android.tools.r8.D8 \
  --lib "$PLATFORM" --min-api 28 --output dex \
  $(find classes -name "*.class")

echo "[5/6] package"
python - <<'PY'
import zipfile
z = zipfile.ZipFile('unsigned.apk', 'a', zipfile.ZIP_DEFLATED)
z.write('dex/classes.dex', 'classes.dex')
z.close()
PY

if [ ! -f "$BASE/switchpad-debug.keystore" ]; then
  echo "[6/6] create debug keystore"
  "$KEYTOOL" -genkeypair -v -keystore "$BASE/switchpad-debug.keystore" -storepass android \
    -keypass android -alias switchpad -keyalg RSA -keysize 2048 -validity 10000 \
    -dname "CN=SwitchPad, OU=Dev, O=SwitchPad, L=CN, ST=CN, C=CN" > /dev/null
fi

echo "[6/6] align + sign"
"$BT/zipalign.exe" -f 4 unsigned.apk aligned.apk
"$JAVA" -jar "$BT/lib/apksigner.jar" sign --ks "$BASE/switchpad-debug.keystore" \
  --ks-pass pass:android --key-pass pass:android --ks-key-alias switchpad \
  --out SwitchPad.apk aligned.apk
"$JAVA" -jar "$BT/lib/apksigner.jar" verify --print-certs SwitchPad.apk | head -8
cp SwitchPad.apk "$OUT/SwitchPad-$VERSION_NAME.apk"
ls -lh "$OUT/SwitchPad-$VERSION_NAME.apk"
echo "BUILD_OK"
