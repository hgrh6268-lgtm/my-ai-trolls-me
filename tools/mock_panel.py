"""按 AiConfigScreen / ActionLibraryScreen 的坐标算一遍并画成图片，用来核对布局。

只是开发期的排版校验：字体用微软雅黑近似（汉 9px、ASCII 6px 宽度按 Minecraft 规则估算），
位置与尺寸完全照抄 Java 侧的算法，能在开游戏前发现越界、重叠、文字溢出。
"""
import os
import sys
import tempfile

from PIL import Image, ImageDraw, ImageFont

GUI_W, GUI_H = 360, 216
SCALE = 3
OUT = os.path.join(tempfile.gettempdir(), "preview")


def _find_font():
    """挑一个装得上的中文字体；找不到就退回 PIL 自带位图字体（只影响预览观感）。"""
    win = os.environ.get("WINDIR") or os.path.join("C:", os.sep, "Windows")
    for p in (os.path.join(win, "Fonts", "msyh.ttc"),
              os.path.join(win, "Fonts", "simhei.ttf"),
              "/System/Library/Fonts/PingFang.ttc",
              "/usr/share/fonts/opentype/noto/NotoSansCJK-Regular.ttc",
              "/usr/share/fonts/truetype/wqy/wqy-zenhei.ttc"):
        if os.path.exists(p):
            return p
    return None


FONT_PATH = _find_font()

WHITE = (237, 242, 250)
TEXT = (185, 199, 216)
HINT = (143, 160, 181)
DIM = (127, 135, 148)
GREEN = (123, 216, 143)
PURPLE = (199, 146, 234)
RED = (255, 160, 160)
YELLOW = (255, 209, 102)


def cw(text):
    """近似 Minecraft 字体宽度：汉字/全角 9px，其余 6px。"""
    width = 0
    for ch in text:
        width += 9 if ord(ch) > 0x2E80 else 6
    return width


def trim(text, chars):
    return text if len(text) <= chars else text[: chars - 1] + "…"


class Canvas:
    def __init__(self):
        self.image = Image.new("RGB", (GUI_W * SCALE, GUI_H * SCALE), (24, 28, 36))
        self.draw = ImageDraw.Draw(self.image)
        self.font = (ImageFont.truetype(FONT_PATH, 9 * SCALE) if FONT_PATH
                     else ImageFont.load_default())
        self.warnings = []
        # 假装背后是傍晚的场景，便于看对比度
        for y in range(0, GUI_H, 12):
            self.rect(0, y, GUI_W, y + 12, (46, 62, 44) if y % 24 == 0 else (38, 52, 38))

    def px(self, value):
        return int(round(value * SCALE))

    def rect(self, x1, y1, x2, y2, color, outline=None):
        self.draw.rectangle([self.px(x1), self.px(y1), self.px(x2) - 1, self.px(y2) - 1],
                            fill=color, outline=outline)

    def text(self, value, x, y, color=WHITE):
        self.draw.text((self.px(x), self.px(y - 1)), value, font=self.font, fill=color)

    def center(self, value, cx, y, color=WHITE):
        self.text(value, cx - cw(value) / 2, y, color)

    def widget(self, x, y, w, h, label=None, active=True, center=True):
        base = (72, 78, 90) if active else (44, 47, 54)
        self.rect(x, y, x + w, y + h, base, outline=(104, 112, 128) if active else (62, 66, 76))
        if label:
            color = WHITE if active else (120, 126, 136)
            if center:
                self.center(label, x + w / 2, y + (h - 9) / 2, color)
            else:
                self.text(label, x + 4, y + (h - 9) / 2, color)

    def box(self, x, y, w, h, value, bg=(10, 10, 12)):
        self.rect(x, y, x + w, y + h, bg, outline=(96, 102, 112))
        self.text(value, x + 4, y + (h - 9) / 2, WHITE)


def panel_bg(canvas, x, w, height=GUI_H):
    canvas.rect(x - 8, 4, x + w + 8, height - 4, (11, 13, 18))
    canvas.rect(x - 8, 4, x + w + 8, 5, (60, 74, 94))


# ---------------------------------------------------------------- 配置面板

def config_screen(page=1, width=GUI_W, height=GUI_H):
    canvas = Canvas()
    content_w = max(300, min(560, width - 28))
    content_x = (width - content_w) // 2
    content_top = 58
    bottom_y = height - 24
    row_h = max(16, min(26, max(72, bottom_y - 24 - content_top) // 5))
    panel_bg(canvas, content_x, content_w, height)

    tabs = ["模型", "裁决", "语音", "人物设定"]
    tab_w = min(112, (content_w - 24) // 4)
    tab_total = tab_w * 4 + 24
    tab_x = (width - tab_total) // 2
    canvas.center("界灵 · 控制面板", width / 2, 8)
    for i, label in enumerate(tabs):
        text = ("◆ " if i == page else "") + label
        canvas.widget(tab_x + (tab_w + 8) * i, 26, tab_w, 20, text, center=True)

    hints = ["选一个预设可自动填地址；Key 只存本地，不会同步给别人。",
             "数字改动保存后立即生效；悬停标签可看取值范围。",
             "GPT-SoVITS 用本机 api_v2.py；OpenAI 兼容走 /v1/audio/speech。",
             "这部分会原样进入系统提示词。"]
    canvas.text(hints[page], content_x, 48, HINT)

    def row_y(row):
        return content_top + row * row_h

    def col_w(columns):
        return (content_w - 8 * (columns - 1)) // columns

    def label_w(column_w):
        return min(46, max(30, column_w // 4))

    def field(x, y, w, label, value, tooltip=""):
        lw = label_w(w)
        canvas.text(label, x, y + (18 - 9) / 2, TEXT)
        canvas.box(x + lw + 4, y, w - lw - 4, 18, value)
        if cw(label) > lw:
            canvas.warnings.append(f"标签「{label}」宽 {cw(label)} > {lw}")

    def number(row, column, label, value):
        column_w = col_w(2)
        x = content_x + column * (column_w + 8)
        field(x, row_y(row), column_w, label, value)

    def check_bottom(y, what):
        if y + 18 > bottom_y - 22:
            canvas.warnings.append(f"{what} 底边 {y + 18} 越过状态区 {bottom_y - 22}")

    if page == 1:
        number(0, 0, "裁决间隔", "300")
        number(0, 1, "开口时间", "30")
        number(1, 0, "求情轮数", "1")
        number(1, 1, "抽牌数", "5")
        number(2, 0, "发言最短", "24")
        number(2, 1, "发言最长", "48")
        number(3, 0, "请求超时", "45")
        number(3, 1, "聊天上限", "220")
        number(4, 0, "裁决上限", "180")
        check_bottom(row_y(4), "裁决页第 5 行")
    elif page == 0:
        half = col_w(2)
        canvas.widget(content_x, row_y(0), half, 20, "本地 llama.cpp", center=False)
        canvas.widget(content_x + half + 8, row_y(0), half, 20, "填入该预设的地址")
        field(content_x, row_y(1), content_w, "接口地址", "http://127.0.0.1:8080/v1")
        field(content_x, row_y(2), content_w, "模型名", "qwen3.5-9b-abliterated")
        canvas.widget(content_x, row_y(3), half, 20, "思考 低", center=False)
        canvas.widget(content_x + half + 8, row_y(3), half, 20, "AI 功能：已开启")
        field(content_x, row_y(4), content_w, "API Key", "已配置（留空保持）")
        check_bottom(row_y(4), "模型页第 5 行")
    elif page == 2:
        half = col_w(2)
        canvas.widget(content_x, row_y(0), half, 20, "GPT-SoVITS", center=False)
        canvas.widget(content_x + half + 8, row_y(0), half, 20, "TTS：已关闭")
        field(content_x, row_y(1), content_w, "接口地址", "http://127.0.0.1:9880")
        field(content_x, row_y(2), content_w, "模型名", "tts-1")
        field(content_x, row_y(3), content_w, "音色", "alloy")
        field(content_x, row_y(4), content_w - 58, "API Key", "")
        canvas.widget(content_x + content_w - 54, row_y(4), 54, 20, "试听")
        check_bottom(row_y(4), "语音页第 5 行")

    button_w = (content_w - 24) // 4
    for i, label in enumerate(["测试连接", "立即裁决", "指令库", "保存并关闭"]):
        canvas.widget(content_x + (button_w + 8) * i, bottom_y, button_w, 20, label)
    if page == 2:
        canvas.text("语音 API Key：未配置", content_x, bottom_y - 23, DIM)
    if bottom_y + 20 > height:
        canvas.warnings.append(f"底部按钮越界：{bottom_y + 20} > {height}")
    return canvas


# ---------------------------------------------------------------- 指令库

SAMPLES = [
    ("xp_jackpot", "经验雨", "给目标一大笔经验", "good", "XP", True, False),
    ("hurt_light", "轻伤", "扣一点血，警告意味", "bad", "HURT", True, False),
    ("give_bread", "面包礼物", "给目标几块面包", "good", "GIVE", True, True),
    ("storm", "暴雨", "把天气变成暴雨", "neutral", "WEATHER", True, False),
    ("launch_up", "上天", "把目标弹到天上", "bad", "VELOCITY", False, False),
    ("heal_full", "治愈", "回满生命", "good", "HEAL", True, False),
    ("tp_spawn", "送回出生点", "把目标传回出生点", "neutral", "TELEPORT", True, False),
    ("wither_gentle", "温顺的凋零", "召一只不会攻击的凋零当坐骑", "neutral", "MOUNT", True, False),
]


def library_screen(width=GUI_W, height=GUI_H, query="", category="全部", selected=2):
    canvas = Canvas()
    content_w = max(320, min(620, width - 24))
    content_x = (width - content_w) // 2
    panel_bg(canvas, content_x, content_w, height)
    canvas.center("界灵 · 指令库", width / 2, 8)

    canvas.box(content_x, 24, content_w - 80, 18, query or "")
    if not query:
        canvas.text("搜索：id / 标题 / 描述 / 执行器", content_x + 4, 24 + (18 - 9) / 2, (110, 116, 128))
    canvas.widget(content_x + content_w - 74, 24, 74, 18, "返回面板")

    cats = [("全部", 251), ("好事", 78), ("中性", 96), ("坏事", 60), ("自定义", 1)]
    tab_w = (content_w - 16) // 5
    for i, (label, count) in enumerate(cats):
        active = label == category
        canvas.widget(content_x + i * (tab_w + 4), 46, tab_w, 16,
                     ("◆ " if active else "") + f"{label} {count}")
        if cw(("◆ " if active else "") + f"{label} {count}") > tab_w - 4:
            canvas.warnings.append(f"分类标签「{label} {count}」放不进 {tab_w}px")

    list_top = 46 + 16 + 4
    bottom = height - 22
    list_bottom = bottom - 12
    rows = max(1, (list_bottom - list_top) // 16)
    canvas.rect(content_x, list_top - 1, content_x + content_w, list_bottom, (18, 20, 26))

    entries = SAMPLES
    for i in range(rows):
        if i >= len(entries):
            break
        eid, title, desc, align, executor, enabled, custom = entries[i]
        y = list_top + i * 16
        if i == selected:
            canvas.rect(content_x, y, content_x + content_w, y + 16, (32, 62, 92))
        canvas.rect(content_x + 4, y + 5, content_x + 8, y + 9, GREEN if enabled else (102, 102, 102))
        color = (230, 237, 245) if enabled else DIM
        right = ("自定 · " if custom else "") + executor.lower()
        canvas.text(trim(title, 18), content_x + 12, y + 4, color)
        canvas.text(right, content_x + content_w - cw(right) - 10, y + 4, PURPLE if custom else DIM)
        if cw(right) + cw(trim(title, 18)) + 26 > content_w:
            canvas.warnings.append(f"行「{title}」标题与右侧标签撞车")

    bar_x = content_x + content_w - 4
    canvas.rect(bar_x - 1, list_top, bar_x + 3, list_bottom, (60, 64, 72))
    canvas.rect(bar_x - 1, list_top, bar_x + 3, list_top + 40, (110, 139, 176))

    canvas.text(f"共 251 条 · 可用 250 · 当前 8 条（1–7）", content_x, list_bottom + 2, HINT)

    button_w = (content_w - 18) // 4
    for i, label in enumerate(["编辑选中", "停用选中", "新增指令", "重载清单"]):
        canvas.widget(content_x + (button_w + 6) * i, bottom, button_w, 20, label)
        if cw(label) > button_w - 6:
            canvas.warnings.append(f"按钮「{label}」放不进 {button_w}px")
    return canvas


def main():
    os.makedirs(OUT, exist_ok=True)
    jobs = [
        ("裁决页", config_screen(1), [GUI_W, GUI_H]),
        ("裁决页-小窗", config_screen(1, 320, 200), [320, 200]),
        ("模型页", config_screen(0), [GUI_W, GUI_H]),
        ("语音页", config_screen(2), [GUI_W, GUI_H]),
        ("指令库", library_screen(), [GUI_W, GUI_H]),
        ("指令库-搜索", library_screen(query="凋零"), [GUI_W, GUI_H]),
    ]
    problems = []
    for name, canvas, _size in jobs:
        path = os.path.join(OUT, f"{name}.png")
        canvas.image.save(path)
        print(f"{name}: {path}")
        for warning in canvas.warnings:
            problems.append(f"{name}: {warning}")
    print("\n=== 布局问题 ===")
    print("\n".join(problems) if problems else "无")


if __name__ == "__main__":
    main()
