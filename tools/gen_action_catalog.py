"""从 actions.json 生成 docs/指令清单.md。

用法（项目根目录）：
    python tools/gen_action_catalog.py
"""

from __future__ import annotations

import json
from collections import Counter
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
ACTIONS = ROOT / "src/main/resources/data/mcai/actions.json"
OUTPUT = ROOT / "docs/指令清单.md"

EXEC_LABEL = {
    "GIVE": "给予物品", "EFFECT": "施加状态", "DROP_EQUIPMENT": "掉落装备",
    "SCATTER_INVENTORY": "散落背包", "SHUFFLE_INVENTORY": "打乱背包", "TELEPORT": "传送",
    "SUMMON": "召唤生物", "XP": "经验", "HEAL": "治疗", "FEED": "饱食", "REPAIR": "修理",
    "SOUND": "音效", "ANNOUNCE": "全体公告", "WEATHER": "天气", "TIME": "时间",
    "ATTRIBUTE": "属性", "CONTROLS": "反向操作", "VELOCITY": "弹射", "FIREWORK": "烟花",
    "KILL": "击杀", "TITLE": "标题字幕", "HURT": "轻伤", "TELEPORT_RANDOM": "随机安全传送",
    "MOUNT": "坐骑", "PARTICLE": "环绕粒子", "DROP_ITEMS": "天降物品",
    "SUMMON_PET": "召唤宠物", "TRANSFORM_ITEM": "物品转换", "BOSSBAR": "紫色横幅",
    "RANDOM_EFFECT": "随机效果",
}
TARGET = {"SINGLE": "单体", "ALL": "全体", "SINGLE_OR_ALL": "单体/全体"}
SECTIONS = (("善意", "good"), ("中立", "neutral"), ("恶意", "bad"))


def effect(action: dict) -> str:
    executor = action["executor"]
    params = action["parameters"]
    if executor == "GIVE":
        return f"给 {params['item']} ×{params['count']}"
    if executor == "EFFECT":
        amplifier = f"（等级 {params['amplifier']}）" if params.get("amplifier") else ""
        return f"{params['effect']} {params['durationSeconds']}s{amplifier}"
    if executor == "DROP_EQUIPMENT":
        return {"HANDS": "丢手上物品", "ARMOR": "丢护甲", "ALL": "丢全部装备",
                "RANDOM": "随机丢一件"}[params["mode"]]
    if executor == "SCATTER_INVENTORY":
        return f"背包随机掉 {params['count']} 件"
    if executor == "SHUFFLE_INVENTORY":
        return "打乱背包顺序"
    if executor == "TELEPORT":
        return {"HIGH": "抬到 y=1000", "SMALL_SKY": "抬高 12 格",
                "RANDOM_NEARBY": "32 格内随机落点",
                "SWAP_PLAYERS": "两人互换位置"}[params["mode"]]
    if executor == "TELEPORT_RANDOM":
        return f"{params['radius']} 格内随机安全落点"
    if executor == "SUMMON":
        return f"召唤 {params['entity']} ×{params['count']}（半径 {params['radius']}）"
    if executor == "SUMMON_PET":
        return f"召唤已驯服 {params['entity']} ×{params['count']}"
    if executor == "MOUNT":
        return f"坐骑 {params['entity']}，{params['seconds']}s"
    if executor == "PARTICLE":
        return f"{params['type']} 粒子 {params['seconds']}s"
    if executor == "DROP_ITEMS":
        return f"天降 {params['item']} ×{params['count']}"
    if executor == "TRANSFORM_ITEM":
        return f"{params['from']} → {params['to']}，最多 {params['count']}"
    if executor == "BOSSBAR":
        return f"横幅「{params['text']}」{params['seconds']}s"
    if executor == "RANDOM_EFFECT":
        return f"随机状态 {params['seconds']}s"
    if executor == "XP":
        return f"经验 {params['levels']:+d} 级"
    if executor == "HEAL":
        return f"治疗 {params['amount']}"
    if executor == "FEED":
        return f"饱食 +{params['amount']}"
    if executor == "REPAIR":
        return f"修理 {params['amount']}"
    if executor == "SOUND":
        return f"音效 {params['sound']}"
    if executor == "ANNOUNCE":
        text = params["text"]
        return f"公告「{text[:24]}…」" if len(text) > 24 else f"公告「{text}」"
    if executor == "WEATHER":
        return f"{params['weather']} {params['durationSeconds']}s"
    if executor == "TIME":
        return f"时间跳到 {params['time']}"
    if executor == "ATTRIBUTE":
        name = params["attribute"].replace("minecraft:generic.", "")
        return f"{name} = {params['value']}，{params['durationSeconds']}s"
    if executor == "CONTROLS":
        return f"反向操作 {params['durationSeconds']}s"
    if executor == "VELOCITY":
        return f"弹射 v={params['vertical']} h={params['horizontal']}"
    if executor == "FIREWORK":
        return f"放 {params['count']} 发烟花"
    if executor == "KILL":
        return "直接击杀"
    if executor == "TITLE":
        return f"标题「{params['text']}」{params['seconds']}s"
    if executor == "HURT":
        return f"魔法伤害 {params['amount']}"
    return executor


def main() -> None:
    data = json.loads(ACTIONS.read_text(encoding="utf-8"))
    actions = data["actions"]
    counts = Counter(action["alignment"] for action in actions)
    executors = Counter(action["executor"] for action in actions)

    lines: list[str] = []
    lines.append(f"# 指令清单（{len(actions)} 条）\n\n")
    lines.append("由 `tools/gen_action_catalog.py` 从 `src/main/resources/data/mcai/actions.json` 生成。"
                 "每轮从全部条目里**等概率纯随机**抽 5 张，不按权重、冷却、倾向或历史干预。\n\n")
    lines.append(f"- 善意 {counts['good']} 条 / 中立 {counts['neutral']} 条 / 恶意 {counts['bad']} 条\n")
    lines.append("- 执行器分布：" + "、".join(
        f"{EXEC_LABEL.get(name, name)} {count}" for name, count in executors.most_common()) + "\n")

    for title, key in SECTIONS:
        lines.append(f"\n## {title}（{counts[key]} 条）\n\n")
        lines.append("| # | ID | 名称 | 目标 | 效果 | 说明 |\n|---|---|---|---|---|---|\n")
        index = 0
        for action in actions:
            if action["alignment"] != key:
                continue
            index += 1
            description = action["description"].replace("|", "／")
            lines.append(f"| {index} | `{action['id']}` | {action['title']} | "
                         f"{TARGET[action['targetMode']]} | {effect(action)} | {description} |\n")

    OUTPUT.parent.mkdir(parents=True, exist_ok=True)
    OUTPUT.write_text("".join(lines), encoding="utf-8")
    print(f"wrote {OUTPUT} ({len(actions)} actions, mix={dict(counts)})")


if __name__ == "__main__":
    main()
