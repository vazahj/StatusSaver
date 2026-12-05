"""Builds the Play Store graphics from real app screenshots.

  python compose_store_graphics.py <raw_screenshot_dir> <fastlane en-US dir> [status_bar_px]

Raw screenshots (1080x2400, demo content only: see demo_images.py and the "demo" build in
play-store/PLAY_CONSOLE.md). The phone's own status bar (top status_bar_px rows, default 107 = realme
RMX5070; `adb shell dumpsys window | grep statusBars` gives it) is painted over with a plain
12:00 / wifi / signal / battery one; pass 0 to keep it as captured:
  1_picker.png 2_viewer_photo.png 3_viewer_video.png 4_select.png 5_info.png 7_privacy.png
Writes: images/phoneScreenshots/1..6_en-US.png (1080x1920), images/featureGraphic.png (1024x500),
        images/icon.png (512x512).
"""
import math
import os
import sys

from PIL import Image, ImageDraw, ImageFilter, ImageFont

RAW = OUT = None                             # set from the command line in __main__
FONT_BOLD = "C:/Windows/Fonts/segoeuib.ttf"
FONT_REG = "C:/Windows/Fonts/segoeui.ttf"
FONT_SEMI = "C:/Windows/Fonts/seguisb.ttf"
STATUS_BAR = 107                             # px; overridden by the optional 3rd argument
LAUNCHER_GREEN = (0x25, 0xD3, 0x66)          # same as res/values/colors.xml
BG_TOP, BG_BOTTOM = (0x16, 0x9A, 0x52), (0x0B, 0x5E, 0x35)   # darker greens so white text stays readable
SS = 4                                       # supersampling for smooth edges

SHOTS = [
    ("1_picker.png", "Choose which\nstatuses to save"),
    ("2_viewer_photo.png", "View full-screen,\nswipe and zoom"),
    ("3_viewer_video.png", "Play videos\nright in the app"),
    ("4_select.png", "Share or delete\nseveral at once"),
    ("5_info.png", "Rename, share and\nsee every detail"),
    ("7_privacy.png", "Private by design:\nno ads, no tracking"),
]


def gradient(size, top, bottom, horizontal=False):
    w, h = size
    img = Image.new("RGB", size)
    d = ImageDraw.Draw(img)
    n = w if horizontal else h
    for i in range(n):
        t = i / max(n - 1, 1)
        c = tuple(int(top[k] + (bottom[k] - top[k]) * t) for k in range(3))
        d.line([(i, 0), (i, h)] if horizontal else [(0, i), (w, i)], fill=c)
    return img


def glyph(size, fg, bg=None, circle=False):
    """The launcher artwork (segmented ring + download arrow), 108-unit viewport, cropped to the visible 72 units."""
    big = size * SS
    img = Image.new("RGBA", (big, big), (0, 0, 0, 0))
    d = ImageDraw.Draw(img)
    if bg is not None:
        if circle:
            d.ellipse([0, 0, big - 1, big - 1], fill=bg)
        else:
            d.rectangle([0, 0, big, big], fill=bg)
    s = big / 72.0                      # visible area 18..90 of the 108 viewport

    def p(x, y):
        return ((x - 18) * s, (y - 18) * s)

    r, w = 24 * s, 4.5 * s
    c = p(54, 54)
    box = [c[0] - r, c[1] - r, c[0] + r, c[1] + r]
    for start in (54, 144, 234, 324):
        d.arc(box, start, start + 72, fill=fg, width=int(w))
        for a in (start, start + 72):     # round caps
            x = c[0] + (r - w / 2) * math.cos(math.radians(a))
            y = c[1] + (r - w / 2) * math.sin(math.radians(a))
            d.ellipse([x - w / 2, y - w / 2, x + w / 2, y + w / 2], fill=fg)

    def line(a, b, width):
        d.line([p(*a), p(*b)], fill=fg, width=int(width * s))
        for q in (a, b):
            x, y = p(*q)
            rr = width * s / 2
            d.ellipse([x - rr, y - rr, x + rr, y + rr], fill=fg)

    line((54, 41.5), (54, 63.5), 5)
    line((45, 55), (54, 64), 5)
    line((54, 64), (63, 55), 5)
    return img.resize((size, size), Image.LANCZOS)


def rounded(img, radius):
    mask = Image.new("L", (img.width * SS, img.height * SS), 0)
    ImageDraw.Draw(mask).rounded_rectangle([0, 0, mask.width - 1, mask.height - 1], radius * SS, fill=255)
    mask = mask.resize(img.size, Image.LANCZOS)
    out = Image.new("RGBA", img.size, (0, 0, 0, 0))
    out.paste(img, (0, 0), mask)
    return out


def phone(screen, width):
    """Screenshot in a thin dark bezel with rounded corners."""
    bezel = max(8, width // 50)
    scr = screen.convert("RGB").resize((width, round(screen.height * width / screen.width)), Image.LANCZOS)
    scr = rounded(scr, width // 15)
    body = Image.new("RGBA", (scr.width + 2 * bezel, scr.height + 2 * bezel), (0, 0, 0, 0))
    body = Image.alpha_composite(body, rounded(Image.new("RGB", body.size, (14, 14, 16)), width // 15 + bezel))
    body.alpha_composite(scr, (bezel, bezel))
    return body


def drop_shadow(canvas, item, pos, blur=30, offset=18, alpha=110):
    sh = Image.new("RGBA", canvas.size, (0, 0, 0, 0))
    a = item.split()[-1].point(lambda v: alpha if v else 0)
    sh.paste((0, 0, 0, 255), (pos[0], pos[1] + offset), a)
    canvas.alpha_composite(sh.filter(ImageFilter.GaussianBlur(blur)))
    canvas.alpha_composite(item, pos)


def caption(draw, text, center_x, top, max_width, size=74):
    while True:
        font = ImageFont.truetype(FONT_BOLD, size)
        if all(draw.textlength(line, font=font) <= max_width for line in text.split("\n")) or size < 40:
            break
        size -= 2
    y = top
    for line in text.split("\n"):
        draw.text((center_x, y), line, font=font, fill="white", anchor="ma")
        y += int(size * 1.18)


def clean_status_bar(img, height):
    """Replace the top `height` rows (the phone's status bar: real time, carrier and notification icons)
    with a plain 12:00 / wifi / signal / battery bar that keeps the bar's own background."""
    img = img.convert("RGB")
    if height <= 0:
        return img
    k, w = SS, img.width
    bar = Image.new("RGB", (w * k, height * k))
    d = ImageDraw.Draw(bar)
    for y in range(height):                  # background from the left edge, row by row (flat or gradient)
        d.rectangle([0, y * k, w * k, y * k + k], fill=img.getpixel((6, y)))
    bg = img.getpixel((6, height // 2))
    fg = (255, 255, 255) if sum(bg) < 384 else (29, 27, 32)
    u = height / 107 * k                     # sizes below are for a 107 px bar
    cy = 61 * u
    d.text((60 * u, cy), "12:00", font=ImageFont.truetype(FONT_SEMI, round(40 * u)), fill=fg, anchor="lm")
    bx, bw, bh = (w - 60) * k - 26 * u, 26 * u, 42 * u           # battery
    d.rounded_rectangle([bx + 7 * u, cy - bh / 2 - 4 * u, bx + bw - 7 * u, cy - bh / 2 + 2 * u], 2 * u, fill=fg)
    d.rounded_rectangle([bx, cy - bh / 2, bx + bw, cy + bh / 2], 5 * u, fill=fg)
    sx = bx - 22 * u                                              # cellular
    d.polygon([(sx, cy - 19 * u), (sx, cy + 19 * u), (sx - 38 * u, cy + 19 * u)], fill=fg)
    wx, wy, r = sx - 74 * u, cy + 18 * u, 40 * u                  # wifi
    d.pieslice([wx - r, wy - r, wx + r, wy + r], 225, 315, fill=fg)
    img.paste(bar.resize((w, height), Image.LANCZOS), (0, 0))
    return img


def raw(name):
    return clean_status_bar(Image.open(os.path.join(RAW, name)), STATUS_BAR)


def screenshots():
    out_dir = os.path.join(OUT, "images", "phoneScreenshots")
    os.makedirs(out_dir, exist_ok=True)
    for i, (name, text) in enumerate(SHOTS, 1):
        canvas = gradient((1080, 1920), BG_TOP, BG_BOTTOM).convert("RGBA")
        caption(ImageDraw.Draw(canvas), text, 540, 96, 980)
        ph = phone(raw(name), 690)
        drop_shadow(canvas, ph, ((1080 - ph.width) // 2, 1920 - ph.height - 22))
        path = os.path.join(out_dir, f"{i}_en-US.png")
        canvas.convert("RGB").save(path, optimize=True)
        print("wrote", path)


def feature_graphic():
    W, H = 1024, 500
    canvas = gradient((W, H), BG_TOP, BG_BOTTOM, horizontal=True).convert("RGBA")
    d = ImageDraw.Draw(canvas)
    icon = glyph(132, LAUNCHER_GREEN, bg=(255, 255, 255, 255), circle=True)
    drop_shadow(canvas, icon, (64, 70), blur=12, offset=6, alpha=90)
    d.text((62, 222), "Status Saver", font=ImageFont.truetype(FONT_BOLD, 74), fill="white")
    f = ImageFont.truetype(FONT_REG, 33)
    d.text((66, 330), "Pick the statuses you want to save.", font=f, fill=(235, 255, 242))
    d.text((66, 374), "Private, offline and ad-free.", font=f, fill=(235, 255, 242))
    ph = phone(raw("1_picker.png"), 300)
    drop_shadow(canvas, ph, (W - ph.width - 70, 52), blur=18, offset=10)
    path = os.path.join(OUT, "images", "featureGraphic.png")
    canvas.convert("RGB").save(path, optimize=True)
    print("wrote", path)


def store_icon():
    # Play applies its own rounded mask: full-bleed square, no shadow.
    icon = glyph(512, (255, 255, 255, 255), bg=LAUNCHER_GREEN + (255,))
    path = os.path.join(OUT, "images", "icon.png")
    icon.convert("RGB").save(path, optimize=True)
    print("wrote", path)


if __name__ == "__main__":
    RAW, OUT = sys.argv[1], sys.argv[2]
    if len(sys.argv) > 3:
        STATUS_BAR = int(sys.argv[3])
    os.makedirs(os.path.join(OUT, "images"), exist_ok=True)
    screenshots()
    feature_graphic()
    store_icon()
