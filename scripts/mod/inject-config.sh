#!/usr/bin/env bash
# 从 local.properties 生成 reverse/apk-mod/assets/mod/config.properties（明文入包）。
# local.properties / reverse/ 均已 gitignore；脚本不把凭据打到 stdout。
set -euo pipefail

ROOT=$(cd "$(dirname "$0")/../.." && pwd)
LOCAL="$ROOT/local.properties"
ASSETS="$ROOT/reverse/apk-mod/assets/mod"
mkdir -p "$ASSETS"

# 合理默认（与 ModConfig.java 保持一致）
HOST=devapi.qweather.com
KEY=""
LAT=23.02
LON=113.12
NAME=佛山
TZ=Asia/Shanghai
REFRESH=60
KEYNAME="cityId:101280805"

if [[ -f "$LOCAL" ]]; then
  while IFS='=' read -r k v || [[ -n "${k:-}" ]]; do
    [[ -z "${k:-}" || "$k" == \#* ]] && continue
    case "$k" in
      qweather.api.host)       HOST="$v" ;;
      qweather.api.key)       KEY="$v" ;;
      mod.default.lat)        LAT="$v" ;;
      mod.default.lon)        LON="$v" ;;
      mod.default.name)       NAME="$v" ;;
      mod.default.tz)         TZ="$v" ;;
      mod.refresh.minutes)    REFRESH="$v" ;;
    esac
  done < "$LOCAL"
fi

{
  echo "qweather.host=$HOST"
  echo "qweather.key=$KEY"
  echo "default.lat=$LAT"
  echo "default.lon=$LON"
  echo "default.name=$NAME"
  echo "default.tz=$TZ"
  echo "refresh.minutes=$REFRESH"
  echo "location.key=$KEYNAME"
} > "$ASSETS/config.properties"
chmod 600 "$ASSETS/config.properties"

echo "config injected: reverse/apk-mod/assets/mod/config.properties (key hidden)"
