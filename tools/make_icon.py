"""生成 128x128 像素风格模组图标：三张扇形展开的牌，中间那张画着一只盯着你的眼睛 + 一抹坏笑。"""
from PIL import Image, ImageDraw

S = 128
img = Image.new("RGBA", (S, S), (0, 0, 0, 0))
d = ImageDraw.Draw(img)

# 背景：竖向渐变 + 中心紫色微光
top = (42, 33, 64)
bot = (16, 12, 30)
for y in range(S):
    t = y / (S - 1)
    d.line([(0, y), (S, y)], fill=tuple(int(top[i] + (bot[i] - top[i]) * t) for i in range(3)) + (255,))

glow = Image.new("RGBA", (S, S), (0, 0, 0, 0))
gd = ImageDraw.Draw(glow)
for r in range(58, 0, -2):
    a = int(6 + (58 - r) * 1.1)
    gd.ellipse([64 - r, 60 - r, 64 + r, 60 + r], fill=(120, 84, 255, min(a, 60)))
img = Image.alpha_composite(img, glow)
d = ImageDraw.Draw(img)


def card(cx, cy, w, h, angle, body, edge, tilt_fill=None):
    out = Image.new("RGBA", (S, S), (0, 0, 0, 0))
    od = ImageDraw.Draw(out)
    x0, y0, x1, y1 = cx - w // 2, cy - h // 2, cx + w // 2, cy + h // 2
    od.rounded_rectangle([x0, y0, x1, y1], radius=4, fill=body, outline=edge, width=3)
    return out.rotate(angle, center=(cx, cy), resample=Image.NEAREST)


# 两张背后的牌（暗紫）
img = Image.alpha_composite(img, card(38, 66, 44, 66, 30, (88, 68, 142, 255), (58, 42, 96, 255)))
img = Image.alpha_composite(img, card(90, 66, 44, 66, -30, (88, 68, 142, 255), (58, 42, 96, 255)))
d = ImageDraw.Draw(img)

# 正面牌（羊皮纸色）
CX, CY, W, H = 64, 64, 50, 74
x0, y0, x1, y1 = CX - W // 2, CY - H // 2, CX + W // 2, CY + H // 2
d.rounded_rectangle([x0 + 2, y0 + 3, x1 + 2, y1 + 3], radius=5, fill=(10, 8, 20, 120))  # 阴影
d.rounded_rectangle([x0, y0, x1, y1], radius=5, fill=(244, 236, 216, 255),
                    outline=(30, 22, 48, 255), width=3)
d.rounded_rectangle([x0 + 5, y0 + 5, x1 - 5, y1 - 5], radius=3, outline=(107, 63, 212, 255), width=2)

# 牌顶五个小点：一局抽五张
for i in range(5):
    px = CX - 12 + i * 6
    d.rectangle([px, y0 + 10, px + 3, y0 + 13], fill=(107, 63, 212, 255) if i % 2 == 0 else (168, 140, 240, 255))

# 眼睛
d.ellipse([CX - 17, 47, CX + 17, 69], fill=(247, 243, 255, 255), outline=(30, 22, 48, 255), width=2)
d.ellipse([CX - 13, 49, CX + 13, 67], fill=(122, 74, 224, 255))
d.ellipse([CX - 7, 50, CX + 7, 66], fill=(22, 14, 40, 255))
d.rectangle([CX + 1, 52, CX + 5, 56], fill=(255, 255, 255, 255))  # 高光

# 坏笑
smirk = [(CX - 12, 82), (CX - 6, 86), (CX + 2, 87), (CX + 9, 84), (CX + 13, 79)]
for i in range(len(smirk) - 1):
    d.line([smirk[i], smirk[i + 1]], fill=(30, 22, 48, 255), width=3)
d.rectangle([CX + 11, 75, CX + 14, 78], fill=(30, 22, 48, 255))  # 嘴角的小钩

# 外框
d.rounded_rectangle([1, 1, S - 2, S - 2], radius=10, outline=(107, 63, 212, 255), width=3)

import pathlib

out = pathlib.Path(__file__).resolve().parents[1] / "common/src/main/resources/assets/mcai/icon.png"
img.save(out)
print("written:", out)

