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
import org.json.JSONObject;
import java.nio.file.Files;
import java.nio.file.Paths;

public class Main {
    public static void main(String[] args) throws Exception {
        String base = args[0];
        JSONObject now = read(base + "/now.json");
        JSONObject h24 = read(base + "/24h.json");
        JSONObject d7 = read(base + "/7d.json");
        String json = WearDtoBuilder.buildWearDtoJson(
                now, h24, d7, 23.02, 113.12, "佛山", "Asia/Shanghai",
                WearDtoBuilder.DEFAULT_LOCATION_KEY);
        Files.write(Paths.get(args[1]), json.getBytes("UTF-8"));
    }

    static JSONObject read(String p) throws Exception {
        return new JSONObject(new String(Files.readAllBytes(Paths.get(p)), "UTF-8"));
    }
}
JAVA

javac -cp "$JSON_JAR" -d "$CACHE/classes" \
  "$ROOT/mod/src/com/samsung/android/watch/weather/mod/WearDtoBuilder.java" \
  "$CACHE/Main.java"

java -cp "$JSON_JAR:$CACHE/classes" Main "$ROOT/work/qweather-samples" "$OUT"
echo "JVM payload -> $OUT"
