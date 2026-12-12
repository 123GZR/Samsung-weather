#!/usr/bin/env bash
# 从 local.properties 生成 reverse/apk-mod/assets/mod/config.properties（明文入包）。
# local.properties / reverse/ 均已 gitignore；脚本不把凭据打到 stdout。
#
# [MOD] mod.8：配置只写网络凭据与刷新间隔，禁止再写 default.* / location.key。
set -euo pipefail

ROOT=$(cd "$(dirname "$0")/../.." && pwd)
LOCAL="$ROOT/local.properties"
ASSETS="$ROOT/reverse/apk-mod/assets/mod"
mkdir -p "$ASSETS"

HOST=devapi.qweather.com
KEY=""
REFRESH=60

if [[ -f "$LOCAL" ]]; then
  while IFS='=' read -r k v || [[ -n "${k:-}" ]]; do
    [[ -z "${k:-}" || "$k" == \#* ]] && continue
    case "$k" in
      qweather.api.host)    HOST="$v" ;;
      qweather.api.key)     KEY="$v" ;;
      mod.refresh.minutes)  REFRESH="$v" ;;
    esac
  done < "$LOCAL"
fi

{
  echo "qweather.host=$HOST"
  echo "qweather.key=$KEY"
  echo "refresh.minutes=$REFRESH"
} > "$ASSETS/config.properties"
chmod 600 "$ASSETS/config.properties"

# 构建期硬校验：配置里不得出现任何城市字段/默认坐标。
if grep -Eq '^(default\.|location\.key=)' "$ASSETS/config.properties"; then
  echo "[ERROR] config contains city fields; mod.8 forbids preset cities" >&2
  exit 1
fi

echo "config injected: reverse/apk-mod/assets/mod/config.properties (key hidden, no city)"
