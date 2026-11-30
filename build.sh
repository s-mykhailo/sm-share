#!/bin/sh
# Build without Gradle. Needs JDK 17+ and Android SDK (platforms;android-34, build-tools;34.0.0).
# Signing: reads keystore.properties (storeFile/storePassword/keyAlias/keyPassword).
set -e
cd "$(dirname "$0")"
[ -f keystore.properties ] || { echo "keystore.properties missing" >&2; exit 1; }
KS=$(sed -n 's/^storeFile=//p' keystore.properties)
SM_KS_PASS=$(sed -n 's/^storePassword=//p' keystore.properties)
KEY_ALIAS=$(sed -n 's/^keyAlias=//p' keystore.properties)
KEY_PASS=$(sed -n 's/^keyPassword=//p' keystore.properties)
SDK=${ANDROID_HOME:-$HOME/Android/Sdk}
BT=$SDK/build-tools/35.0.0
JAR=$SDK/platforms/android-35/android.jar
rm -rf build && mkdir -p build/gen build/classes build/dex

$BT/aapt2 compile --dir res -o build/res.zip
$BT/aapt2 link -o build/base.apk -I $JAR --manifest AndroidManifest.xml \
  --java build/gen --min-sdk-version 26 --target-sdk-version 35 \
  --version-code 7 --version-name 2.1.1-beta build/res.zip

javac -source 11 -target 11 -encoding UTF-8 -Xlint:-options -classpath $JAR \
  -d build/classes $(find src build/gen -name '*.java')
$BT/d8 --release --min-api 26 --lib $JAR --output build/dex $(find build/classes -name '*.class')

cp build/base.apk build/unsigned.apk
python3 -c "import zipfile; zipfile.ZipFile('build/unsigned.apk','a',zipfile.ZIP_DEFLATED).write('build/dex/classes.dex','classes.dex')"
$BT/zipalign -f -p 4 build/unsigned.apk build/aligned.apk

$BT/apksigner sign --ks "$KS" --ks-pass "pass:$SM_KS_PASS" --ks-key-alias "$KEY_ALIAS" --key-pass "pass:$KEY_PASS" \
  --out SM-Share.apk build/aligned.apk
$BT/apksigner verify SM-Share.apk && ls -la SM-Share.apk
