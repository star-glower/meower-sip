#!/usr/bin/env python3
"""Draws the app icon: a paw with two ringing arcs. Needs Pillow."""
from pathlib import Path

from PIL import Image, ImageDraw, ImageFilter

SIZE = 1024
S = 4  # supersampling
OUT = Path(__file__).resolve().parent.parent / "App/Resources/Assets.xcassets/AppIcon.appiconset/icon.png"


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


def main():
    image = background()
    image.paste((255, 247, 236), (0, 0), paw_mask())
    draw = ImageDraw.Draw(image)
    for radius in (150, 228):
        box = [px(706 - radius), px(318 - radius), px(706 + radius), px(318 + radius)]
        draw.arc(box, start=282, end=352, fill=(255, 247, 236), width=px(34))
    OUT.parent.mkdir(parents=True, exist_ok=True)
    image.resize((SIZE, SIZE), Image.LANCZOS).save(OUT)
    print(OUT)


if __name__ == "__main__":
    main()
