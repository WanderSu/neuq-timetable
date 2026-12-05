#!/usr/bin/env bash
# 原生重构的架构护栏（与 tools/check-structure.sh 互补，不重复它的检查项）
#
# 阶段 0：domain / feature / data 尚未创建，相关检查输出「未生效」，**不算通过**，
#         汇总里单独计数；整体仍 exit 0，避免阶段 0 的 CI 因「还没写代码」变红。
# 阶段 1 起：在 CI 设 ARCH_STRICT=1，未生效项按失败处理。
#
# 只扫目标源码（*.kt / *.java），排除 build、.gradle、fixtures，不误扫构建产物。
set -u
fail=0
pending=0

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
STRICT="${ARCH_STRICT:-0}"

SRC="${ARCH_SRC:-}"
if [ -z "$SRC" ]; then
  for c in "$ROOT/android/app/src/main/java/com/neuq/tt" "$ROOT/android/java/com/neuq/tt"; do
    if [ -d "$c" ]; then SRC="$c"; break; fi
  done
fi

# 包目录不存在 → 未生效；存在 → 扫禁用模式（命中即失败，注释/字符串命中按误报处理，宁可严）
scan_pkg() {
  local dir="$1" label="$2" pattern="$3"
  if [ ! -d "$dir" ]; then
    echo "· 未生效：$label（包目录尚不存在）"
    pending=$((pending + 1))
    return 0
  fi
  local hits
  hits=$(find "$dir" \( -name '*.kt' -o -name '*.java' \) -type f \
         -not -path '*/build/*' -print0 2>/dev/null \
         | xargs -0 -r grep -nE "$pattern" 2>/dev/null)
  if [ -n "$hits" ]; then
    echo "✗ $label"
    echo "$hits" | sed 's/^/    /' | head -20
    fail=1
  else
    echo "✓ $label"
  fi
}

if [ -n "$SRC" ]; then
  # 1) domain 必须纯 Kotlin：禁 Android/AndroidX，禁依赖 data/feature/platform/core
  scan_pkg "$SRC/domain" "domain 纯 Kotlin（禁 android.*/androidx.* 与 data/feature/platform/core）" \
    'android\.|androidx\.|com\.neuq\.tt\.(data|feature|platform|core)'

  # 2) 依赖方向：仓储接口在 domain，实现只能在 data
  scan_pkg "$SRC/data" "data 不得依赖 feature/platform" \
    'com\.neuq\.tt\.(feature|platform)'
  scan_pkg "$SRC/feature" "feature 不得依赖 data 实现/platform（只认 domain 接口）" \
    'com\.neuq\.tt\.(data|platform)'
  scan_pkg "$SRC/platform" "platform 不得依赖 feature" \
    'com\.neuq\.tt\.feature'
else
  echo "· 未生效：源码目录不存在（android/java/com/neuq/tt）"
  pending=$((pending + 1))
fi

# 3) 桌面组件快照：以结构化测试为准，grep 只补常量
WRITER="$(find "$ROOT/android" -name 'WidgetSnapshotWriter.kt' -not -path '*/build/*' 2>/dev/null | head -1)"
if [ -n "$WRITER" ]; then
  if command -v node >/dev/null 2>&1; then
    # 用相对路径调用：$ROOT 在 git-bash 下是 /c/... 形式，直接交给 node 会被当成 C:\c\...
    if ( cd "$ROOT" && node tools/test/widget-snapshot.test.js >/tmp/arch_widget.txt 2>&1 ); then
      echo "✓ 组件快照契约（结构化测试通过）"
    else
      echo "✗ 组件快照契约测试失败"
      sed 's/^/    /' /tmp/arch_widget.txt | head -30
      fail=1
    fi
  else
    echo "· 未生效：组件快照结构化测试（本机无 node）"
    pending=$((pending + 1))
  fi
  if ! grep -q 'neuq_widget' "$WRITER" || ! grep -q '"data"' "$WRITER"; then
    echo "✗ WidgetSnapshotWriter 未写死 prefs 名 neuq_widget / 键 data"
    fail=1
  fi
else
  echo "· 未生效：组件快照契约（WidgetSnapshotWriter.kt 尚未创建，阶段 3 生效）"
  pending=$((pending + 1))
fi

# 4) 阶段 6 门禁：H5 是否仍在运行（此时存在属正常，仅作进度标记）
if [ -f "$ROOT/android/assets/index.html" ] && [ -f "$ROOT/android/java/com/neuq/tt/MainActivity.java" ] \
   && grep -q "loadUrl" "$ROOT/android/java/com/neuq/tt/MainActivity.java"; then
  echo "· 进度：仍在使用 WebView（阶段 6 前属预期）"
else
  echo "✓ 已无 WebView 页面加载"
fi

if [ "$STRICT" = "1" ] && [ "$pending" -gt 0 ]; then
  echo "✗ ARCH_STRICT=1：仍有 $pending 项未生效"
  fail=1
fi

if [ "$fail" = 0 ]; then
  echo "架构检查：0 项失败，$pending 项未生效（ARCH_STRICT=$STRICT）"
else
  echo "架构检查未通过"
fi
exit "$fail"
