#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
indexList 严格 schema 门禁（mod.14）。

背景（真机 bug「添加城市提示网络问题」的真正根因）：
  `IndexJsonAdapter.fromJson` 对 11 个字段全部用**非空**适配器：
    type/category/level/priority/unitType/extra → int（非空）
    levelText/webUrl/unit/description          → String（非空，无 nullSafe）
    value                                      → float（非空）
  只要某个字段是 JSON null，Moshi 抛 `JsonDataException: <field> cannot be null`；
  `WearConverterKt.toWearDto` 把异常吞掉并返回**空 weathers 的 WearDto**，
  上层就表现为「empty weathers → 添加城市失败 → 提示连不上网络」。

本脚本按同一规则校验 JVM 侧生成的 payload：
  work/out/wear-dto-jvm.json    （单城市）
  work/out/wear-dto-jvm-2c.json （双城市）
对每个 weather 的 condition.indexList 元素断言 11 键齐全、类型正确、字符串非 null。

用法: python3 scripts/mod/check-index-schema.py [payload.json ...]
退出码: 0 通过；1 有违规。
"""
import json
import os
import sys

ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), "..", ".."))
DEFAULT_TARGETS = [
    os.path.join(ROOT, "work/out/wear-dto-jvm.json"),
    os.path.join(ROOT, "work/out/wear-dto-jvm-2c.json"),
]

# field -> (kind, nullable)
SCHEMA = {
    "type": ("int", False),
    "category": ("int", False),
    "level": ("int", False),
    "levelText": ("str", False),
    "value": ("float", False),
    "priority": ("int", False),
    "webUrl": ("str", False),
    "unit": ("str", False),
    "unitType": ("int", False),
    "extra": ("int", False),
    "description": ("str", False),
}


def is_int(v):
    return isinstance(v, int) and not isinstance(v, bool)


def is_float(v):
    return isinstance(v, (int, float)) and not isinstance(v, bool)


def check_index(idx, where, errors):
    if not isinstance(idx, dict):
        errors.append("%s: index element is %r, not object" % (where, type(idx).__name__))
        return
    for name, (kind, nullable) in SCHEMA.items():
        if name not in idx:
            errors.append("%s: missing key '%s'" % (where, name))
            continue
        v = idx[name]
        if v is None:
            if not nullable:
                errors.append("%s: '%s' is null (adapter would throw JsonDataException)" % (where, name))
            continue
        if kind == "str" and not isinstance(v, str):
            errors.append("%s: '%s' should be string, got %r" % (where, name, type(v).__name__))
        elif kind == "int" and not is_int(v):
            errors.append("%s: '%s' should be int, got %r" % (where, name, type(v).__name__))
        elif kind == "float" and not is_float(v):
            errors.append("%s: '%s' should be number, got %r" % (where, name, type(v).__name__))
    extra = set(idx) - set(SCHEMA)
    if extra:
        errors.append("%s: unexpected keys %s" % (where, sorted(extra)))


def iter_index_lists(node, path=""):
    """递归找所有 indexList（currentObservation.condition / dailyObservations[*].dayCondition 等）。"""
    if isinstance(node, dict):
        for k, v in node.items():
            p = path + "." + k if path else k
            if k == "indexList":
                yield p, v
            else:
                for item in iter_index_lists(v, p):
                    yield item
    elif isinstance(node, list):
        for i, v in enumerate(node):
            for item in iter_index_lists(v, "%s[%d]" % (path, i)):
                yield item


# [MOD] mod.15：weather.alerts 每条 9 键（AlertJsonAdapter），字符串不可为 null，
# severityCode/expireTime 为整数（expireTime 是 epoch ms long）。
ALERT_SCHEMA = {
    "detailKey": "str",
    "eventDescription": "str",
    "severityCode": "int",
    "expireTime": "int",
    "issueTime": "str",
    "issueTimeZone": "str",
    "linkURL": "str",
    "phenomena": "str",
    "significance": "str",
}


def check_alert(alert, where, errors):
    if not isinstance(alert, dict):
        errors.append("%s: alert element is %r, not object" % (where, type(alert).__name__))
        return
    for name, kind in ALERT_SCHEMA.items():
        if name not in alert:
            errors.append("%s: alert missing key '%s'" % (where, name))
            continue
        v = alert[name]
        if v is None:
            errors.append("%s: alert '%s' is null (AlertJsonAdapter would throw)" % (where, name))
            continue
        if kind == "str" and not isinstance(v, str):
            errors.append("%s: alert '%s' should be string, got %r"
                          % (where, name, type(v).__name__))
        elif kind == "int" and not is_int(v):
            errors.append("%s: alert '%s' should be int, got %r"
                          % (where, name, type(v).__name__))
    extra = set(alert) - set(ALERT_SCHEMA)
    if extra:
        errors.append("%s: alert unexpected keys %s" % (where, sorted(extra)))


def iter_null_paths(node, path=""):
    """列出 payload 中所有值为 JSON null 的路径。"""
    if isinstance(node, dict):
        for k, v in node.items():
            p = path + "." + k if path else k
            if v is None:
                yield p
            else:
                for item in iter_null_paths(v, p):
                    yield item
    elif isinstance(node, list):
        for i, v in enumerate(node):
            for item in iter_null_paths(v, "%s[%d]" % (path, i)):
                yield item


def check_payload(path, errors):
    with open(path, encoding="utf-8") as f:
        doc = json.load(f)
    weathers = doc.get("weathers") if isinstance(doc, dict) else None
    if not weathers:
        errors.append("%s: no weathers (empty payload would abort the round)" % os.path.basename(path))
        return 0, 0
    total = 0
    base = os.path.basename(path)
    for wi, w in enumerate(weathers):
        loc = w.get("location") or {}
        key = (loc.get("key") or loc.get("id") or "") if isinstance(loc, dict) else ""
        for where, lst in iter_index_lists(w, "weathers[%d](%s)" % (wi, key)):
            if not isinstance(lst, list):
                errors.append("%s: %s not a list" % (base, where))
                continue
            for ii, idx in enumerate(lst):
                total += 1
                check_index(idx, "%s %s[%d]" % (base, where, ii), errors)
        # mod.12：current 观测必须带 13/14/55/56/57；
        # mod.15：再补生活指数 1/27/24/58/59/18 与空气 26/16/17，共 14 个 type。
        cur = w.get("currentObservation") or {}
        cond = cur.get("condition") or {}
        cl = cond.get("indexList")
        if not isinstance(cl, list) or not cl:
            errors.append("%s: weathers[%d](%s) currentObservation.condition.indexList empty" % (base, wi, key))
        else:
            types = {idx.get("type") for idx in cl if isinstance(idx, dict)}
            for need in (1, 13, 14, 16, 17, 18, 24, 26, 27, 55, 56, 57, 58, 59):
                if need not in types:
                    errors.append("%s: weathers[%d](%s) current indexList missing type=%d" % (
                        base, wi, key, need))

        # mod.15：alerts 数组逐条 9 键非空/类型正确（空数组合法）。
        alerts = w.get("alerts")
        if alerts is None:
            errors.append("%s: weathers[%d](%s) missing alerts array" % (base, wi, key))
        elif not isinstance(alerts, list):
            errors.append("%s: weathers[%d](%s) alerts not a list" % (base, wi, key))
        else:
            for ai, alert in enumerate(alerts):
                check_alert(alert, "%s weathers[%d](%s).alerts[%d]" % (base, wi, key, ai), errors)
    # 整包 null 白名单：官方 schema 只有 settings / profile 可空（WearDtoJsonAdapter）
    allowed = ("settings", "profile")
    for path in iter_null_paths(doc):
        if path not in allowed:
            errors.append("%s: JSON null at '%s' (only settings/profile may be null)" % (base, path))
    return len(weathers), total


def main() -> int:
    targets = sys.argv[1:] or DEFAULT_TARGETS
    errors = []
    for path in targets:
        if not os.path.exists(path):
            errors.append("payload not found: %s (run scripts/mod/gen-payload-jvm.sh)" % path)
            continue
        wcount, icount = check_payload(path, errors)
        print("checked %s: %d weathers, %d index elements" % (
            os.path.basename(path), wcount, icount))
    if errors:
        print("INDEX SCHEMA FAILED: %d issue(s)" % len(errors))
        for e in errors[:40]:
            print("  - " + e)
        return 1
    print("index schema ok (11 fields non-null, 14 current types, alerts 9 keys)")
    return 0


if __name__ == "__main__":
    sys.exit(main())