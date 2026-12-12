"""Draws the demo channel logos and title-card posters for the screenshot provider (pip install pillow).
   python3 make-assets.py <outDir>"""
import colorsys, json, os, sys
from PIL import Image, ImageDraw, ImageFont

here = os.path.dirname(os.path.abspath(__file__))
out = sys.argv[1] if len(sys.argv) > 1 else os.path.join(here, 'out')
data = json.load(open(os.path.join(here, 'demo-data.json')))
BOLD = '/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf'
SERIF = '/usr/share/fonts/truetype/dejavu/DejaVuSerif-Bold.ttf'


def rgb(h, s, l):
    r, g, b = colorsys.hls_to_rgb(h % 1, l, s)
    return int(r * 255), int(g * 255), int(b * 255)


def gradient(w, h, top, bottom):
    im = Image.new('RGB', (w, h))
    d = ImageDraw.Draw(im)
    for y in range(h):
        t = y / (h - 1)
        d.line([(0, y), (w, y)], fill=tuple(int(top[i] + (bottom[i] - top[i]) * t) for i in range(3)))
    return im


def wrap(d, text, font, width):
    lines, cur = [], ''
    for word in text.split():
        test = (cur + ' ' + word).strip()
        if d.textlength(test, font=font) <= width: cur = test
        else: lines.append(cur); cur = word
    lines.append(cur)
    return [l for l in lines if l]


def logo(i, name):
    w, h = 240, 150
    hue = (i * 0.137) % 1
    im = Image.new('RGBA', (w, h), (0, 0, 0, 0))
    d = ImageDraw.Draw(im)
    d.rounded_rectangle([4, 4, w - 5, h - 5], 26, fill=rgb(hue, 0.55, 0.42), outline=(232, 190, 120), width=6)
    initials = ''.join(p[0] for p in name.replace('&', '').split() if p[0].isalnum())[:3].upper()
    f = ImageFont.truetype(BOLD, 64 if len(initials) < 3 else 54)
    tw = d.textlength(initials, font=f)
    d.text(((w - tw) / 2, h / 2 - 38), initials, font=f, fill=(255, 245, 225))
    im.save(os.path.join(out, 'logo', f'{i}.png'))


def poster(key, i, title, year, sub):
    w, h = 400, 600
    hue = (0.58 + i * 0.173) % 1
    im = gradient(w, h, rgb(hue, 0.55, 0.38), rgb(hue + 0.08, 0.6, 0.08))
    d = ImageDraw.Draw(im)
    # A simple sun / moon and horizon so each card reads as art, not a real poster.
    cx, cy, r = w * (0.3 + (i % 3) * 0.2), h * 0.36, 70 + (i % 4) * 12
    d.ellipse([cx - r, cy - r, cx + r, cy + r], fill=rgb(hue + 0.5, 0.7, 0.62))
    pts = [(0, h * 0.62)]
    for k in range(1, 9):
        pts.append((w * k / 8, h * (0.55 + ((k * (i + 3)) % 5) * 0.025)))
    pts += [(w, h), (0, h)]
    d.polygon(pts, fill=rgb(hue + 0.05, 0.5, 0.05))
    d.rectangle([10, 10, w - 11, h - 11], outline=(214, 170, 100), width=4)
    f = ImageFont.truetype(SERIF, 40)
    lines = wrap(d, title.upper(), f, w - 60)
    y = h - 70 - len(lines) * 48
    for line in lines:
        tw = d.textlength(line, font=f)
        d.text(((w - tw) / 2, y), line, font=f, fill=(255, 236, 200), stroke_width=2, stroke_fill=(20, 12, 6))
        y += 48
    fs = ImageFont.truetype(BOLD, 22)
    s = f'{sub} · {year}'
    d.text(((w - d.textlength(s, font=fs)) / 2, h - 52), s, font=fs, fill=(230, 210, 170))
    im.save(os.path.join(out, 'poster', f'{key}.png'))


for sub in ('logo', 'poster', 'media'):
    os.makedirs(os.path.join(out, sub), exist_ok=True)
for i, c in enumerate(data['channels']):
    logo(i, c['name'])
for i, m in enumerate(data['movies']):
    poster(f'm{i}', i, m['title'], m['year'], m['cat'])
for i, s in enumerate(data['series']):
    poster(f's{i}', i + 7, s['title'], s['year'], 'Series')
print('assets in', out)
