"""Generate Gestura's icons (launcher layers, themed icon, status-bar icon, store icon) and the
Play Store feature graphic from one geometry.

Design: a hand tapping with its index finger, with a double ripple above the fingertip
(a double-tap), drawn as flat overlapping shapes on white.

Usage (from the repo root): python tools/make_icon.py . preview.png
"""
import math
import os
import sys

from PIL import Image, ImageDraw, ImageFilter

INDIGO, TEAL, CORAL, AMBER = "#FF4F5BEA", "#FF16B096", "#FFFF6358", "#FFFFBE28"
SHADE = "#1F000000"

# ---- geometry in local units; fitted into the icon below ------------------------------
TIP = (0.0, 0.0)                      # where the finger touches
FINGER = ((0.0, 0.0), (0.0, 30.0), 6.2)
KNUCKLES = [((11.6, 15.0), (11.6, 31.0), 5.3),
            ((21.9, 18.5), (21.9, 32.0), 5.0),
            ((31.2, 23.0), (31.2, 33.5), 4.6)]
PALM = (-6.2, 26.0, 35.8, 55.0, 12.5)  # x0, y0, x1, y1, corner radius
THUMB = ((-2.5, 41.5), (-12.5, 32.0), 5.3)
RIPPLES = [(10.5, 3.8, CORAL, 210, 330), (18.5, 3.8, AMBER, 216, 324)]  # radius, width, colour, from, to (deg)
RIPPLE_CENTRE = (0.0, -2.5)

GLYPH_HEIGHT = 53.0                   # fitted height on the 108 grid (visible circle is 72)


def bbox_local():
    xs, ys = [], []
    def add(x, y, r=0.0):
        xs.extend([x - r, x + r]); ys.extend([y - r, y + r])
    for p0, p1, r in [FINGER, THUMB] + KNUCKLES:
        add(*p0, r); add(*p1, r)
    x0, y0, x1, y1, _ = PALM
    add(x0, y0); add(x1, y1)
    for rad, w, _, a0, a1 in RIPPLES:
        for a in range(a0, a1 + 1):
            add(RIPPLE_CENTRE[0] + rad * math.cos(math.radians(a)),
                RIPPLE_CENTRE[1] + rad * math.sin(math.radians(a)), w / 2)
    return min(xs), min(ys), max(xs), max(ys)


_bx0, _by0, _bx1, _by1 = bbox_local()
S = GLYPH_HEIGHT / (_by1 - _by0)
TX = 54.0 - (_bx0 + _bx1) / 2 * S
TY = 54.0 - (_by0 + _by1) / 2 * S


def T(p, scale=S, tx=TX, ty=TY):
    return (p[0] * scale + tx, p[1] * scale + ty)


def f(v):
    s = f"{v:.2f}".rstrip("0").rstrip(".")
    return "0" if s in ("-0", "") else s


# ---- shapes: each yields an SVG path (clockwise on screen) and a polygon for rendering ----
def capsule(p0, p1, r, tf=T, scale=S):
    a, b, r = tf(p0), tf(p1), r * scale
    dx, dy = b[0] - a[0], b[1] - a[1]
    n = math.hypot(dx, dy)
    dx, dy = dx / n, dy / n
    for nx, ny in ((-dy, dx), (dy, -dx)):
        poly = []
        def arc_pts(c, start_ang, sweep_sign):
            return [(c[0] + r * math.cos(start_ang + sweep_sign * math.pi * i / 24),
                     c[1] + r * math.sin(start_ang + sweep_sign * math.pi * i / 24)) for i in range(25)]
        s0 = (a[0] + nx * r, a[1] + ny * r)
        s1 = (b[0] + nx * r, b[1] + ny * r)
        e1 = (b[0] - nx * r, b[1] - ny * r)
        e0 = (a[0] - nx * r, a[1] - ny * r)
        ang1 = math.atan2(ny, nx)
        for sign in (1, -1):
            around_b = arc_pts(b, ang1, sign)
            mid = around_b[12]
            if (mid[0] - b[0]) * dx + (mid[1] - b[1]) * dy > 0:  # bulges forward, past b
                break
        around_a = [(a[0] + r * math.cos(ang1 + math.pi + sign * math.pi * i / 24),
                     a[1] + r * math.sin(ang1 + math.pi + sign * math.pi * i / 24)) for i in range(25)]
        poly = [s0] + around_b + around_a
        area = sum(x0 * y1 - x1 * y0 for (x0, y0), (x1, y1) in zip(poly, poly[1:] + poly[:1]))
        if area > 0:  # clockwise on screen
            sweep = 1 if sign > 0 else 0
            d = (f"M{f(s0[0])},{f(s0[1])} L{f(s1[0])},{f(s1[1])} A{f(r)},{f(r)} 0 0,{sweep} {f(e1[0])},{f(e1[1])} "
                 f"L{f(e0[0])},{f(e0[1])} A{f(r)},{f(r)} 0 0,{sweep} {f(s0[0])},{f(s0[1])} Z")
            return d, poly
    raise AssertionError("no clockwise winding")


def rrect(x0, y0, x1, y1, r, tf=T, scale=S):
    (x0, y0), (x1, y1), r = tf((x0, y0)), tf((x1, y1)), r * scale
    d = (f"M{f(x0 + r)},{f(y0)} L{f(x1 - r)},{f(y0)} A{f(r)},{f(r)} 0 0,1 {f(x1)},{f(y0 + r)} "
         f"L{f(x1)},{f(y1 - r)} A{f(r)},{f(r)} 0 0,1 {f(x1 - r)},{f(y1)} L{f(x0 + r)},{f(y1)} "
         f"A{f(r)},{f(r)} 0 0,1 {f(x0)},{f(y1 - r)} L{f(x0)},{f(y0 + r)} A{f(r)},{f(r)} 0 0,1 {f(x0 + r)},{f(y0)} Z")
    poly = []
    for cx, cy, a0 in ((x1 - r, y0 + r, -90), (x1 - r, y1 - r, 0), (x0 + r, y1 - r, 90), (x0 + r, y0 + r, 180)):
        poly += [(cx + r * math.cos(math.radians(a0 + 90 * i / 16)), cy + r * math.sin(math.radians(a0 + 90 * i / 16)))
                 for i in range(17)]
    return d, poly


def ripple(rad, w, a0, a1, tf=T, scale=S):
    c = tf(RIPPLE_CENTRE)
    r = rad * scale
    p = lambda a: (c[0] + r * math.cos(math.radians(a)), c[1] + r * math.sin(math.radians(a)))
    (sx, sy), (ex, ey) = p(a0), p(a1)
    large = 1 if (a1 - a0) > 180 else 0
    d = f"M{f(sx)},{f(sy)} A{f(r)},{f(r)} 0 {large},1 {f(ex)},{f(ey)}"
    pts = [p(a0 + (a1 - a0) * i / 120) for i in range(121)]
    return d, pts, w * scale


def hand_shapes(tf=T, scale=S):
    body = [rrect(*PALM, tf=tf, scale=scale)] + [capsule(*k, tf=tf, scale=scale) for k in KNUCKLES] + \
           [capsule(*THUMB, tf=tf, scale=scale)]
    finger = capsule(*FINGER, tf=tf, scale=scale)
    p0, p1, r = FINGER
    shade = capsule((p0[0] + 0.7, p0[1] + 0.9), (p1[0] + 0.7, p1[1] + 0.9), r + 0.5, tf=tf, scale=scale)
    return body, finger, shade


# ---- XML -------------------------------------------------------------------------------
HEADER = ('<?xml version="1.0" encoding="utf-8"?>\n{comment}\n'
          '<vector xmlns:android="http://schemas.android.com/apk/res/android"\n'
          '    android:width="{s}dp" android:height="{s}dp"\n'
          '    android:viewportWidth="{s}" android:viewportHeight="{s}">\n')


def fill_xml(color, d, indent="    "):
    return f'{indent}<path android:fillColor="{color}"\n{indent}    android:pathData="{d}" />\n'


def stroke_xml(color, d, width, indent="    "):
    return (f'{indent}<path android:strokeColor="{color}" android:strokeWidth="{f(width)}"\n'
            f'{indent}    android:strokeLineCap="round"\n'
            f'{indent}    android:pathData="{d}" />\n')


def foreground():
    body, finger, shade = hand_shapes()
    out = HEADER.format(s=108, comment="<!-- A hand tapping, with a double ripple above the fingertip.\n"
                                       "     Generated by tools/make_icon.py; edit the geometry there. -->")
    out += fill_xml(TEAL, " ".join(d for d, _ in body))
    clip = " ".join(d for d, _ in body)
    out += f'    <group>\n        <clip-path android:pathData="{clip}" />\n'
    out += fill_xml(SHADE, shade[0], indent="        ") + "    </group>\n"
    out += fill_xml(INDIGO, finger[0])
    for rad, w, col, a0, a1 in RIPPLES:
        d, _, sw = ripple(rad, w, a0, a1)
        out += stroke_xml(col, d, sw)
    return out + "</vector>\n"


def monochrome():
    body, finger, _ = hand_shapes()
    out = HEADER.format(s=108, comment="<!-- Themed-icon version: one colour, Android tints it. -->")
    out += fill_xml("#FF000000", " ".join(d for d, _ in body + [finger]))
    for rad, w, _, a0, a1 in RIPPLES:
        d, _, sw = ripple(rad, w, a0, a1)
        out += stroke_xml("#FF000000", d, sw)
    return out + "</vector>\n"


def background():
    return ('<?xml version="1.0" encoding="utf-8"?>\n<!-- Plain white, like the system apps. -->\n'
            '<vector xmlns:android="http://schemas.android.com/apk/res/android"\n'
            '    android:width="108dp" android:height="108dp"\n'
            '    android:viewportWidth="108" android:viewportHeight="108">\n'
            '    <path android:fillColor="#FFFFFFFF" android:pathData="M0,0h108v108h-108z" />\n</vector>\n')


def status():
    # 24dp white silhouette: same glyph fitted to a 22-unit height.
    s = 21.0 / (_by1 - _by0)
    tx = 12.0 - (_bx0 + _bx1) / 2 * s
    ty = 12.0 - (_by0 + _by1) / 2 * s
    tf = lambda p, scale=s: (p[0] * s + tx, p[1] * s + ty)
    body, finger, _ = hand_shapes(tf=tf, scale=s)
    out = HEADER.format(s=24, comment="<!-- Status-bar icon: the tapping hand from the app icon. -->")
    out += fill_xml("#FFFFFFFF", " ".join(d for d, _ in body + [finger]))
    c = tf(RIPPLE_CENTRE)
    for rad, w, _, a0, a1 in RIPPLES:
        r = rad * s
        p = lambda a: (c[0] + r * math.cos(math.radians(a)), c[1] + r * math.sin(math.radians(a)))
        (sx, sy), (ex, ey) = p(a0), p(a1)
        out += stroke_xml("#FFFFFFFF", f"M{f(sx)},{f(sy)} A{f(r)},{f(r)} 0 0,1 {f(ex)},{f(ey)}", max(w * s, 1.5))
    return out + "</vector>\n"


# ---- raster preview / store icon -------------------------------------------------------
def rgba(argb):
    v = argb.lstrip("#")
    return (int(v[2:4], 16), int(v[4:6], 16), int(v[6:8], 16), int(v[0:2], 16))


def render(size, circle):
    SS = 4
    N = size * SS
    sc = N / 72.0
    P = lambda p: ((p[0] - 18) * sc, (p[1] - 18) * sc)
    img = Image.new("RGBA", (N, N), (255, 255, 255, 255))
    body, finger, shade = hand_shapes()

    def poly_layer(polys, col):
        l = Image.new("RGBA", (N, N), (0, 0, 0, 0))
        d = ImageDraw.Draw(l)
        for poly in polys:
            d.polygon([P(p) for p in poly], fill=col[:3] + (255,))
        if col[3] < 255:
            l.putalpha(l.getchannel("A").point(lambda v: v * col[3] // 255))
        return l

    body_layer = poly_layer([p for _, p in body], rgba(TEAL))
    img.alpha_composite(body_layer)
    sh = poly_layer([shade[1]], rgba(SHADE))
    sh.putalpha(Image.composite(sh.getchannel("A"), Image.new("L", (N, N), 0), body_layer.getchannel("A")))
    img.alpha_composite(sh)
    img.alpha_composite(poly_layer([finger[1]], rgba(INDIGO)))
    for rad, w, col, a0, a1 in RIPPLES:
        _, pts, sw = ripple(rad, w, a0, a1)
        l = Image.new("RGBA", (N, N), (0, 0, 0, 0))
        d = ImageDraw.Draw(l)
        rr = sw / 2 * sc
        for p in pts:
            x, y = P(p)
            d.ellipse([x - rr, y - rr, x + rr, y + rr], fill=rgba(col))
        img.alpha_composite(l)
    if circle:
        m = Image.new("L", (N, N), 0)
        ImageDraw.Draw(m).ellipse([0, 0, N - 1, N - 1], fill=255)
        o = Image.new("RGBA", (N, N), (0, 0, 0, 0))
        o.paste(img, (0, 0), m)
        img = o
    return img.resize((size, size), Image.LANCZOS)


FONTS = "C:/Windows/Fonts"  # Segoe UI, as in the original banner
TITLE, TAGLINE = "Gestura", ["Double-tap to lock, and more", "gestures from other phones"]


def feature_graphic(path):
    """Play Store feature graphic (1024x500): the icon on a soft light background, name and tagline."""
    from PIL import ImageFont
    W_, H_, SS = 1024, 500, 2
    w, h = W_ * SS, H_ * SS
    # soft diagonal wash: white to a pale indigo
    bg = Image.new("RGB", (w, h))
    px = bg.load()
    a, b = (255, 255, 255), (232, 234, 253)
    for y in range(h):
        for x in range(0, w):
            t = min(1.0, max(0.0, (x / w) * 0.55 + (y / h) * 0.45))
            px[x, y] = tuple(int(a[i] + (b[i] - a[i]) * t) for i in range(3))
    img = bg.convert("RGBA")
    # faint double ripple behind the icon, echoing the glyph
    cx, cy, d = 205 * SS, 250 * SS, ImageDraw.Draw(img)
    for r, alpha in ((250, 26), (330, 16)):
        ring = Image.new("RGBA", (w, h), (0, 0, 0, 0))
        ImageDraw.Draw(ring).ellipse([cx - r * SS, cy - r * SS, cx + r * SS, cy + r * SS],
                                     outline=(79, 91, 234, alpha), width=10 * SS)
        img.alpha_composite(ring)
    icon_px = 300 * SS
    icon = render(icon_px // SS, True).resize((icon_px, icon_px), Image.LANCZOS)
    shadow = Image.new("RGBA", (w, h), (0, 0, 0, 0))
    ImageDraw.Draw(shadow).ellipse([cx - icon_px // 2, cy - icon_px // 2 + 10 * SS,
                                    cx + icon_px // 2, cy + icon_px // 2 + 10 * SS], fill=(40, 44, 110, 70))
    img.alpha_composite(shadow.filter(ImageFilter.GaussianBlur(18 * SS)))
    img.alpha_composite(icon, (cx - icon_px // 2, cy - icon_px // 2))
    d = ImageDraw.Draw(img)
    title = ImageFont.truetype(os.path.join(FONTS, "segoeuib.ttf"), 112 * SS)
    tag = ImageFont.truetype(os.path.join(FONTS, "segoeui.ttf"), 38 * SS)
    x = 405 * SS
    d.text((x, 148 * SS), TITLE, font=title, fill=(31, 33, 64))
    for i, line in enumerate(TAGLINE):
        d.text((x, (300 + i * 54) * SS), line, font=tag, fill=(84, 88, 122))
    img.convert("RGB").resize((W_, H_), Image.LANCZOS).save(path)


if __name__ == "__main__":
    repo, preview = sys.argv[1], sys.argv[2]
    d = os.path.join(repo, "app", "src", "main", "res", "drawable")
    for name, body in [("ic_launcher_foreground", foreground()), ("ic_launcher_background", background()),
                       ("ic_launcher_monochrome", monochrome()), ("ic_stat_gestura", status())]:
        with open(os.path.join(d, name + ".xml"), "w", encoding="utf-8", newline="\n") as fh:
            fh.write(body)
    render(512, False).convert("RGB").save(os.path.join(repo, "store", "icon-512.png"))
    feature_graphic(os.path.join(repo, "store", "feature-graphic-1024x500.png"))
    sheet = Image.new("RGBA", (760, 340), (32, 33, 36, 255))
    ImageDraw.Draw(sheet).rectangle([380, 0, 760, 340], fill=(236, 239, 244, 255))
    sheet.alpha_composite(render(300, True), (40, 20))
    for y in (40, 190):
        sheet.alpha_composite(render(120, True), (430, y))
        sheet.alpha_composite(render(64, True), (590, y + 28))
    sheet.save(preview)
    print("ok", f"scale={S:.3f}")
