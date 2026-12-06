#!/bin/bash
# 保存当前 AVD 到持久化目录（默认 /home/user/vmdisk）
# 用法: avd-save.sh [标签] [输出目录]
# 规范：见 docs/vm.md §6
set -e
TAG="${1:-manual}"
OUT_DIR="${2:-/home/user/vmdisk}"
STAMP=$(date +%Y%m%d-%H%M)
SRC=/tmp/user/avd/wearos3

[ -d "$SRC" ] || { echo "[ERROR] 运行目录 $SRC 不存在，无可保存内容"; exit 1; }
mkdir -p "$OUT_DIR"

if pgrep -x qemu-system-x86 >/dev/null 2>&1; then
  echo "[WARN] 模拟器仍在运行：运行中保存可能不一致，建议先 adb emu kill"
fi

tar -C /tmp/user/avd --exclude='*.lock' -cf - wearos3 | gzip -1 > "$OUT_DIR/wearos3-${STAMP}-${TAG}.tar.gz"
ln -sf "$OUT_DIR/wearos3-${STAMP}-${TAG}.tar.gz" "$OUT_DIR/wearos3-latest.tar.gz"
ls -lh "$OUT_DIR/wearos3-${STAMP}-${TAG}.tar.gz"