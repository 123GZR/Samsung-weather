#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
详情页「设置」蓝牙门禁去除（docs/parts/standalone.md §2，mod.9）。

链路（未改前）：
  BottomButtonsViewHolder.btnSettingsLayout.onClick
    -> DetailIntent.navigateToSetting()
    -> DetailSideEffect$Nav$Setting
    -> DetailFragment$observeSideEffect$1$1.emit()
         DeviceProfile.isStandAlone() == false（DataStore mode != 1）
         -> WatchRemoteDataSourceImpl.launchSettings()
            -> WearMessageDto("weather_message_settings") 发往手机
            -> 无手机/蓝牙断开发送失败 -> 回调 false
            -> ConditionUi(L2/f).a() 弹 BtConnectionDialog（"连接蓝牙后重试"）

改动：在 Nav$Setting 分支上把 isStandAlone() 的判断结果固定为 true，
恒走官方 standalone 分支（actionDetailToSettings -> 手表本地设置页），
不再向手机发送消息、不再弹蓝牙对话框。

与 mod.6 保持同一策略：只做调用点局部 force-standalone，不改
R2/m.isStandAlone() 全局语义（避免 B3/u 保存门禁、B3/q 删除非当前地点、
standalone UI 文案等副作用）。

幂等：已插过则跳过；重复执行不产生重复语句。
"""
import os
import sys

ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), "..", ".."))

TARGET_PATH = ("reverse/apk-mod/smali/com/samsung/android/watch/app/detail/"
               "fragment/DetailFragment$observeSideEffect$1$1.smali")

OLD = (
    "    invoke-interface {p1}, "
    "Lcom/samsung/android/weather/domain/entity/device/DeviceProfile;"
    "->isStandAlone()Z\n"
    "\n"
    "    move-result p1\n"
    "\n"
    "    if-eqz p1, :cond_11\n"
)

NEW = (
    "    # [MOD] mod.9 open in-watch Settings in standalone: "
    "skip isStandAlone()/phone message\n"
    "    const/4 p1, 0x1\n"
    "\n"
    "    if-eqz p1, :cond_11\n"
)

MARKER = "# [MOD] mod.9 open in-watch Settings in standalone"


def patch(path: str) -> str:
    with open(path, encoding="utf-8") as f:
        text = f.read()

    if MARKER in text:
        return "skip (already patched)"

    if OLD not in text:
        raise RuntimeError(f"patch anchor not found in {path}")

    if text.count(OLD) != 1:
        raise RuntimeError(f"patch anchor not unique in {path}")

    text = text.replace(OLD, NEW, 1)
    with open(path, "w", encoding="utf-8") as f:
        f.write(text)
    return "patched"


def main() -> int:
    path = os.path.join(ROOT, TARGET_PATH)
    if not os.path.exists(path):
        print(f"[ERROR] missing: {path}", file=sys.stderr)
        return 1
    print(f"{TARGET_PATH}: {patch(path)}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
