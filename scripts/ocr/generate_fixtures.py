"""Render two invented menus and a SHA-keyed, coordinate-only local OCR fixture."""

import argparse
import hashlib
import json
from pathlib import Path

from PIL import Image, ImageDraw, ImageFont


SIZE = (1200, 960)
ORDINARY = [
    ("热菜", .05, .07), ("凉菜", .54, .07),
    ("红烧肉", .05, .18), ("38元/份", .35, .18), ("拍黄瓜", .54, .18), ("12元/份", .84, .18),
    ("清蒸鱼", .05, .27), ("58元/份", .35, .27), ("凉拌木耳", .54, .27), ("16元/份", .84, .27),
    ("招牌牛肉", .05, .37), ("小份", .08, .418), ("26元/份", .35, .418),
    ("大份", .08, .466), ("39元/份", .35, .466),
    ("无价时蔬", .05, .58), ("柠檬茶", .54, .59), ("原价18元 优惠价12元", .73, .59),
    ("蒜蓉", .05, .71), ("粉丝", .085, .752), ("22元/份", .35, .752),
]
SPECIAL = [
    ("麻辣烫系列", .06, .08),
    ("麻辣烫", .06, .19), ("32元/斤", .66, .19),
    ("自选：微辣、煎蛋加3元", .075, .232),
    ("双人套餐", .06, .35), ("60元/份", .66, .35),
    ("套餐包含：红烧肉、拍黄瓜", .075, .392),
    ("加料", .06, .50), ("3元", .66, .50),
]


def render(output, name, words, font, retry_once):
    width, height = SIZE
    image = Image.new("RGB", SIZE, "white")
    draw = ImageDraw.Draw(image)
    regions = []
    for order, (text, x, y) in enumerate(words, start=1):
        draw.text((x * width, y * height), text, font=font, fill="#1c201c", anchor="lt")
        right = x + draw.textlength(text, font=font) / width
        if right > 1:
            raise ValueError(f"Fixture text is outside {name}: {text}")
        polygon = [{"x": px, "y": py} for px, py in ((x, y), (right, y), (right, y + .032), (x, y + .032))]
        regions.append(dict(text=text, polygon=polygon, readingOrder=order, confidence=.97))
    image_path = output / name
    image.save(image_path)
    key = hashlib.sha256(image_path.read_bytes()).hexdigest()
    reply = dict(regions=regions, retryOnce=retry_once, layout={"fixture": True, "width": width, "height": height})
    return key, reply


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--output", type=Path, default=Path(".deps/ocr-v01-fixtures"))
    parser.add_argument("--font", default="C:/Windows/Fonts/msyh.ttc")
    args = parser.parse_args()
    args.output.mkdir(parents=True, exist_ok=True)
    font = ImageFont.truetype(args.font, 30)
    pages = [
        render(args.output, "01-ordinary.png", ORDINARY, font, False),
        render(args.output, "02-special.png", SPECIAL, font, True),
    ]
    (args.output / "provider-input.json").write_text(
        json.dumps(dict(pages), ensure_ascii=False, indent=2) + "\n", encoding="utf-8",
    )
    print(f"Generated {len(pages)} synthetic menu images and their coordinate replies in {args.output}.")


if __name__ == "__main__":
    main()
