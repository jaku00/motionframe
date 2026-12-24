#!/bin/bash
# Build and sign MotionFrame without Gradle.
# Usage: build.sh <build-tools dir> <android.jar>
# Environment (optional):
#   VERSION_NAME  default: the VERSION file, e.g. 2.2.0  -> versionCode = 2*10000 + 2*100 + 0
#   KEYSTORE      signing key, default motionframe.keystore (or kuvakehys.keystore if that exists);
#                 created when missing, except on CI
#   KS_PASS       key password, default kuvakehys
#   KS_ALIAS      key alias, default k
set -e
BT=$1; AJ=$2
cd "$(dirname "$0")"
VERSION_NAME=${VERSION_NAME:-$(tr -d ' \r\n' < VERSION)}
IFS=. read -r MA MI PA <<< "$VERSION_NAME"
VERSION_CODE=$(( ${MA:-0} * 10000 + ${MI:-0} * 100 + ${PA:-0} ))
if [ -z "$KEYSTORE" ]; then
  KEYSTORE=motionframe.keystore
  [ ! -f "$KEYSTORE" ] && [ -f kuvakehys.keystore ] && KEYSTORE=kuvakehys.keystore
fi
export KS_PASS=${KS_PASS:-kuvakehys}
KS_ALIAS=${KS_ALIAS:-k}
echo "MotionFrame $VERSION_NAME ($VERSION_CODE)"

rm -rf build; mkdir -p build/classes build/dex
"$BT"/aapt2 compile --dir res -o build/res.zip
"$BT"/aapt2 link -I "$AJ" --manifest AndroidManifest.xml -o build/base.apk build/res.zip --java build/gen \
  --min-sdk-version 23 --target-sdk-version 23 --version-code "$VERSION_CODE" --version-name "$VERSION_NAME" --replace-version -A assets
javac -nowarn --release 8 -encoding UTF-8 -cp "$AJ" -d build/classes $(find src build/gen -name '*.java')
# Old d8 versions cannot read the MethodParameters attribute that newer javac emits
python3 strip_mp.py $(find build/classes -name "*.class")
java -cp "$BT"/lib/d8.jar com.android.tools.r8.D8 --release --min-api 23 --lib "$AJ" --output build/dex $(find build/classes -name '*.class')
cp build/base.apk build/unsigned.apk
(cd build/dex && zip -q ../unsigned.apk classes.dex)
"$BT"/zipalign -f -p 4 build/unsigned.apk build/aligned.apk
if [ ! -f "$KEYSTORE" ]; then
  if [ -n "$CI" ]; then echo "Signing key missing: $KEYSTORE" >&2; exit 1; fi
  keytool -genkeypair -keystore "$KEYSTORE" -alias "$KS_ALIAS" -keyalg RSA -keysize 2048 -validity 20000 \
    -storepass "$KS_PASS" -keypass "$KS_PASS" -dname "CN=MotionFrame" >/dev/null 2>&1
fi
java -jar "$BT"/lib/apksigner.jar sign --ks "$KEYSTORE" --ks-key-alias "$KS_ALIAS" --ks-pass env:KS_PASS --key-pass env:KS_PASS \
  --out build/MotionFrame.apk build/aligned.apk
java -jar "$BT"/lib/apksigner.jar verify build/MotionFrame.apk
SHA=$(sha256sum build/MotionFrame.apk | cut -d' ' -f1)
printf '{"package":"fi.zukovits.kuvakehys","versionCode":%d,"versionName":"%s","sha256":"%s"}\n' \
  "$VERSION_CODE" "$VERSION_NAME" "$SHA" > build/version.json
ls -la build/MotionFrame.apk; cat build/version.json
