#!/bin/bash
# 天依桌面构建脚本：不依赖 Gradle，直接用 SDK 工具链
set -euo pipefail
cd "$(dirname "$0")"
SDK=~/Library/Android/sdk
BT=$SDK/build-tools/35.0.0
PLAT=$SDK/platforms/android-28/android.jar
VC=${VC:-$(date +%y%m%d%H)}
rm -rf build && mkdir -p build/gen build/classes build/dex
$BT/aapt2 compile --dir res -o build/res.zip
# 本地私有资源（如个人图标）覆盖公开资源；private/ 不进仓库
if [ -d private/res ]; then $BT/aapt2 compile --dir private/res -o build/private.zip; OVERLAY="-R build/private.zip"; else OVERLAY=""; fi
$BT/aapt2 link -o build/base.apk -I $PLAT --manifest AndroidManifest.xml --java build/gen build/res.zip $OVERLAY -A assets \
  --min-sdk-version 24 --target-sdk-version 28 --version-code $VC --version-name "1.0.$VC"
javac -nowarn -encoding UTF-8 --release 8 -cp $PLAT -d build/classes $(find build/gen src -name '*.java') 2>&1 | grep -E "错误|error|Error" -A3 && { echo "javac failed"; exit 1; } || true
$BT/d8 --min-api 24 --lib $PLAT --output build/dex $(find build/classes -name '*.class')
cp build/base.apk build/unsigned.apk
(cd build/dex && zip -q -j ../unsigned.apk classes.dex)
$BT/zipalign -f 4 build/unsigned.apk build/aligned.apk
[ -f debug.keystore ] || keytool -genkeypair -keystore debug.keystore -storepass android -keypass android \
  -alias home -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=Tianyi Home" >/dev/null 2>&1
$BT/apksigner sign --ks debug.keystore --ks-pass pass:android --key-pass pass:android --out build/tianyi-home.apk build/aligned.apk
ls -la build/tianyi-home.apk
