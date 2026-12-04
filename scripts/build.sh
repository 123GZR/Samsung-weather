#!/usr/bin/env bash
# 阶段 4 构建：apktool 重编译 → zipalign → apksigner 自签名 → 校验
# 用法: bash scripts/build.sh [反编译目录，默认 reverse/apk-mod] [输出 APK，默认 build/Weather-1.1.30.60-mod.0.apk]
set -euo pipefail
ROOT=$(cd "$(dirname "$0")/.." && pwd)
source "$ROOT/scripts/env-toolchain.sh"
DIR=${1:-$ROOT/reverse/apk-mod}
OUT=${2:-$ROOT/build/Weather-1.1.30.60-mod.0.apk}
KS=${KS:-$ROOT/work/weather-mod.jks}
KSPASS=${KSPASS:-weathermod}
mkdir -p "$(dirname "$OUT")" "$ROOT/build/work"

echo "== [1/4] apktool build: $DIR"
apktool b "$DIR" -o "$ROOT/build/work/unsigned.apk"

echo "== [2/4] zipalign"
zipalign -f -p 4 "$ROOT/build/work/unsigned.apk" "$ROOT/build/work/aligned.apk"

echo "== [3/4] apksigner sign"
apksigner sign --ks "$KS" --ks-key-alias weathermod \
  --ks-pass "pass:$KSPASS" --key-pass "pass:$KSPASS" \
  --v1-signing-enabled true --v2-signing-enabled true --v3-signing-enabled true \
  --out "$OUT" "$ROOT/build/work/aligned.apk"

echo "== [4/4] verify"
apksigner verify --print-certs -v "$OUT" | head -12
echo "---"
ls -l "$OUT"
"$ROOT/android-sdk/build-tools/36.1.0/aapt" dump badging "$OUT" | grep -E "^package|application-label:|sdkVersion|targetSdkVersion|native-code"
sha256sum "$OUT"
