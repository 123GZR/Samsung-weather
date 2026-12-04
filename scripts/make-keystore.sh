#!/usr/bin/env bash
# 生成本项目自签名用的 debug keystore（不入库：.gitignore 已忽略 *.jks/*.keystore）
# 用法: bash scripts/make-keystore.sh [目标路径]  默认 work/weather-mod.jks
set -euo pipefail
ROOT=$(cd "$(dirname "$0")/.." && pwd)
KS=${1:-$ROOT/work/weather-mod.jks}
source "$ROOT/scripts/env-toolchain.sh" >/dev/null 2>&1 || true
if [ -f "$KS" ]; then echo "keystore exists: $KS"; exit 0; fi
keytool -genkeypair -v -keystore "$KS" -storepass weathermod -keypass weathermod \
  -alias weathermod -keyalg RSA -keysize 2048 -validity 10000 \
  -dname "CN=Samsung Weather Mod, OU=dev, O=self, L=Foshan, ST=Guangdong, C=CN"
keytool -list -v -keystore "$KS" -storepass weathermod | grep -E "Alias|SHA256|Valid" | head -5
