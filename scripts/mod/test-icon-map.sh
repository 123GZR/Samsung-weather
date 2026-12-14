#!/usr/bin/env bash
# mod.12 图标映射回归：直接调用 WearDtoBuilder.mapInternal 断言 QWeather icon → internalCode。
# 依据 docs/parts/model.md §6.3（设备校准表）。全量断言 + 抽样打印。
set -euo pipefail

ROOT=$(cd "$(dirname "$0")/../.." && pwd)
# shellcheck source=/dev/null
source "$ROOT/scripts/env-toolchain.sh"
CACHE="$ROOT/.cache/icon-map-test"
JSON_JAR="$ROOT/.cache/json.jar"
mkdir -p "$CACHE"

if [[ ! -f "$JSON_JAR" ]]; then
  curl -sSL --max-time 30 -o "$JSON_JAR" \
    "https://maven.aliyun.com/repository/public/org/json/json/20240303/json-20240303.jar"
fi

cat > "$CACHE/IconMapCheck.java" <<'JAVA'
import com.samsung.android.watch.weather.mod.WearDtoBuilder;

public class IconMapCheck {
    private static int fail = 0;
    private static int total = 0;

    private static void expect(int qw, int want) {
        total++;
        int got = WearDtoBuilder.mapInternal(qw);
        if (got != want) {
            fail++;
            System.out.println("FAIL icon=" + qw + " want=" + want + " got=" + got);
        }
    }

    public static void main(String[] args) {
        // 真机 bug 回归：降雨必须不是雪（mod.11 里 305/306 → 10 → light_snow）
        expect(305, 4);   // 小雨 → rain
        expect(306, 4);   // 中雨 → rain
        expect(104, 25);  // 阴 → mostly_cloudy
        // 晴 / 少云 / 多云
        expect(100, 0); expect(150, 0);
        expect(102, 1); expect(103, 1); expect(152, 1); expect(153, 1);
        expect(101, 2); expect(151, 2);
        // 雨
        expect(309, 4); expect(399, 4);
        expect(300, 5); expect(301, 5);
        expect(302, 8); expect(303, 8);
        expect(304, 27);
        for (int c : new int[]{307, 308, 310, 311, 312, 314, 315, 316, 317, 318}) expect(c, 21);
        expect(313, 16);
        // 雪
        expect(400, 10); expect(407, 10); expect(408, 10);
        expect(401, 13); expect(409, 13); expect(499, 13);
        expect(402, 28); expect(403, 28); expect(410, 28);
        expect(404, 15); expect(405, 15);
        expect(406, 26);
        // 雾 / 霾 / 沙尘
        for (int c : new int[]{500, 501, 509, 510, 514, 515}) expect(c, 3);
        for (int c : new int[]{502, 511, 512, 513}) expect(c, 3);
        for (int c : new int[]{503, 504, 507, 508}) expect(c, 22);
        // 极值 / 未知
        expect(900, 17); expect(901, 18);
        expect(999, -1); expect(123, -1);

        System.out.println("icon map: " + (total - fail) + "/" + total + " cases ok");
        System.out.println("305->" + WearDtoBuilder.mapInternal(305)
                + " 306->" + WearDtoBuilder.mapInternal(306)
                + " 104->" + WearDtoBuilder.mapInternal(104));
        if (fail > 0) {
            System.exit(1);
        }
    }
}
JAVA

javac -cp "$JSON_JAR" -d "$CACHE" \
  "$ROOT/mod/src/com/samsung/android/watch/weather/mod/WearDtoBuilder.java" \
  "$ROOT/mod/src/com/samsung/android/watch/weather/mod/CityData.java" \
  "$CACHE/IconMapCheck.java"

java -cp "$JSON_JAR:$CACHE" IconMapCheck