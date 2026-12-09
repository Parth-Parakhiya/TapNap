"""Compose Play Store screenshots: a caption over a phone screen on Gestura's light background.

Play wants phone screenshots at 16:9 or 9:16, so each raw emulator capture (1080x2400) is
framed on a 1080x1920 card. The status bar is cropped off; the phone runs off the bottom.

Usage (from the repo root):
    python tools/store_screenshots.py <dir with raw captures> store/screenshots
Raw captures are expected as welcome.png, home.png, home2.png, panel.png, edge.png, privacy.png.
"""
import os
import sys

from PIL import Image, ImageDraw, ImageFilter, ImageFont

FONTS = "C:/Windows/Fonts"
W, H = 1080, 1920
SHOTS = [
    ("welcome", "1-double-tap", "Double-tap to lock\nyour phone"),
    ("home", "2-home", "All your gestures\nin one place"),
    ("home2", "3-motion", "Chop, twist, back tap\nand more"),
    ("panel", "4-shortcuts-panel", "Your shortcuts,\none swipe away"),
    ("edge", "5-edge", "Swipe in from the edge\nfor back, home and more"),
    ("privacy", "6-privacy", "Private by design.\nNo internet access."),
]
STATUS_BAR_PX = 130
PHONE_W, PHONE_TOP, BEZEL, RADIUS = 860, 440, 22, 76


def background():
    img = Image.new("RGB", (W, H))
    px = img.load()
    a, b = (255, 255, 255), (232, 234, 253)
    for y in range(H):
        for x in range(W):
            t = min(1.0, max(0.0, (x / W) * 0.45 + (y / H) * 0.55))
            px[x, y] = tuple(int(a[i] + (b[i] - a[i]) * t) for i in range(3))
    return img.convert("RGBA")


def compose(raw_path, caption, bg):
    img = bg.copy()
    d = ImageDraw.Draw(img)
    font = ImageFont.truetype(os.path.join(FONTS, "segoeuib.ttf"), 76)
    d.multiline_text((W // 2, 150), caption, font=font, fill=(31, 33, 64), anchor="ma", align="center", spacing=14)

    shot = Image.open(raw_path).convert("RGBA")
    shot = shot.crop((0, STATUS_BAR_PX, shot.width, shot.height))
    sw = PHONE_W - 2 * BEZEL
    shot = shot.resize((sw, round(shot.height * sw / shot.width)), Image.LANCZOS)
    x0 = (W - PHONE_W) // 2
    ph = shot.height + 2 * BEZEL

    shadow = Image.new("RGBA", img.size, (0, 0, 0, 0))
    ImageDraw.Draw(shadow).rounded_rectangle([x0, PHONE_TOP + 18, x0 + PHONE_W, PHONE_TOP + 18 + ph],
                                             radius=RADIUS, fill=(40, 44, 110, 80))
    img.alpha_composite(shadow.filter(ImageFilter.GaussianBlur(30)))
    body = Image.new("RGBA", img.size, (0, 0, 0, 0))
    ImageDraw.Draw(body).rounded_rectangle([x0, PHONE_TOP, x0 + PHONE_W, PHONE_TOP + ph],
                                           radius=RADIUS, fill=(30, 32, 52, 255))
    img.alpha_composite(body)
    mask = Image.new("L", shot.size, 0)
    ImageDraw.Draw(mask).rounded_rectangle([0, 0, shot.width - 1, shot.height - 1], radius=RADIUS - BEZEL, fill=255)
    img.paste(shot, (x0 + BEZEL, PHONE_TOP + BEZEL), mask)
    return img.convert("RGB")


if __name__ == "__main__":
    raw_dir, out_dir = sys.argv[1], sys.argv[2]
    os.makedirs(out_dir, exist_ok=True)
    bg = background()
    for raw, name, caption in SHOTS:
        compose(os.path.join(raw_dir, raw + ".png"), caption, bg).save(os.path.join(out_dir, name + ".png"))
        print("wrote", name)
