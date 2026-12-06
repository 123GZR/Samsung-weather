#!/bin/bash
# 从快照恢复 AVD 到运行分区并启动（容器重启后必做）
# 用法: avd-restore.sh [快照文件]   默认使用 /home/user/vmdisk/wearos3-latest.tar.gz
# 规范：见 docs/vm.md §5.4
set -e
SELF_DIR=$(cd "$(dirname "$0")" && pwd)
SRC="${1:-/home/user/vmdisk/wearos3-latest.tar.gz}"
RUNDIR=/tmp/user/avd

[ -f "$SRC" ] || { echo "[ERROR] 找不到快照: $SRC"; exit 1; }
mkdir -p "$RUNDIR" /tmp/user/avd-home

# 旧的运行目录先挪开，避免残留脏数据
if [ -d "$RUNDIR/wearos3" ]; then
  echo "[INFO] 运行目录已存在，先备份为 wearos3.bak"
  rm -rf "$RUNDIR/wearos3.bak"
  mv "$RUNDIR/wearos3" "$RUNDIR/wearos3.bak"
fi

tar -C "$RUNDIR" -xzf "$SRC"

# AVD 索引（emulator -list-avds 依赖）
cat > /tmp/user/avd-home/wearos3.ini <<'INI'
avd.ini.encoding=UTF-8
path=/tmp/user/avd/wearos3
target=android-30
INI

chmod -R u+rwX "$RUNDIR/wearos3"
# gzip 流会丢失稀疏空洞，还原后必须重新打洞，否则 userdata 实占 6.5G
for f in "$RUNDIR"/wearos3/*.img; do fallocate -d "$f" 2>/dev/null || true; done
rm -rf "$RUNDIR/wearos3.bak"

echo "[INFO] 已恢复: $SRC -> $RUNDIR/wearos3"
du -sh "$RUNDIR/wearos3"
exec "$SELF_DIR/start-emu.sh"