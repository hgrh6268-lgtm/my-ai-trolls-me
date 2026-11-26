"""Offline checks for the bundled 250-action table.

Run from the project root:
    python tools/validate_actions.py
"""

from __future__ import annotations

import json
import random
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
ACTIONS = ROOT / "src/main/resources/data/mcai/actions.json"

EXECUTORS = {
    "GIVE", "EFFECT", "DROP_EQUIPMENT", "SCATTER_INVENTORY", "SHUFFLE_INVENTORY",
    "TELEPORT", "SUMMON", "XP", "HEAL", "FEED", "REPAIR", "SOUND", "ANNOUNCE",
    "WEATHER", "TIME", "ATTRIBUTE", "CONTROLS", "VELOCITY", "FIREWORK", "KILL",
    "TITLE", "HURT",
    "TELEPORT_RANDOM", "MOUNT", "PARTICLE", "DROP_ITEMS", "SUMMON_PET",
    "TRANSFORM_ITEM", "BOSSBAR", "RANDOM_EFFECT",
}
TARGET_MODES = {"SINGLE", "ALL", "SINGLE_OR_ALL"}
ALIGNMENTS = {"good", "neutral", "bad"}
REQUIRED = {"id", "title", "description", "alignment", "targetMode", "executor", "parameters", "enabled"}


def fail(message: str) -> None:
    raise SystemExit("FAIL: " + message)


def main() -> None:
    data = json.loads(ACTIONS.read_text(encoding="utf-8"))
    actions = data.get("actions")
    if not isinstance(actions, list) or len(actions) != 250:
        fail(f"expected exactly 250 actions, got {len(actions) if isinstance(actions, list) else 'invalid'}")
    ids = [action.get("id") for action in actions]
    if len(set(ids)) != 250:
        fail("action ids are not unique")

    for action in actions:
        if set(action) != REQUIRED:
            fail(f"{action.get('id')}: unexpected fields {set(action) ^ REQUIRED}")
        if action["executor"] not in EXECUTORS:
            fail(f"{action['id']}: unknown executor")
        if action["targetMode"] not in TARGET_MODES:
            fail(f"{action['id']}: unknown target mode")
        if action["alignment"] not in ALIGNMENTS:
            fail(f"{action['id']}: unknown alignment")
        if not action["enabled"]:
            fail(f"{action['id']}: bundled actions must start enabled")
        params = action["parameters"]
        if not isinstance(params, dict):
            fail(f"{action['id']}: parameters must be an object")
        if action["executor"] == "CONTROLS" and not 15 <= params.get("durationSeconds", 0) <= 60:
            fail(f"{action['id']}: reverse controls must last 15-60 seconds")
        if action["executor"] == "ATTRIBUTE" and not 10 <= params.get("durationSeconds", 0) <= 60:
            fail(f"{action['id']}: temporary attributes must last 10-60 seconds")
        for key in ("seconds", "durationSeconds"):
            if key in params and params[key] > 120:
                fail(f"{action['id']}: {key} exceeds the global 120s ceiling")
        if action["executor"] == "WEATHER" and not 30 <= params.get("durationSeconds", 0) <= 90:
            fail(f"{action['id']}: weather must last 30-90 seconds")
        if action["executor"] == "SUMMON" and not (1 <= params.get("count", 0) <= 12):
            fail(f"{action['id']}: at most 12 summons per action")
        if action["executor"] == "SUMMON_PET" and not (1 <= params.get("count", 0) <= 3):
            fail(f"{action['id']}: at most 3 pets per action")
        if action["executor"] in ("DROP_ITEMS", "SCATTER_INVENTORY", "FIREWORK") \
                and not (1 <= params.get("count", 0) <= 8):
            fail(f"{action['id']}: at most 8 generated or dropped items")
        if action["executor"] == "TRANSFORM_ITEM" and not (1 <= params.get("count", 0) <= 16):
            fail(f"{action['id']}: transform at most 16 items")
        if action["executor"] == "MOUNT" and not 15 <= params.get("seconds", 0) <= 60:
            fail(f"{action['id']}: mounts must last 15-60 seconds")
        if action["executor"] == "PARTICLE" and not 3 <= params.get("seconds", 0) <= 15:
            fail(f"{action['id']}: particle effects must last 3-15 seconds")
        if action["executor"] == "BOSSBAR" and not 5 <= params.get("seconds", 0) <= 30:
            fail(f"{action['id']}: boss bars must last 5-30 seconds")
        if action["executor"] == "RANDOM_EFFECT" and not 10 <= params.get("seconds", 0) <= 40:
            fail(f"{action['id']}: random effects must last 10-40 seconds")
        if action["executor"] == "TELEPORT_RANDOM" and not 32 <= params.get("radius", 0) <= 400:
            fail(f"{action['id']}: random teleport radius outside 32-400")
        if action["executor"] == "EFFECT":
            maximum = 60 if action["alignment"] == "bad" else 120
            if not 1 <= params.get("durationSeconds", 0) <= maximum:
                fail(f"{action['id']}: effect duration outside {maximum}s safety limit")

    rng = random.Random(20261126)
    draws = set()
    for _ in range(5000):
        picked = rng.sample(actions, 5)
        if len({item["id"] for item in picked}) != 5:
            fail("a draw contained duplicates")
        draws.update(item["id"] for item in picked)
    if len(draws) != len(actions):
        fail("a uniform sample failed to cover all actions")

    kinds = {}
    for action in actions:
        kinds[action["alignment"]] = kinds.get(action["alignment"], 0) + 1
    total = len(actions)
    for kind in ("good", "neutral", "bad"):
        share = kinds.get(kind, 0) / total
        if not 0.30 <= share <= 0.37:
            fail(f"{kind} share {share:.2%} is outside the 1:1:1 target")
    print(f"PASS: {total} valid unique actions; 5000 uniform 5-card draws covered all ids; mix={kinds}")


if __name__ == "__main__":
    main()
