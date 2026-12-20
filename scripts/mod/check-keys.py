#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
键集合回归比对：JVM 侧生成的 WearDto 与已校验样例 work/samples/wearmessage-from-qweather.json
的 weathers[0] 逐层比对。允许值不同，键必须一致（缺键会导致 Moshi 抛异常 → toWearDto 静默空包）。

用法: python3 scripts/mod/check-keys.py [生成的 wear-dto json] [样例 json]
退出码: 0 一致；1 有缺失/多余键。
"""
import json
import os
import sys

ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), "..", ".."))
DEFAULT_GEN = os.path.join(ROOT, "work/out/wear-dto-jvm.json")
DEFAULT_SAMPLE = os.path.join(ROOT, "work/samples/wearmessage-from-qweather.json")


def weather_of(doc):
    if "weathers" in doc:
        return doc["weathers"][0]
    # 外层 WearMessageDto，value 是序列化后的 WearDto JSON 串
    return json.loads(doc["value"])["weathers"][0]


def key_paths(node, prefix=""):
    paths = set()
    if isinstance(node, dict):
        for k, v in node.items():
            p = prefix + k
            paths.add(p)
            paths |= key_paths(v, p + ".")
    elif isinstance(node, list):
        if node:
            paths |= key_paths(node[0], prefix)
    return paths


def main() -> int:
    gen_path = sys.argv[1] if len(sys.argv) > 1 else DEFAULT_GEN
    sample_path = sys.argv[2] if len(sys.argv) > 2 else DEFAULT_SAMPLE

    with open(gen_path, encoding="utf-8") as f:
        gen = weather_of(json.load(f))
    with open(sample_path, encoding="utf-8") as f:
        sample = weather_of(json.load(f))

    gen_keys = key_paths(gen)
    sample_keys = key_paths(sample)

    missing = sorted(sample_keys - gen_keys)
    extra = sorted(gen_keys - sample_keys)

    # mod.12：样例的 indexList 是空数组（官方当天无 index），我们现在给 current 填
    # 13/14/55/56/57 五条，故 indexList[*].<IndexJsonAdapter 字段> 属于“预期新增”，不算回归。
    INDEX_FIELDS = {"type", "category", "level", "levelText", "value", "priority",
                    "webUrl", "unit", "unitType", "extra", "description"}
    # mod.16：样例 insightContentDtos 为空数组；我们补 1 条 28 型洞察，13 个字段属预期新增。
    INSIGHT_FIELDS = {"insightType", "order", "showNotification", "showWidget", "showDetail",
                      "showDefault", "title", "content", "shortContent", "defaultContent",
                      "url", "timeDescription", "additionalInfoJson"}
    allowed, extra = [], []
    for path in extra:
        parts = path.split(".")
        if (len(parts) >= 4 and parts[-4] == "indexList"
                and parts[-1] in INDEX_FIELDS):
            allowed.append(path)
        elif (len(parts) >= 2 and parts[-2] == "insightContentDtos"
              and parts[-1] in INSIGHT_FIELDS):
            allowed.append(path)
        else:
            extra.append(path)
    if allowed:
        print(f"allowed new keys (indexList/insightContentDtos): {len(allowed)}")

    print(f"sample keys: {len(sample_keys)}, generated keys: {len(gen_keys)}")
    if missing:
        print("MISSING in generated:")
        for p in missing:
            print("  - " + p)
    if extra:
        print("EXTRA in generated:")
        for p in extra:
            print("  + " + p)

    if missing or extra:
        return 1
    print("key set matches sample: 0 missing, 0 extra")
    return 0


if __name__ == "__main__":
    sys.exit(main())
