#!/usr/bin/env bash
# 东秦课表 · 一键构建脚本（macOS / Linux / WSL / Git Bash）
# 用法：
#   ./build.sh                 # 自动探测 Android SDK
#   ANDROID_SDK_ROOT=/path/to/sdk ./build.sh
#   VERSION_CODE=9 VERSION_NAME=1.8 ./build.sh
# 依赖：JDK 8+（java/keytool 在 PATH）、Android SDK 的 build-tools 与 platforms、zip、unzip
set -euo pipefail
cd "$(dirname "$0")"

SDK="${ANDROID_SDK_ROOT:-${ANDROID_HOME:-}}"
if [ -z "$SDK" ] || [ ! -d "$SDK" ]; then
  echo "✗ 找不到 Android SDK，请设置 ANDROID_SDK_ROOT（例如 ~/Library/Android/sdk）" >&2
  exit 1
fi

pick_bt() { # 取版本号最大的 build-tools 目录
  for d in "$SDK"/build-tools/*/; do
    [ -x "$d/aapt2" ] || continue
    v=$(basename "$d"); k=$(echo "$v" | awk -F. '{printf "%03d%03d%03d",$1,$2,$3}')
    echo "$k $d"
  done | sort -n | tail -1 | cut -d' ' -f2- | sed 's#/$##'
}
pick_plat() { # 取 API 最高的 platform 目录
  for d in "$SDK"/platforms/android-*/; do
    [ -f "$d/android.jar" ] || continue
    v=$(basename "$d" | sed 's/android-//')
    echo "$(printf '%03d' "$v") $d"
  done | sort -n | tail -1 | cut -d' ' -f2- | sed 's#/$##'
}
BT="${BUILD_TOOLS_DIR:-$(pick_bt)}"
AJ="${ANDROID_JAR:-$(pick_plat)/android.jar}"
KS="${KEYSTORE:-$PWD/../keystore/debug.jks}"
ECJ="${ECJ_JAR:-$PWD/../tools/ecj.jar}"
KC="${VERSION_CODE:-}"
VN="${VERSION_NAME:-}"

[ -x "$BT/aapt2" ] || { echo "✗ build-tools 里没有 aapt2：$BT" >&2; exit 1; }
[ -f "$AJ" ]      || { echo "✗ 找不到 android.jar：$AJ（请安装 SDK Platform 33+）" >&2; exit 1; }
[ -f "$ECJ" ]     || { echo "✗ 找不到 ecj.jar：$ECJ" >&2; exit 1; }

# 可选：临时改版本号（不改源文件，构建前 sed 到临时清单）
MANIFEST=AndroidManifest.xml
if [ -n "$KC" ] || [ -n "$VN" ]; then
  cp "$MANIFEST" .manifest.tmp
  MANIFEST=.manifest.tmp
  [ -n "$KC" ] && sed -i.bak "s/versionCode=\"[0-9]*\"/versionCode=\"$KC\"/" "$MANIFEST"
  [ -n "$VN" ] && sed -i.bak "s/versionName=\"[^\"]*\"/versionName=\"$VN\"/" "$MANIFEST"
  rm -f "$MANIFEST.bak"
fi

echo "→ build-tools: $BT"
echo "→ android.jar: $AJ"

rm -rf out res.zip base.apk aligned.apk out.apk
mkdir -p out/classes out/gen

"$BT/aapt2" compile --dir res -o res.zip
"$BT/aapt2" link -o base.apk -I "$AJ" --manifest "$MANIFEST" res.zip -A assets --auto-add-overlay --java out/gen
java -jar "$ECJ" -source 8 -target 8 -bootclasspath "$AJ" -proc:none -d out/classes out/gen/com/neuq/tt/R.java java/com/neuq/tt/*.java
"$BT/d8" --min-api 21 --lib "$AJ" --output out out/classes/com/neuq/tt/*.class
( cd out && zip -q -u ../base.apk classes.dex )
"$BT/zipalign" -f 4 base.apk aligned.apk

mkdir -p "$(dirname "$KS")"
if [ ! -f "$KS" ]; then
  echo "→ 未找到签名库，自动生成 $KS"
  keytool -genkeypair -v -keystore "$KS" -storepass "${KS_PASS:-neuq123}" -keypass "${KS_PASS:-neuq123}" \
    -alias "${KS_ALIAS:-neuq}" -keyalg RSA -keysize 2048 -validity 10000 \
    -dname "CN=NEUQ Timetable, OU=Student, O=NEUQ, L=Qinhuangdao, S=Hebei, C=CN" >/dev/null
fi
"$BT/apksigner" sign --ks "$KS" --ks-pass "pass:${KS_PASS:-neuq123}" \
  --key-pass "pass:${KS_PASS:-neuq123}" --out out.apk aligned.apk

[ "$MANIFEST" = ".manifest.tmp" ] && rm -f .manifest.tmp

echo "✓ 构建完成：$(ls -l out.apk | awk '{print $5}') 字节"
"$BT/aapt2" dump badging out.apk | head -1
echo "asset md5:  $(unzip -p out.apk assets/index.html | md5sum | cut -d' ' -f1)"
echo "source md5: $(md5sum assets/index.html | cut -d' ' -f1)"
echo "安装：adb install -r out.apk"
