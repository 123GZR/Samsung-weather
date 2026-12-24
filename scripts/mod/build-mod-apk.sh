#!/usr/bin/env bash
# 全量构建：mod dex -> apktool 重编译 -> 注入 classes4.dex -> zipalign -> apksigner 签名。
# 用法: bash scripts/mod/build-mod-apk.sh [反编译目录] [输出 APK]
set -euo pipefail

ROOT=$(cd "$(dirname "$0")/../.." && pwd)
# shellcheck source=/dev/null
source "$ROOT/scripts/env-toolchain.sh"

DIR=${1:-$ROOT/reverse/apk-mod}
OUT=${2:-$ROOT/build/Weather-1.1.30.60-mod.1.apk}
KS=${KS:-$ROOT/work/weather-mod.jks}
KSPASS=${KSPASS:-weathermod}

mkdir -p "$(dirname "$OUT")" "$ROOT/build/work"

echo "== [1/5] build mod dex"
bash "$ROOT/scripts/mod/build-mod-dex.sh"

echo "== [2/5] apktool build"
apktool b "$DIR" -o "$ROOT/build/work/unsigned.apk"

echo "== [3/5] inject classes4.dex"
cp "$ROOT/.cache/mod/dex/classes4.dex" "$ROOT/.cache/classes4.dex"
( cd "$ROOT/.cache" && zip -j "$ROOT/build/work/unsigned.apk" classes4.dex )

echo "== [4/5] zipalign"
zipalign -f -p 4 "$ROOT/build/work/unsigned.apk" "$ROOT/build/work/aligned.apk"

echo "== [5/5] apksigner sign + verify"
apksigner sign --ks "$KS" --ks-key-alias weathermod \
  --ks-pass "pass:$KSPASS" --key-pass "pass:$KSPASS" \
  --v1-signing-enabled true --v2-signing-enabled true --v3-signing-enabled true \
  --out "$OUT" "$ROOT/build/work/aligned.apk"

apksigner verify --print-certs -v "$OUT" | head -12
echo "---"
BADGING=$("$ROOT/android-sdk/build-tools/36.1.0/aapt" dump badging "$OUT")
echo "$BADGING" | grep -E "^package|application-label:|sdkVersion|targetSdkVersion|native-code"
MOD_NUM=$(tr -d '[:space:]' < "$ROOT/mod/mod-version.txt")
EXPECT_VC=$((113060000 + MOD_NUM))
if ! echo "$BADGING" | grep -q "^package: name='com.samsung.android.watch.weather' versionCode='$EXPECT_VC' versionName='1.1.30.60'"; then
  echo "[FAIL] APK versionCode/versionName mismatch; expected versionCode=$EXPECT_VC versionName=1.1.30.60" >&2
  exit 1
fi
echo "[OK] versionCode=$EXPECT_VC matches mod.$MOD_NUM"
echo "---"
ls -l "$OUT"
sha256sum "$OUT"
