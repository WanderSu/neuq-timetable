#!/usr/bin/env bash
# 结构护栏：检查几条「只靠自觉守不住」的依赖方向。
#
# 为什么不做物理模块化（:core / :widget / :notify）：20 个类、4.6k 行、单 APK、
# 无多产品形态；拆成多模块要把现在指向 ../java 的 sourceSets 拆成多份 Gradle 配置，
# 换来的只是「以后好拆」，代价是每次构建多一层、跳转多一跳。清单里本来也标了可选。
# 取而代之：把真正会退化的边界写成可执行断言，跑一次几百毫秒。
set -uo pipefail
cd "$(dirname "$0")/../android"

fail=0
ok() { echo "  ✓ $1"; }
bad() { echo "  ✗ $1"; fail=1; }

echo "结构检查"

# 1. 页面侧不得出现 Java 实现类名：JS 只认 Neuq 桥，不认识内部类
if grep -qE 'com\.neuq\.tt' assets/index.html assets/js/core.js; then
  bad "assets 里出现了 Java 包名（JS 不应依赖实现类名）"
else
  ok "assets 不引用 Java 实现类名"
fi

# 2. 页面侧不得直接调 android.*：所有平台能力必须经桥
if grep -qE 'android\.' assets/index.html assets/js/core.js; then
  bad "assets 里出现了 android.*（平台调用应走 Bridge）"
else
  ok "assets 不直接调平台 API"
fi

# 3. 纯逻辑类不碰 Activity / View：WidgetData 一旦引用 UI，单测就得 Robolectric
if grep -qE 'import android\.(app|view)\.' java/com/neuq/tt/WidgetData.java; then
  bad "WidgetData 引用了 android.app/view（会失去纯函数可测性）"
else
  ok "WidgetData 保持无 UI 依赖"
fi

# 4. @JavascriptInterface 只允许出现在 Bridge（BridgeContract 只在注释里提到）
extra=$(grep -rlP '^\s*@JavascriptInterface' java/com/neuq/tt | grep -v 'Bridge.java$' || true)
if [ -n "$extra" ]; then
  bad "除 Bridge 外还有类挂了 JS 桥注解：$extra"
else
  ok "JS 桥注解只出现在 Bridge"
fi

# 5. 单文件上限：超过 1000 行说明该拆了，先提醒再动手
big=""
for f in java/com/neuq/tt/*.java; do
  n=$(wc -l < "$f")
  if [ "$n" -gt 1000 ]; then big="$big $(basename "$f")($n)"; fi
done
if [ -n "$big" ]; then
  bad "有 Java 文件超过 1000 行：$big"
else
  ok "Java 单文件均 ≤1000 行"
fi

# 6. 页面主文件上限：index.html 里塞了全部 UI 与业务，超过 5200 行就该往 core.js 搬
lines=$(wc -l < assets/index.html)
if [ "$lines" -gt 5200 ]; then
  bad "index.html 已 $lines 行（上限 5200），考虑继续往 assets/js 搬"
else
  ok "index.html 行数 $lines（上限 5200）"
fi

if [ "$fail" -ne 0 ]; then
  echo "结构检查未通过"; exit 1
fi
echo "结构检查通过"
