#!/usr/bin/env bash
# 东秦课表 · 一键构建脚本（macOS / Linux / WSL / Git Bash）
# 用法：
#   ./build.sh                 # 自动探测 Android SDK
#   ANDROID_SDK_ROOT=/path/to/sdk ./build.sh
#   VERSION_CODE=60201 VERSION_NAME=6.2.1 ./build.sh
# 版本号规则：versionCode = MAJOR*10000 + MINOR*100 + PATCH，始终与 versionName 对齐
#   （6.2.1 → 60201，6.3.0 → 60300）；不要手填与 versionName 无关的裸计数器。
# 依赖：JDK 8+（java/keytool 在 PATH 或 JAVA_HOME 下）、Android SDK 的 build-tools 与 platforms、zip、unzip
set -euo pipefail
cd "$(dirname "$0")"

# ---- 平台适配 ----
# Windows（Git Bash / MSYS / Cygwin）下 build-tools 的工具是 *.exe / *.bat，且原生程序只认
# C:/... 形式的路径；这里统一处理，Linux / macOS 行为不变。
case "$(uname -s)" in
  MINGW* | MSYS* | CYGWIN*) WIN=1 ;;
  *) WIN=0 ;;
esac

# 转成原生程序（java / aapt2 / d8 / apksigner）能识别的路径
npath() {
  if [ "$WIN" = 1 ] && command -v cygpath >/dev/null 2>&1; then
    cygpath -m "$1"
  else
    printf '%s' "$1"
  fi
}

SDK="${ANDROID_SDK_ROOT:-${ANDROID_HOME:-}}"
if [ -z "$SDK" ] || [ ! -d "$SDK" ]; then
  echo "✗ 找不到 Android SDK，请设置 ANDROID_SDK_ROOT（例如 ~/Library/Android/sdk）" >&2
  exit 1
fi

pick_bt() { # 取版本号最大的 build-tools 目录
  for d in "$SDK"/build-tools/*/; do
    [ -x "${d}aapt2" ] || [ -x "${d}aapt2.exe" ] || [ -f "${d}aapt2.bat" ] || continue
    v=$(basename "$d"); k=$(echo "$v" | awk -F. '{printf "%03d%03d%03d",$1,$2,$3}')
    echo "$k $d"
  done | sort -n | tail -1 | cut -d' ' -f2- | sed 's#/$##'
}
pick_plat() { # 取 API 最高的 platform 目录
  for d in "$SDK"/platforms/android-*/; do
    [ -f "${d}android.jar" ] || continue
    v=$(basename "$d" | sed 's/android-//')
    echo "$(printf '%03d' "$v") $d"
  done | sort -n | tail -1 | cut -d' ' -f2- | sed 's#/$##'
}
BT="${BUILD_TOOLS_DIR:-$(pick_bt)}"
AJ="${ANDROID_JAR:-$(pick_plat)/android.jar}"
KS="${KEYSTORE:-$PWD/../buildenv/keystore/debug.jks}"
ECJ="${ECJ_JAR:-$PWD/../tools/ecj.jar}"
KC="${VERSION_CODE:-}"
VN="${VERSION_NAME:-}"

# 在 build-tools 里定位工具：Windows 上是 *.exe / *.bat，其他平台是裸名
bt_tool() {
  local n="$1" c
  for c in "$BT/$n.exe" "$BT/$n.bat" "$BT/$n"; do
    [ -f "$c" ] && { printf '%s' "$c"; return 0; }
  done
  return 1
}

AAPT2="$(bt_tool aapt2)" || { echo "✗ build-tools 里没有 aapt2：$BT" >&2; exit 1; }
D8="$(bt_tool d8)"       || { echo "✗ build-tools 里没有 d8：$BT" >&2; exit 1; }
ZIPALIGN="$(bt_tool zipalign)" || { echo "✗ build-tools 里没有 zipalign：$BT" >&2; exit 1; }
APKSIGNER="$(bt_tool apksigner)" || { echo "✗ build-tools 里没有 apksigner：$BT" >&2; exit 1; }

JAVA_BIN="${JAVA_BIN:-$(command -v java || true)}"
[ -n "$JAVA_BIN" ] || { echo "✗ 找不到 java，请安装 JDK 8+" >&2; exit 1; }

KEYTOOL_BIN="${KEYTOOL_BIN:-$(command -v keytool || true)}"
if [ -z "$KEYTOOL_BIN" ] && [ -n "${JAVA_HOME:-}" ]; then
  for c in "$JAVA_HOME/bin/keytool" "$JAVA_HOME/bin/keytool.exe"; do
    [ -x "$c" ] && KEYTOOL_BIN="$c" && break
  done
fi

[ -f "$AJ" ]  || { echo "✗ 找不到 android.jar：$AJ（请安装 SDK Platform 33+）" >&2; exit 1; }
[ -f "$ECJ" ] || { echo "✗ 找不到 ecj.jar：$ECJ" >&2; exit 1; }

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
echo "→ 平台: $( [ "$WIN" = 1 ] && echo 'Windows（Git Bash）' || echo 'Unix' )"

rm -rf out res.zip base.apk aligned.apk out.apk
mkdir -p out/classes out/gen

"$AAPT2" compile --dir res -o res.zip
# Manifest 不再声明 uses-sdk（由 Gradle 注入），这条旧构建链显式传 SDK 版本，保持与 build.gradle.kts 一致
"$AAPT2" link -o base.apk -I "$(npath "$AJ")" --manifest "$MANIFEST" \
  --min-sdk-version 31 --target-sdk-version 35 res.zip -A assets --auto-add-overlay --java out/gen
"$JAVA_BIN" -jar "$(npath "$ECJ")" -source 8 -target 8 -bootclasspath "$(npath "$AJ")" \
  -proc:none -d out/classes out/gen/com/neuq/tt/R.java java/com/neuq/tt/*.java
"$D8" --min-api 31 --lib "$(npath "$AJ")" --output out out/classes/com/neuq/tt/*.class

# 把 classes.dex 塞进 aapt2 产出的 base.apk；没有 zip 命令时用 python 兜底
if command -v zip >/dev/null 2>&1; then
  ( cd out && zip -q -u ../base.apk classes.dex )
else
  ( cd out && python -c "
import zipfile
with zipfile.ZipFile('../base.apk','a') as z: z.write('classes.dex','classes.dex')
" )
fi

"$ZIPALIGN" -f 4 base.apk aligned.apk

mkdir -p "$(dirname "$KS")"
if [ ! -f "$KS" ]; then
  echo "→ 未找到签名库，自动生成 $KS"
  [ -n "$KEYTOOL_BIN" ] || { echo "✗ 找不到 keytool，无法生成签名库" >&2; exit 1; }
  "$KEYTOOL_BIN" -genkeypair -v -keystore "$KS" -storepass "${KS_PASS:-neuq123}" -keypass "${KS_PASS:-neuq123}" \
    -alias "${KS_ALIAS:-neuq}" -keyalg RSA -keysize 2048 -validity 10000 \
    -dname "CN=NEUQ Timetable, OU=Student, O=NEUQ, L=Qinhuangdao, S=Hebei, C=CN" >/dev/null
fi
"$APKSIGNER" sign --ks "$(npath "$KS")" --ks-pass "pass:${KS_PASS:-neuq123}" \
  --key-pass "pass:${KS_PASS:-neuq123}" --out out.apk aligned.apk

[ "$MANIFEST" = ".manifest.tmp" ] && rm -f .manifest.tmp

echo "✓ 构建完成：$(ls -l out.apk | awk '{print $5}') 字节"
"$AAPT2" dump badging out.apk | head -1
echo "asset md5:  $(unzip -p out.apk assets/index.html | md5sum | cut -d' ' -f1)"
echo "source md5: $(md5sum assets/index.html | cut -d' ' -f1)"
echo "安装：adb install -r out.apk"
