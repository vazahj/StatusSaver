"""Generates original, people-free demo 'status' images for store screenshots."""
import math
import os
import random
import secrets
import sys

from PIL import Image, ImageChops, ImageDraw, ImageFilter, ImageFont

OUT = sys.argv[1]
W, H = 1080, 1920
FONTS = "C:/Windows/Fonts/"


def lerp(a, b, t):
    return tuple(int(a[i] + (b[i] - a[i]) * t) for i in range(3))


def vgrad(stops):
    img = Image.new("RGB", (W, H))
    d = ImageDraw.Draw(img)
    for y in range(H):
        t = y / (H - 1)
        for i in range(len(stops) - 1):
            p0, c0 = stops[i]
            p1, c1 = stops[i + 1]
            if p0 <= t <= p1:
                d.line([(0, y), (W, y)], fill=lerp(c0, c1, (t - p0) / max(p1 - p0, 1e-6)))
                break
    return img


def add(a, b):
    return ImageChops.add(a, b)


def glow(img, c, r, col):
    layer = Image.new("RGB", img.size)
    d = ImageDraw.Draw(layer)
    d.ellipse([c[0] - r * 3, c[1] - r * 3, c[0] + r * 3, c[1] + r * 3], fill=tuple(int(v * 0.55) for v in col))
    return add(img, layer.filter(ImageFilter.GaussianBlur(r * 1.2)))


def ridge(base, amp, seed, rough=6):
    rnd = random.Random(seed)
    phases = [rnd.uniform(0, 6.28) for _ in range(rough)]
    pts = [(x, base + sum(amp / (k + 1) * math.sin(x / (180 / (k + 1)) + phases[k]) for k in range(rough)))
           for x in range(0, W + 20, 20)]
    return pts + [(W, H), (0, H)]


def sunset():
    img = vgrad([(0, (40, 30, 90)), (0.35, (200, 70, 110)), (0.55, (255, 150, 80)), (0.62, (255, 200, 120)), (1, (60, 30, 60))])
    img = glow(img, (560, 1130), 110, (255, 210, 140))
    d = ImageDraw.Draw(img)
    d.ellipse([450, 1020, 670, 1240], fill=(255, 236, 190))
    for i, (base, col) in enumerate([(1180, (120, 50, 90)), (1300, (80, 35, 75)), (1450, (50, 25, 55)), (1620, (30, 15, 35))]):
        d.polygon(ridge(base, 90 - i * 10, 10 + i), fill=col)
    return img


def beach():
    img = vgrad([(0, (70, 150, 230)), (0.45, (170, 215, 245)), (0.5, (30, 120, 170)), (0.7, (60, 170, 190)), (0.72, (240, 225, 185)), (1, (225, 200, 150))])
    d = ImageDraw.Draw(img)
    for i in range(14):
        y = 980 + i * 26
        d.arc([-200, y - 40, W + 200, y + 40], 200, 340, fill=(220, 245, 250), width=3)
    for cx, cy, s in [(250, 300, 1.0), (760, 420, 0.7), (520, 200, 0.5)]:
        for dx, dy, r in [(0, 0, 70), (60, 15, 55), (-60, 20, 50), (25, -30, 50)]:
            d.ellipse([cx + dx * s - r * s, cy + dy * s - r * s, cx + dx * s + r * s, cy + dy * s + r * s], fill=(255, 255, 255))
    d.line([(880, 1900), (930, 1500), (900, 1150)], fill=(90, 60, 40), width=26, joint="curve")
    for ang in range(0, 360, 45):
        a = math.radians(ang)
        d.line([(900, 1150), (900 + 230 * math.cos(a), 1150 + 120 * math.sin(a) + 60)], fill=(40, 120, 60), width=22)
    return img


def city():
    img = vgrad([(0, (8, 10, 35)), (0.6, (30, 30, 80)), (1, (60, 40, 90))])
    d = ImageDraw.Draw(img)
    rnd = random.Random(3)
    for _ in range(220):
        x, y, r = rnd.randint(0, W), rnd.randint(0, 1000), rnd.choice([1, 1, 2, 3])
        d.ellipse([x, y, x + r, y + r], fill=(255, 255, 230))
    img = glow(img, (800, 380), 70, (230, 230, 255))
    d = ImageDraw.Draw(img)
    d.ellipse([735, 315, 865, 445], fill=(245, 245, 230))
    x = 0
    while x < W:
        w, h = rnd.randint(90, 170), rnd.randint(450, 1050)
        top = H - h
        d.rectangle([x, top, x + w, H], fill=(18, 18, 40))
        for wy in range(top + 30, H - 20, 46):
            for wx in range(x + 16, x + w - 24, 34):
                if rnd.random() < 0.45:
                    d.rectangle([wx, wy, wx + 16, wy + 22], fill=rnd.choice([(255, 210, 120), (255, 235, 170), (180, 220, 255)]))
        x += w + rnd.randint(4, 14)
    return img


def quote(text, sub, bg, fg, font="georgiai.ttf", size=96):
    img = vgrad(bg)
    d = ImageDraw.Draw(img)
    f = ImageFont.truetype(FONTS + font, size)
    fs = ImageFont.truetype(FONTS + "segoeui.ttf", 46)
    lines = text.split("\n")
    lh = size * 1.3
    y = H / 2 - lh * len(lines) / 2 - 40
    d.text((W / 2, y - 120), "\u201C", font=ImageFont.truetype(FONTS + "georgiab.ttf", 220), fill=fg, anchor="mm")
    for ln in lines:
        d.text((W / 2, y), ln, font=f, fill=fg, anchor="mm")
        y += lh
    d.line([(W / 2 - 60, y + 30), (W / 2 + 60, y + 30)], fill=fg, width=4)
    d.text((W / 2, y + 100), sub, font=fs, fill=fg, anchor="mm")
    return img


def bokeh():
    img = vgrad([(0, (20, 10, 40)), (1, (60, 20, 70))])
    rnd = random.Random(11)
    layer = Image.new("RGB", img.size)
    d = ImageDraw.Draw(layer)
    for _ in range(45):
        x, y, r = rnd.randint(-50, W + 50), rnd.randint(-50, H + 50), rnd.randint(40, 180)
        c = rnd.choice([(255, 120, 160), (255, 190, 90), (120, 170, 255), (180, 120, 255), (90, 230, 200)])
        d.ellipse([x - r, y - r, x + r, y + r], fill=tuple(int(v * 0.45) for v in c))
    return add(img, layer.filter(ImageFilter.GaussianBlur(14)))


def forest():
    img = vgrad([(0, (200, 225, 215)), (0.5, (150, 195, 175)), (1, (40, 80, 60))])
    d = ImageDraw.Draw(img)
    rnd = random.Random(5)
    for row, (base, col) in enumerate([(900, (110, 160, 135)), (1150, (70, 125, 100)), (1450, (40, 90, 65)), (1750, (20, 55, 40))]):
        x = -60
        while x < W + 60:
            h = rnd.randint(260, 420) + row * 60
            w = h * 0.45
            d.polygon([(x, base), (x + w / 2, base - h), (x + w, base)], fill=col)
            x += rnd.randint(50, 110)
        d.rectangle([0, base, W, H], fill=col)
    mist = Image.new("RGB", img.size)
    ImageDraw.Draw(mist).rectangle([0, 980, W, 1180], fill=(70, 80, 75))
    return add(img, mist.filter(ImageFilter.GaussianBlur(60)))


def dunes():
    img = vgrad([(0, (255, 200, 150)), (0.4, (255, 225, 190)), (1, (230, 140, 80))])
    d = ImageDraw.Draw(img)
    d.ellipse([140, 260, 340, 460], fill=(255, 245, 220))
    for i, (base, col) in enumerate([(1000, (235, 160, 100)), (1250, (215, 130, 75)), (1520, (190, 105, 60)), (1760, (160, 85, 50))]):
        pts = [(x, base + 120 * math.sin(x / 260 + i * 1.7)) for x in range(0, W + 20, 20)]
        d.polygon(pts + [(W, H), (0, H)], fill=col)
    return img


def aurora():
    img = vgrad([(0, (5, 10, 30)), (1, (15, 30, 60))])
    rnd = random.Random(9)
    d = ImageDraw.Draw(img)
    for _ in range(260):
        d.point((rnd.randint(0, W), rnd.randint(0, 1400)), fill=(255, 255, 255))
    layer = Image.new("RGB", img.size)
    ld = ImageDraw.Draw(layer)
    for band, col in [(500, (40, 230, 150)), (650, (120, 90, 230)), (800, (30, 200, 180))]:
        pts = [(x, band + 160 * math.sin(x / 210 + band)) for x in range(-40, W + 40, 10)]
        for k in range(0, 260, 12):
            ld.line([(x, y + k) for x, y in pts], fill=tuple(int(v * (1 - k / 260) * 0.5) for v in col), width=14)
    img = add(img, layer.filter(ImageFilter.GaussianBlur(18)))
    ImageDraw.Draw(img).polygon(ridge(1500, 120, 21), fill=(8, 12, 25))
    return img


def balloons():
    img = vgrad([(0, (120, 190, 240)), (1, (250, 220, 200))])
    d = ImageDraw.Draw(img)
    for cx, cy, s, col in [(300, 600, 1.0, (235, 80, 80)), (760, 420, 0.6, (250, 190, 60)), (680, 1050, 0.8, (70, 150, 230)), (220, 1300, 0.45, (150, 90, 220))]:
        r = 170 * s
        d.ellipse([cx - r, cy - r * 1.15, cx + r, cy + r * 0.9], fill=col)
        for k in (0.5, 0.0):
            d.arc([cx - r * k - 4, cy - r * 1.15, cx + r * k + 4, cy + r * 0.9], 0, 360,
                  fill=tuple(min(255, v + 40) for v in col), width=max(2, int(6 * s)))
        d.line([(cx - r * 0.5, cy + r * 0.85), (cx - r * 0.25, cy + r * 1.4)], fill=(80, 60, 40), width=3)
        d.line([(cx + r * 0.5, cy + r * 0.85), (cx + r * 0.25, cy + r * 1.4)], fill=(80, 60, 40), width=3)
        d.rectangle([cx - r * 0.25, cy + r * 1.4, cx + r * 0.25, cy + r * 1.7], fill=(140, 95, 55))
    return img


MAKERS = [
    sunset, beach, city,
    lambda: quote("Small steps\nevery day.", "Good morning", [(0, (255, 236, 210)), (1, (255, 200, 180))], (90, 50, 60)),
    bokeh, forest, dunes, aurora,
    lambda: quote("Weekend mode:\nON", "See you Monday", [(0, (200, 240, 230)), (1, (150, 215, 235))], (20, 70, 90), font="segoeuib.ttf", size=104),
    balloons,
]

if __name__ == "__main__":
    os.makedirs(OUT, exist_ok=True)
    random.seed(7)
    for make in MAKERS:
        name = secrets.token_hex(16).upper() + ".jpg"   # looks like a real status file name
        make().save(os.path.join(OUT, name), quality=92)
    print(len(MAKERS), "images written to", OUT)
