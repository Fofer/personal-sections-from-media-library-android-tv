# Bookshelf icon: six book spines in the reference's muted colors on a shelf, navy background.
from PIL import Image, ImageDraw, ImageFont
import math, os, sys
RES, OUT = sys.argv[1], sys.argv[2]
NAVY = (14, 22, 33); NAVY2 = (30, 58, 95)
SHELF = (138, 122, 102); SHELF_EDGE = (104, 91, 76)
C = {"yel": (0xE2, 0xD4, 0x7A), "grn": (0xA3, 0xBE, 0x6E), "teal": (0x76, 0xB5, 0xC1),
     "mauve": (0xB5, 0x84, 0x9F), "coral": (0xCF, 0x6F, 0x5E), "peri": (0x7A, 0x8F, 0xC4)}
dark = lambda c, f=0.72: tuple(int(v * f) for v in c)
light = lambda c, f=0.35: tuple(int(v + (255 - v) * f) for v in c)

FLOOR = 70.0
# x, width, height, color, bands(list of (offset from top, thickness))
UP = [(0.0, 8.0, 36.0, "yel", [(4, 2), (28, 2)]),
      (9.0, 10.0, 30.0, "grn", []),
      (20.0, 7.0, 40.0, "teal", [(5, 1.6), (9, 1.6)]),
      (28.0, 9.0, 33.0, "mauve", [(26, 2.4)]),
      (38.0, 8.0, 37.0, "coral", [(5, 2), (30, 2)])]
LEAN_W, LEAN_H, LEAN_DEG = 8.0, 31.0, 13.0

def rot(pts, px, py, deg):
    a = math.radians(-deg)  # negative: top tips to the left
    return [(px + (x - px) * math.cos(a) - (y - py) * math.sin(a),
             py + (x - px) * math.sin(a) + (y - py) * math.cos(a)) for x, y in pts]

def rect(x, y, w, h):
    return [(x, y), (x + w, y), (x + w, y + h), (x, y + h)]

def polys():
    out = []
    for x, w, h, col, bands in UP:
        top = FLOOR - h
        out.append((rect(x, top, w, h), C[col]))
        out.append((rect(x + w - 1.6, top, 1.6, h), dark(C[col], 0.86)))      # soft right edge
        for off, t in bands:
            out.append((rect(x, top + off, w, t), dark(C[col])))
        out.append((rect(x + 2.2, top + h * 0.42, w - 4.4, 3.2), light(C[col])))  # title label
    # leaning book rests its top-left corner on the coral book's right side
    cx = UP[-1][0] + UP[-1][1]
    s = math.sin(math.radians(LEAN_DEG))
    bx = cx + LEAN_H * s + 0.2
    base = rect(bx, FLOOR - LEAN_H, LEAN_W, LEAN_H)
    out.append((rot(base, bx, FLOOR, LEAN_DEG), C["peri"]))
    out.append((rot(rect(bx + LEAN_W - 1.6, FLOOR - LEAN_H, 1.6, LEAN_H), bx, FLOOR, LEAN_DEG), dark(C["peri"], 0.86)))
    for off in (4, 24):
        out.append((rot(rect(bx, FLOOR - LEAN_H + off, LEAN_W, 2), bx, FLOOR, LEAN_DEG), dark(C["peri"])))
    right = max(p[0] for poly, _ in out for p in poly)
    # shelf plank
    out.append((rect(-3, FLOOR, right + 6, 3.2), SHELF))
    out.append((rect(-3, FLOOR + 3.2, right + 6, 1.4), SHELF_EDGE))
    return out

def fitted(cx, cy, maxw, maxh):
    ps = polys()
    xs = [p[0] for q, _ in ps for p in q]; ys = [p[1] for q, _ in ps for p in q]
    w, h = max(xs) - min(xs), max(ys) - min(ys)
    k = min(maxw / w, maxh / h)
    ox = cx - (min(xs) + w / 2) * k; oy = cy - (min(ys) + h / 2) * k
    return [([(ox + x * k, oy + y * k) for x, y in q], c) for q, c in ps]

ICON = fitted(54, 54, 52, 40)   # 108-unit adaptive grid, stays inside the 66-unit safe circle

def draw(img, shapes, scale, ox=0, oy=0):
    d = ImageDraw.Draw(img)
    for q, c in shapes:
        d.polygon([(ox + x * scale, oy + y * scale) for x, y in q], fill=c)

def bg(w, h):
    img = Image.new("RGB", (w, h), NAVY); d = ImageDraw.Draw(img)
    for yy in range(h):
        t = yy / max(1, h - 1)
        d.line([(0, yy), (w, yy)], fill=tuple(int(NAVY2[i] * (1 - t) + NAVY[i] * t) for i in range(3)))
    return img

SS = 4
for folder, px in [("mipmap-mdpi", 48), ("mipmap-hdpi", 72), ("mipmap-xhdpi", 96), ("mipmap-xxhdpi", 144), ("mipmap-xxxhdpi", 192)]:
    big = px * SS; img = bg(big, big); sc = big / 72.0
    draw(img, ICON, sc, -18 * sc, -18 * sc)
    img.resize((px, px), Image.LANCZOS).save(os.path.join(RES, folder, "ic_launcher.png"))

# Banner 640x360 (320x180 dp at xhdpi)
W, H = 640 * SS, 360 * SS
img = bg(W, H)
draw(img, fitted(W * 0.25, H * 0.53, W * 0.38, H * 0.56), 1.0)
d = ImageDraw.Draw(img)
bold = ImageFont.truetype("/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf", 52 * SS)
reg = ImageFont.truetype("/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf", 28 * SS)
tx = int(W * 0.485); ty = int(H * 0.27)
d.text((tx, ty), "Personal", font=bold, fill=(255, 255, 255))
d.text((tx, ty + 62 * SS), "Sections", font=bold, fill=C["yel"])
d.text((tx, ty + 134 * SS), "from Media Library", font=reg, fill=(205, 212, 218))
b = img.resize((640, 360), Image.LANCZOS)
b.save(os.path.join(RES, "drawable-xhdpi", "banner.png")); b.save(os.path.join(OUT, "banner-preview.png"))

# Launcher preview: full 108 grid, circle mask
big = 432 * SS; img = bg(big, big); draw(img, ICON, big / 108.0)
mask = Image.new("L", (big, big), 0)
ImageDraw.Draw(mask).ellipse((big * 18 / 108, big * 18 / 108, big * 90 / 108, big * 90 / 108), fill=255)
img = img.crop((int(big * 18 / 108), int(big * 18 / 108), int(big * 90 / 108), int(big * 90 / 108)))
mask = mask.crop((int(big * 18 / 108), int(big * 18 / 108), int(big * 90 / 108), int(big * 90 / 108)))
out = Image.new("RGBA", img.size, (0, 0, 0, 0)); out.paste(img, (0, 0), mask)
out.resize((288, 288), Image.LANCZOS).save(os.path.join(OUT, "icon-preview.png"))

# Vector foreground for the adaptive icon
hexc = lambda c: "#%02X%02X%02X" % c
paths = "\n".join('    <path android:fillColor="%s" android:pathData="M%s Z"/>' % (
    hexc(c), " L".join("%.2f,%.2f" % p for p in q)) for q, c in ICON)
open(os.path.join(RES, "drawable", "ic_launcher_foreground.xml"), "w").write(
    '<?xml version="1.0" encoding="utf-8"?>\n<!-- Bookshelf: six book spines on a shelf. Generated by tools/make_icon.py -->\n'
    '<vector xmlns:android="http://schemas.android.com/apk/res/android"\n    android:width="108dp" android:height="108dp"\n'
    '    android:viewportWidth="108" android:viewportHeight="108">\n' + paths + "\n</vector>\n")
