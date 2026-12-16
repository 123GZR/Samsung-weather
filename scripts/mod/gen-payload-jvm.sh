#!/usr/bin/env bash
# 纯 JVM 侧复用同一份 WearDtoBuilder.java，用 work/qweather-samples/*.json 生成
# work/out/wear-dto-jvm.json，供 check-keys.py 与样例做键集合比对（design.md §7 自检）。
set -euo pipefail

ROOT=$(cd "$(dirname "$0")/../.." && pwd)
# shellcheck source=/dev/null
source "$ROOT/scripts/env-toolchain.sh"
CACHE="$ROOT/.cache/mod-jvm"
JSON_JAR="$ROOT/.cache/json.jar"
OUT="$ROOT/work/out/wear-dto-jvm.json"
mkdir -p "$ROOT/work/out" "$CACHE/classes"

# org.json 依赖（阿里云 Maven 镜像；缓存复用）
if [[ ! -f "$JSON_JAR" ]]; then
  curl -sSL --max-time 30 -o "$JSON_JAR" \
    "https://maven.aliyun.com/repository/public/org/json/json/20240303/json-20240303.jar"
fi

cat > "$CACHE/Main.java" <<'JAVA'
import com.samsung.android.watch.weather.mod.WearDtoBuilder;
import com.samsung.android.watch.weather.mod.CityData;
import org.json.JSONObject;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;

public class Main {
    public static void main(String[] args) throws Exception {
        String base = args[0];
        JSONObject now = read(base + "/now.json");
        JSONObject h24 = read(base + "/24h.json");
        JSONObject d7 = read(base + "/7d.json");
        // [MOD] mod.15：空气/预警样例缺失时传 null（模拟接口失败），不阻断 payload 生成。
        JSONObject air = readOptional(base + "/air.json");
        JSONObject alert = readOptional(base + "/alert.json");
        CityData city = new CityData("cityId:101280805", "101280805", "佛山",
                23.02, 113.12, "Asia/Shanghai", "广东省", "佛山");
        String json = WearDtoBuilder.buildWearDtoJson(
                now, h24, d7, city.lat, city.lon, city.name, city.tz, city.key, air, alert);
        Files.write(Paths.get(args[1]), json.getBytes("UTF-8"));

        // [MOD] mod.14：双城市 payload，供 index schema 门禁覆盖多 weathers 场景
        CityData gz = new CityData("cityId:101280806", "101280806", "广州",
                23.13, 113.26, "Asia/Shanghai", "广东省", "广州");
        List<WearDtoBuilder.CityWeather> items = new ArrayList<>();
        items.add(new WearDtoBuilder.CityWeather(city, now, h24, d7, air, alert));
        items.add(new WearDtoBuilder.CityWeather(gz, now, h24, d7, air, alert));
        String json2 = WearDtoBuilder.buildWearDtoJson(items, city.key);
        Files.write(Paths.get(args[2]), json2.getBytes("UTF-8"));
    }

    static JSONObject read(String p) throws Exception {
        return new JSONObject(new String(Files.readAllBytes(Paths.get(p)), "UTF-8"));
    }

    static JSONObject readOptional(String p) throws Exception {
        if (!Files.exists(Paths.get(p))) {
            return null;
        }
        return read(p);
    }
}
JAVA

javac -cp "$JSON_JAR" -d "$CACHE/classes" \
  "$ROOT/mod/src/com/samsung/android/watch/weather/mod/WearDtoBuilder.java" \
  "$ROOT/mod/src/com/samsung/android/watch/weather/mod/CityData.java" \
  "$CACHE/Main.java"

java -cp "$JSON_JAR:$CACHE/classes" Main "$ROOT/work/qweather-samples" "$OUT" "$ROOT/work/out/wear-dto-jvm-2c.json"
echo "JVM payload -> $OUT"
echo "JVM payload (2 cities) -> $ROOT/work/out/wear-dto-jvm-2c.json"
