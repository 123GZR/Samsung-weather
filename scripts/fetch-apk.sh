#!/usr/bin/env bash
# 取件脚本（阶段 1）：在受限网络环境下拉取 com.samsung.android.watch.weather
# 用途：本地/云电脑直连被拦截时，由 CI runner（GitHub Actions）代为取件，产物作为 artifact 回传。
# 用法：VERSION_CODE=113060000 OUT=Weather-1.1.30.60-original.apk bash scripts/fetch-apk.sh
set -uo pipefail
PKG=${PKG:-com.samsung.android.watch.weather}
VERSION_CODE=${VERSION_CODE:-113060000}
OUT=${OUT:-Weather-latest-original.apk}
UA='Mozilla/5.0 (Linux; Android 13; Pixel 7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36'

candidates=(
  "https://d.apkpure.com/b/APK/${PKG}?versionCode=${VERSION_CODE}"
  "https://d.apkpure.com/b/APK/${PKG}?version=latest"
  "https://d.apkpure.net/b/APK/${PKG}?versionCode=${VERSION_CODE}"
  "https://apkpure.net/${PKG}/download"
  "https://apkpure.com/${PKG}/download"
)

ok=0
for url in "${candidates[@]}"; do
  echo "== TRY: $url"
  code=$(curl -sSL -A "$UA" --max-time 300 --retry 2 -o "/tmp/try.apk" -w '%{http_code}' "$url" 2>/dev/null || echo 000)
  size=$(stat -c%s /tmp/try.apk 2>/dev/null || echo 0)
  echo "   http=$code size=$size"
  if [ "$code" = "200" ] && [ "$size" -gt 1000000 ] && unzip -l /tmp/try.apk 2>/dev/null | grep -q 'AndroidManifest.xml'; then
    mv /tmp/try.apk "$OUT"
    echo "OK from: $url"
    ok=1
    break
  fi
done

if [ "$ok" = "1" ]; then
  echo "--- RESULT ---"
  echo "file=$OUT"
  echo "size=$(stat -c%s "$OUT") bytes"
  echo "sha256=$(sha256sum "$OUT" | cut -d' ' -f1)"
  echo "source_url_recorded_above"
  exit 0
fi
echo "FAILED: all candidate sources failed" >&2
exit 1
