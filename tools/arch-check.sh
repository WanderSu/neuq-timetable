#!/usr/bin/env bash
# 原生重构的架构护栏（与 tools/check-structure.sh 互补，不重复它的检查项）
# 阶段 0 只立规则：此时 domain 尚不存在，检查会输出「跳过」。
set -u
fail=0

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
SRC_CANDIDATES=("$ROOT/android/java/com/neuq/tt" "$ROOT/android/app/src/main/java/com/neuq/tt")

# 1) domain 不得依赖 android.*（保证纯 Kotlin、可在 JVM 单测里跑）
found_domain=0
for s in "${SRC_CANDIDATES[@]}"; do
  [ -d "$s/domain" ] || continue
  found_domain=1
  if grep -rn --include=*.kt "^import android\." "$s/domain" >/tmp/arch_domain.txt 2>/dev/null; then
    echo "✗ domain 里出现 android.* 依赖："
    cat /tmp/arch_domain.txt
    fail=1
  else
    echo "✓ domain 无 android.* 依赖"
  fi
done
[ "$found_domain" = 1 ] || echo "· 跳过 domain 检查（尚未创建）"

# 2) 组件快照写入方必须保持旧字段（docs/widget-snapshot-contract.md）
WRITER="$(find "$ROOT/android" -name 'WidgetSnapshotWriter.kt' -not -path '*/build/*' 2>/dev/null | head -1)"
if [ -n "$WRITER" ]; then
  miss=""
  for k in neuq_widget sem days date items name room teacher '"s"' '"e"'; do
    grep -q -- "$k" "$WRITER" || miss="$miss $k"
  done
  if [ -n "$miss" ]; then
    echo "✗ WidgetSnapshotWriter 缺少旧快照字段：$miss"
    fail=1
  else
    echo "✓ 组件快照字段与旧格式一致"
  fi
else
  echo "· 跳过组件快照检查（WidgetSnapshotWriter.kt 尚未创建）"
fi

# 3) 阶段 6 门禁：H5 是否仍在运行（此时存在属正常，仅作进度标记）
if [ -f "$ROOT/android/assets/index.html" ] && grep -rq "loadUrl" "$ROOT/android/java/com/neuq/tt/MainActivity.java" 2>/dev/null; then
  echo "· 进度：仍在使用 WebView（阶段 6 前属预期）"
else
  echo "✓ 已无 WebView 页面加载"
fi

if [ "$fail" = 0 ]; then
  echo "架构检查通过"
else
  echo "架构检查未通过"
fi
exit "$fail"
