#!/usr/bin/env bash
# 编译 mod 模块并产出 classes4.dex（stub 仅参与编译，不打进 dex）。
set -euo pipefail

ROOT=$(cd "$(dirname "$0")/../.." && pwd)
# shellcheck source=/dev/null
source "$ROOT/scripts/env-toolchain.sh"

CACHE="$ROOT/.cache/mod"
rm -rf "$CACHE"
mkdir -p "$CACHE/stub-classes" "$CACHE/classes" "$CACHE/dex"

ANDROID_JAR="$ROOT/android-sdk/platforms/android-36/android.jar"
[[ -f "$ANDROID_JAR" ]] || { echo "missing $ANDROID_JAR" >&2; exit 1; }

# 1. 编译期桩 jar（M4/O4 协程桩 + AndroidX 混淆类桩；运行时由官方 APK 同名类型解析）
mapfile -t STUB_SRCS < <(find "$ROOT/mod/stubs/src" -name '*.java')
javac --release 11 -cp "$ANDROID_JAR" -d "$CACHE/stub-classes" "${STUB_SRCS[@]}"
( cd "$CACHE/stub-classes" && jar cf "$CACHE/stub.jar" . )

# 2. mod 源码（仅 Android framework + org.json + java.net + 反射）
mapfile -t JAVA_SRCS < <(find "$ROOT/mod/src" -name '*.java')
javac --release 11 -cp "$ANDROID_JAR:$CACHE/stub.jar" -d "$CACHE/classes" "${JAVA_SRCS[@]}"

# 3. d8 出 dex，改名 classes4.dex
( cd "$CACHE/classes" && jar cf "$CACHE/mod.jar" . )
d8 --min-api 30 --release --output "$CACHE/dex" "$CACHE/mod.jar"
mv "$CACHE/dex/classes.dex" "$CACHE/dex/classes4.dex"

echo "mod dex -> $CACHE/dex/classes4.dex"
