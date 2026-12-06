#!/bin/sh
# 地脉直连 App 构建（不依赖 Gradle）：aapt2 -> javac -> d8 -> zipalign -> apksigner
# 用法：sh app/build.sh
# 依赖：Android SDK build-tools 34 + platforms/android-34，可通过 ANDROID_SDK 覆盖
SDK=${ANDROID_SDK:-/opt/android-sdk}
BT=$SDK/build-tools/34.0.0
PLAT=$SDK/platforms/android-34/android.jar
AAPT2=${AAPT2:-$BT/aapt2}
ZIPALIGN=${ZIPALIGN:-$BT/zipalign}
PROJ=$(cd "$(dirname "$0")" && pwd)
SRC=$PROJ/src/main
OUT=$PROJ/build
KEYSTORE=$PROJ/debug.keystore

rm -rf "$OUT"
mkdir -p "$OUT/gen" "$OUT/classes" "$OUT/dex"

echo '== 1. 编译资源 =='
"$AAPT2" compile --dir "$SRC/res" -o "$OUT/res.zip" || exit 1

echo '== 2. 链接资源 =='
"$AAPT2" link -o "$OUT/base.apk" -I "$PLAT" \
  --manifest "$SRC/AndroidManifest.xml" \
  --java "$OUT/gen" \
  --min-sdk-version 24 --target-sdk-version 34 \
  --version-code 5 --version-name 2.3 "$OUT/res.zip" || exit 1

echo '== 3. 编译 Java =='
find "$SRC/java" "$OUT/gen" -name '*.java' > "$OUT/sources.txt"
javac -encoding UTF-8 -source 11 -target 11 -classpath "$PLAT" -nowarn -d "$OUT/classes" @"$OUT/sources.txt" || exit 1

echo '== 4. dex =='
find "$OUT/classes" -name '*.class' > "$OUT/classes.txt"
"$BT/d8" --lib "$PLAT" --min-api 24 --output "$OUT/dex" $(cat "$OUT/classes.txt") || exit 1

echo '== 5. 打包 =='
cp "$OUT/base.apk" "$OUT/unsigned.apk"
python3 - "$OUT/unsigned.apk" "$OUT/dex/classes.dex" <<'PY' || exit 1
import sys, zipfile
apk, dex = sys.argv[1], sys.argv[2]
with zipfile.ZipFile(apk, 'a', zipfile.ZIP_DEFLATED) as z:
    z.write(dex, 'classes.dex')
print('classes.dex 已加入 APK')
PY

"$ZIPALIGN" -f 4 "$OUT/unsigned.apk" "$OUT/aligned.apk" || exit 1

echo '== 6. 签名 =='
if [ ! -f "$KEYSTORE" ]; then
  keytool -genkeypair -keystore "$KEYSTORE" -storepass android -keypass android \
    -alias androiddebugkey -keyalg RSA -keysize 2048 -validity 10950 \
    -dname "CN=Android Debug,O=Android,C=US" > /dev/null 2>&1
fi
"$BT/apksigner" sign --ks "$KEYSTORE" --ks-pass pass:android --key-pass pass:android \
  --ks-key-alias androiddebugkey --out "$PROJ/VoidCloud.apk" "$OUT/aligned.apk" || exit 1

echo '== 7. 校验 =='
"$BT/apksigner" verify --print-certs "$PROJ/VoidCloud.apk" | head -3
ls -l "$PROJ/VoidCloud.apk"
