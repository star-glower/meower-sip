#!/usr/bin/env python3
"""Draws the app icon: a paw with two ringing arcs. Needs Pillow."""
from pathlib import Path

from PIL import Image, ImageDraw, ImageFilter

SIZE = 1024
S = 4  # supersampling
ROOT = Path(__file__).resolve().parent.parent
OUT = ROOT / "App/Resources/Assets.xcassets/AppIcon.appiconset/icon.png"
DESKTOP = ROOT / "desktop/icons"


def px(value):
    return int(round(value * S))


def background():
    top, bottom = (247, 160, 76), (214, 92, 40)
    image = Image.new("RGB", (SIZE * S, SIZE * S))
    draw = ImageDraw.Draw(image)
    for y in range(SIZE * S):
        t = y / (SIZE * S - 1)
        draw.line([(0, y), (SIZE * S, y)], fill=tuple(round(a + (b - a) * t) for a, b in zip(top, bottom)))
    return image


def bean(layer, cx, cy, rx, ry, angle, fill):
    shape = Image.new("L", layer.size, 0)
    ImageDraw.Draw(shape).ellipse([px(cx - rx), px(cy - ry), px(cx + rx), px(cy + ry)], fill=255)
    shape = shape.rotate(angle, center=(px(cx), px(cy)), resample=Image.BICUBIC)
    layer.paste(fill, (0, 0), shape)


def paw_mask():
    mask = Image.new("L", (SIZE * S, SIZE * S), 0)
    # Four toes.
    bean(mask, 262, 492, 72, 94, 26, 255)
    bean(mask, 396, 356, 78, 108, 9, 255)
    bean(mask, 576, 354, 78, 108, -9, 255)
    bean(mask, 708, 488, 72, 94, -26, 255)
    # Main pad: three overlapping rounds, then softened into one shape.
    pad = Image.new("L", mask.size, 0)
    bean(pad, 486, 668, 150, 128, 0, 255)
    bean(pad, 390, 726, 104, 96, 0, 255)
    bean(pad, 582, 726, 104, 96, 0, 255)
    pad = pad.filter(ImageFilter.GaussianBlur(px(16))).point(lambda v: 255 if v > 118 else 0)
    mask.paste(255, (0, 0), pad)
    return mask


def desktop_icons(icon):
    """Computers do not round the corners themselves. A Mac also wants room around the icon."""
    def rounded(size, margin, radius):
        inner = icon.resize((size - 2 * margin,) * 2, Image.LANCZOS)
        mask = Image.new("L", (inner.width * S, inner.height * S), 0)
        ImageDraw.Draw(mask).rounded_rectangle([0, 0, mask.width - 1, mask.height - 1], radius * S, fill=255)
        out = Image.new("RGBA", (size, size))
        out.paste(inner, (margin, margin), mask.resize(inner.size, Image.LANCZOS))
        return out

    DESKTOP.mkdir(parents=True, exist_ok=True)
    plain = rounded(1024, 32, 220)
    plain.resize((256, 256), Image.LANCZOS).save(DESKTOP / "meower.png", optimize=True)
    plain.save(DESKTOP / "meower.ico", sizes=[(n, n) for n in (16, 20, 24, 32, 40, 48, 64, 128, 256)])
    rounded(1024, 100, 185).save(DESKTOP / "meower.icns")


def main():
    image = background()
    image.paste((255, 247, 236), (0, 0), paw_mask())
    draw = ImageDraw.Draw(image)
    for radius in (150, 228):
        box = [px(706 - radius), px(318 - radius), px(706 + radius), px(318 + radius)]
        draw.arc(box, start=282, end=352, fill=(255, 247, 236), width=px(34))
    OUT.parent.mkdir(parents=True, exist_ok=True)
    icon = image.resize((SIZE, SIZE), Image.LANCZOS)
    icon.save(OUT)
    desktop_icons(icon)
    print(OUT, DESKTOP)


if __name__ == "__main__":
    main()
