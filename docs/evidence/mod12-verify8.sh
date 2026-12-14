#!/bin/bash
# mod.12 验收 v6：附着到已在启动的模拟器上，pm 就绪后安装并取证
set -u
OUT=/home/user/vm12
LOG=$OUT/run8.log
APK=/home/user/samsung-weather/build/Weather-1.1.30.60-mod.12.apk
export ANDROID_SDK_ROOT=/home/user/devtools/android-sdk
export PATH=$ANDROID_SDK_ROOT/platform-tools:$PATH
mkdir -p "$OUT/s8"; : > "$LOG"
say() { echo "[$(date +%H:%M:%S)] $*" | tee -a "$LOG"; }

say attach
for i in $(seq 1 100); do
  s=$(timeout 12 adb shell "pm path android" 2>/dev/null | tr -d '\r')
  case "$s" in package:*) say "pm ready $i"; break;; esac
  sleep 4
done

timeout 15 adb shell input keyevent KEYCODE_WAKEUP >/dev/null 2>&1
say install
timeout 700 adb install -r -t -g --skip-verification "$APK" >>"$LOG" 2>&1
rc=$?
say "install rc=$rc"
[ "$rc" = "0" ] || exit 1

for i in $(seq 1 40); do
  b=$(timeout 8 adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')
  [ "$b" = "1" ] && { say "boot ok"; break; }
  sleep 3
done

adb push "$OUT/cities.xml" /data/local/tmp/weather_mod_cities.xml >/dev/null 2>&1
timeout 40 adb shell "cp /data/local/tmp/weather_mod_cities.xml /data/data/com.samsung.android.watch.weather/shared_prefs/weather_mod_cities.xml && chown u0_a67:u0_a67 /data/data/com.samsung.android.watch.weather/shared_prefs/weather_mod_cities.xml && chmod 660 /data/data/com.samsung.android.watch.weather/shared_prefs/weather_mod_cities.xml"
say city

adb logcat -c
timeout 20 adb shell am force-stop com.samsung.android.watch.weather
timeout 25 adb shell am start -n com.samsung.android.watch.weather/.WeatherActivity >/dev/null 2>&1
sleep 8
timeout 20 adb shell am broadcast -n com.samsung.android.watch.weather/.mod.ModReceiver -a com.samsung.android.watch.weather.mod.ACTION_REFRESH >/dev/null 2>&1
sleep 15
timeout 15 adb shell input keyevent KEYCODE_WAKEUP; sleep 1
adb emu screenrecord screenshot "$OUT/s8/1-main.png" >/dev/null 2>&1; say shot1
timeout 15 adb shell input swipe 200 320 200 80 150; sleep 2
timeout 15 adb shell input swipe 200 320 200 80 150; sleep 2
adb emu screenrecord screenshot "$OUT/s8/2-daily.png" >/dev/null 2>&1; say shot2
for k in 1 2 3; do timeout 15 adb shell input swipe 200 320 200 80 150; sleep 2; done
adb emu screenrecord screenshot "$OUT/s8/3-detail.png" >/dev/null 2>&1; say shot3
timeout 25 adb logcat -d 2>/dev/null | grep -E "WEATHER-MOD" | tail -30 > "$OUT/logcat8.txt"
timeout 20 adb shell "sqlite3 /data/data/com.samsung.android.watch.weather/databases/WeatherClock \"select COL_INDEX_TYPE,COL_INDEX_LEVEL_TEXT,COL_INDEX_LEVEL,COL_INDEX_VALUE from TABLE_INDEX_INFO order by COL_INDEX_TYPE;\"" > "$OUT/db-index8.txt" 2>&1
say DONE