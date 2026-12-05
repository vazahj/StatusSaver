"""Recruiting creatives for the closed test (12+ testers for 14 days).

  python tester_creative.py <raw_screenshot_dir> <out_dir>

Uses the raw 1_picker.png capture (see compose_store_graphics.py, which also replaces its status bar) and writes:
  tester_story_1080x1920.png   WhatsApp Status / Instagram & Facebook Stories
  tester_post_1080x1080.png    feed posts, groups, LinkedIn
"""
import os
import sys

from PIL import Image, ImageDraw, ImageFont

from compose_store_graphics import (BG_BOTTOM, BG_TOP, FONT_BOLD, FONT_REG, LAUNCHER_GREEN, STATUS_BAR,
                                    clean_status_bar, drop_shadow, glyph, gradient, phone)

FONT_SEMI = "C:/Windows/Fonts/seguisb.ttf"
WHITE = (255, 255, 255)
MINT = (220, 255, 234)
DARK_GREEN = (11, 94, 53)

STEPS = [
    ("Send me your Gmail", "so I can add you to the test"),
    ("Tap the invite link", "and install from Google Play"),
    ("Keep it for 14 days", "use it now and then, that’s all"),
]
PERKS = ["Free", "No ads", "No tracking", "Android 7+"]


def screen(raw):
    return clean_status_bar(Image.open(os.path.join(raw, "1_picker.png")), STATUS_BAR)


def font(path, size):
    return ImageFont.truetype(path, size)


def pill(d, x, y, text, f, fg, bg, pad_x=26, pad_y=12, anchor_center=False):
    w = d.textlength(text, font=f)
    h = f.size + 2 * pad_y
    if anchor_center:
        x = x - (w + 2 * pad_x) / 2
    d.rounded_rectangle([x, y, x + w + 2 * pad_x, y + h], radius=h / 2, fill=bg)
    d.text((x + pad_x, y + h / 2), text, font=f, fill=fg, anchor="lm")
    return x + w + 2 * pad_x, y + h


def steps(d, x, y, gap, size=40, sub_size=28, circle=58):
    for i, (title, sub) in enumerate(STEPS, 1):
        d.ellipse([x, y, x + circle, y + circle], fill=WHITE)
        d.text((x + circle / 2, y + circle / 2 + 1), str(i), font=font(FONT_BOLD, int(circle * 0.55)),
               fill=DARK_GREEN, anchor="mm")
        d.text((x + circle + 22, y - 4), title, font=font(FONT_BOLD, size), fill=WHITE)
        d.text((x + circle + 22, y + size + 4), sub, font=font(FONT_REG, sub_size), fill=MINT)
        y += gap


def perks_row(d, cx, y, size=30):
    f = font(FONT_SEMI, size)
    widths = [d.textlength(p, font=f) + 52 for p in PERKS]
    total = sum(widths) + 16 * (len(PERKS) - 1)
    x = cx - total / 2
    for p, w in zip(PERKS, widths):
        pill(d, x, y, p, f, WHITE, (255, 255, 255, 46), pad_x=26, pad_y=10)
        x += w + 16


def story(raw, out):
    W, H = 1080, 1920
    c = gradient((W, H), BG_TOP, BG_BOTTOM).convert("RGBA")
    layer = Image.new("RGBA", c.size, (0, 0, 0, 0))
    d = ImageDraw.Draw(layer)

    icon = glyph(96, LAUNCHER_GREEN, bg=WHITE + (255,), circle=True)
    drop_shadow(c, icon, (72, 96), blur=10, offset=5, alpha=80)
    d.text((186, 144), "Status Saver", font=font(FONT_BOLD, 46), fill=WHITE, anchor="lm")
    pill(d, 72, 236, "ANDROID TESTERS WANTED", font(FONT_BOLD, 30), DARK_GREEN, WHITE)

    d.text((72, 320), "Help me launch", font=font(FONT_BOLD, 92), fill=WHITE)
    d.text((72, 424), "my first app", font=font(FONT_BOLD, 92), fill=WHITE)
    d.text((72, 556), "Pick and save the statuses you’ve viewed.", font=font(FONT_REG, 38), fill=MINT)
    d.text((72, 604), "I need 12+ testers before it can go live", font=font(FONT_REG, 38), fill=MINT)
    d.text((72, 652), "on Google Play.", font=font(FONT_REG, 38), fill=MINT)

    steps(d, 72, 820, 228, size=42, sub_size=29, circle=62)
    d.text((72, 1500), "Takes about 2 minutes to join.", font=font(FONT_SEMI, 34), fill=WHITE)
    d.text((72, 1546), "Your feedback shapes version 1.", font=font(FONT_REG, 32), fill=MINT)

    c.alpha_composite(layer)
    ph = phone(screen(raw), 400)
    drop_shadow(c, ph, (W - ph.width - 40, 760), blur=26, offset=16)

    d = ImageDraw.Draw(c)
    layer = Image.new("RGBA", c.size, (0, 0, 0, 0))
    perks_row(ImageDraw.Draw(layer), W / 2, 1682)
    c.alpha_composite(layer)
    d = ImageDraw.Draw(c)
    d.rounded_rectangle([72, 1772, W - 72, 1872], radius=50, fill=WHITE)
    d.text((W / 2, 1822), "Reply with your Gmail to join", font=font(FONT_BOLD, 44), fill=DARK_GREEN, anchor="mm")
    path = os.path.join(out, "tester_story_1080x1920.png")
    c.convert("RGB").save(path, optimize=True)
    print("wrote", path)


def post(raw, out):
    W = H = 1080
    c = gradient((W, H), BG_TOP, BG_BOTTOM).convert("RGBA")
    layer = Image.new("RGBA", c.size, (0, 0, 0, 0))
    d = ImageDraw.Draw(layer)

    icon = glyph(72, LAUNCHER_GREEN, bg=WHITE + (255,), circle=True)
    drop_shadow(c, icon, (64, 64), blur=8, offset=4, alpha=80)
    d.text((152, 100), "Status Saver", font=font(FONT_BOLD, 38), fill=WHITE, anchor="lm")
    pill(d, 64, 172, "ANDROID TESTERS WANTED", font(FONT_BOLD, 26), DARK_GREEN, WHITE, pad_x=22, pad_y=10)

    d.text((64, 240), "Help me launch", font=font(FONT_BOLD, 70), fill=WHITE)
    d.text((64, 320), "my first app", font=font(FONT_BOLD, 70), fill=WHITE)
    d.text((64, 422), "Free app to pick and save the statuses", font=font(FONT_REG, 30), fill=MINT)
    d.text((64, 460), "you’ve viewed. I need 12+ testers.", font=font(FONT_REG, 30), fill=MINT)

    steps(d, 64, 548, 118, size=34, sub_size=24, circle=52)
    c.alpha_composite(layer)

    ph = phone(screen(raw), 330)
    drop_shadow(c, ph, (W - ph.width - 56, 150), blur=22, offset=14)

    layer = Image.new("RGBA", c.size, (0, 0, 0, 0))
    perks_row(ImageDraw.Draw(layer), W / 2, 902, size=26)
    c.alpha_composite(layer)
    d = ImageDraw.Draw(c)
    d.rounded_rectangle([64, 972, W - 64, 1040], radius=34, fill=WHITE)
    d.text((W / 2, 1006), "Reply with your Gmail to join", font=font(FONT_BOLD, 36), fill=DARK_GREEN, anchor="mm")
    path = os.path.join(out, "tester_post_1080x1080.png")
    c.convert("RGB").save(path, optimize=True)
    print("wrote", path)


if __name__ == "__main__":
    raw_dir, out_dir = sys.argv[1], sys.argv[2]
    os.makedirs(out_dir, exist_ok=True)
    story(raw_dir, out_dir)
    post(raw_dir, out_dir)
