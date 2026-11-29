# Draws WygOTA's Google Play graphics in the same style as its app icon (broadcast tower with signal
# arcs on a navy-to-teal gradient): 512x512 icon, 1024x500 feature graphic, 1280x720 Android TV banner.
# Run: python3 play/wygota/make_graphics.py play/wygota/graphics
import os, sys
from PIL import Image, ImageDraw, ImageFont

OUT = sys.argv[1] if len(sys.argv) > 1 else "play/wygota/graphics"
BOLD = "/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf"
BOOK = "/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf"
NAVY, TEAL, GOLD, WHITE = (12, 24, 52), (16, 92, 110), (242, 186, 72), (245, 248, 252)


def gradient(w, h):
    top = Image.new("RGB", (w, h), NAVY)
    mask = Image.new("L", (w, h)); px = mask.load()
    for y in range(h):
        for x in range(w):
            px[x, y] = int(255 * (x + y) / (w + h - 2))  # diagonal: navy top-left, teal bottom-right
    return Image.composite(Image.new("RGB", (w, h), TEAL), top, mask).convert("RGBA")


def tower(d, cx, top, bottom, s):
    lw = max(1, int(s))
    half = (bottom - top) * 0.30
    d.line([(cx, top), (cx - half, bottom)], fill=WHITE, width=lw)
    d.line([(cx, top), (cx + half, bottom)], fill=WHITE, width=lw)
    for k in (0.35, 0.62, 0.86):
        y = top + (bottom - top) * k; w = half * k
        d.line([(cx - w, y), (cx + w, y)], fill=WHITE, width=max(1, lw * 2 // 3))
    r = s * 1.6
    d.ellipse([cx - r, top - r, cx + r, top + r], fill=GOLD)
    for rad in (s * 5, s * 8.5, s * 12):
        box = [cx - rad, top - rad, cx + rad, top + rad]
        d.arc(box, 200, 250, fill=GOLD, width=lw)
        d.arc(box, 290, 340, fill=GOLD, width=lw)


def icon(n):
    im = gradient(n, n); d = ImageDraw.Draw(im)
    tower(d, n / 2, n * 0.40, n * 0.74, n / 44.0)
    d.text((n / 2, n * 0.84), "OTA", font=ImageFont.truetype(BOLD, int(n * 0.13)), fill=GOLD, anchor="mm")
    return im.convert("RGB")  # Play wants a square 32-bit PNG; it rounds the corners itself


def wide(w, h, tag):
    im = gradient(w, h); d = ImageDraw.Draw(im)
    tower(d, w * 0.22, h * 0.26, h * 0.80, h / 60.0)
    x = w * 0.40
    d.text((x, h * 0.40), "WygOTA", font=ImageFont.truetype(BOLD, int(h * 0.20)), fill=WHITE, anchor="lm")
    d.text((x + h * 0.01, h * 0.58), "ANTENNA TV", font=ImageFont.truetype(BOLD, int(h * 0.075)), fill=GOLD, anchor="lm")
    d.text((x + h * 0.01, h * 0.70), tag, font=ImageFont.truetype(BOOK, int(h * 0.05)), fill=WHITE, anchor="lm")
    return im.convert("RGB")


os.makedirs(OUT, exist_ok=True)
icon(512).save(os.path.join(OUT, "icon-512.png"))
wide(1024, 500, "Free over-the-air TV with a TV guide").save(os.path.join(OUT, "feature-graphic-1024x500.png"))
wide(1280, 720, "HDHomeRun and Tablo tuners").save(os.path.join(OUT, "tv-banner-1280x720.png"))
print("wrote", sorted(os.listdir(OUT)))
