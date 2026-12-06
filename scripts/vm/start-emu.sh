#!/bin/bash
# 启动 Wear OS 3 模拟器（云电脑无 KVM，强制 QEMU TCG 软件模拟）
# 规范：见 docs/vm.md
# 关键点：AVD 必须位于 ext 分区（/tmp/user），否则 hpvs_fs 不支持 QEMU 镜像锁，启动即退出
set -u
export ANDROID_SDK_ROOT=/home/user/devtools/android-sdk
export ANDROID_HOME=$ANDROID_SDK_ROOT
export ANDROID_AVD_HOME=/tmp/user/avd-home
export ANDROID_EMULATOR_HOME=/tmp/user
export ANDROID_I_WANT_MY_TCG=yes   # 不设置则 Emulator 37.x 直接拒绝 -accel off
export PATH=$ANDROID_SDK_ROOT/platform-tools:$PATH

if [ ! -d /tmp/user/avd/wearos3 ]; then
  echo "[ERROR] 运行目录 /tmp/user/avd/wearos3 不存在（容器重启后会被清空）。"
  echo "        请先执行: $(dirname "$0")/avd-restore.sh"
  exit 1
fi

cd /tmp/user
exec "$ANDROID_SDK_ROOT/emulator/emulator" -avd wearos3 \
  -no-window -no-audio -no-boot-anim -no-snapshot \
  -accel off -gpu swiftshader_indirect \
  -memory 1536 -cores 2 -verbose