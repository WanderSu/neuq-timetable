#!/usr/bin/env bash
# 重新生成 android/app/lint-baseline.xml。
#
# 为什么需要两步：AGP 第一次跑 lint 时若基线文件不存在，会写出新基线并主动
# abort（"Aborting build since new baseline file was created"），第二次才按新基线通过。
# 所以这里有意让第一条命令失败，只为了让它把文件写出来。
set -uo pipefail
cd "$(dirname "$0")/../android"

rm -f app/lint-baseline.xml
echo "→ 旧基线已删除，重新生成（首次会以 abort 结束，属预期）"
./gradlew :app:lintRelease --no-daemon --console=plain >/tmp/lint-gen.log 2>&1 || true

if [ ! -s app/lint-baseline.xml ]; then
  echo "✗ 基线没有生成，看 /tmp/lint-gen.log 里 lint 的报错"; exit 1
fi

echo "→ 用新基线再跑一次，确认通过"
./gradlew :app:lintRelease --no-daemon --console=plain || exit 1
echo "✓ 完成：$(grep -c '<issue' app/lint-baseline.xml) 条前缀已冻结进 app/lint-baseline.xml"
