#!/usr/bin/env bash
# 真机基线采集（需要已连接的 adb 设备）
# 用法：bash tools/baseline/collect-device.sh [包名]
set -u
PKG="${1:-com.neuq.tt}"

# 入口组件以 Manifest 解析结果为准，解析不到再用 Compose 入口 ShellActivity
ACTIVITY="$(adb shell cmd package resolve-activity --brief "$PKG" 2>/dev/null | tail -1 | tr -d '\r')"
case "$ACTIVITY" in
  */*) ;;
  *) ACTIVITY="$PKG/.ShellActivity" ;;
esac

echo "== 设备 =="
adb shell getprop ro.product.model
adb shell getprop ro.build.version.sdk

echo "== 版本 =="
adb shell dumpsys package "$PKG" | grep -E "versionName|versionCode" | head -2

echo "== 入口 Activity =="
echo "$ACTIVITY"

echo "== 冷启动（force-stop 后三次，取 TotalTime 中位）=="
for i in 1 2 3; do
  adb shell am force-stop "$PKG"
  sleep 1
  adb shell am start -W -n "$ACTIVITY" | grep -E "TotalTime|WaitTime"
done

echo "== 内存（启动 10 分钟后更准，这里给即时值）=="
adb shell dumpsys meminfo "$PKG" | grep -E "TOTAL PSS|TOTAL:"

echo "== 帧统计（可选）=="
adb shell dumpsys gfxinfo "$PKG" framestats | head -20

echo "== 桌面组件快照（仅 debuggable 包可读）=="
# 用于 widget-snapshot 契约对拍
adb shell run-as "$PKG" cat "shared_prefs/neuq_widget.xml" 2>/dev/null | head -30 \
  || echo "（读不到：非 debuggable 包或设备不允许 run-as，属预期）"
