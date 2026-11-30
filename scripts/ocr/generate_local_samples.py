"""Draw two invented menus for actual PaddleOCR inference and coordinate checks."""

import argparse
import json
from pathlib import Path

from PIL import Image, ImageDraw, ImageFont


ORDINARY = [
    ("热菜", .04, .10), ("凉菜", .54, .10),
    ("红烧排骨", .04, .22), ("38元/份", .34, .22), ("凉拌黄瓜", .54, .22), ("12元/份", .84, .22),
    ("番茄炒蛋", .04, .33), ("28元/份", .34, .33), ("凉拌木耳", .54, .33), ("16元/份", .84, .33),
    ("清炒时蔬", .04, .46),
]
SPECIAL = [
    ("热菜", .06, .10),
    ("酸菜鱼", .06, .22), ("68元/斤", .64, .22),
    ("加料：煎蛋加3元", .075, .268),
    ("手工饺子", .06, .39),
    ("小份", .10, .445), ("18元/份", .64, .445),
    ("大份", .10, .50), ("28元/份", .64, .50),
    ("双人套餐", .06, .64), ("88元/套", .64, .64),
    ("套餐包含：红烧排骨、凉拌黄瓜", .075, .69),
]


def render(path, rows, font, size, rotate=False):
    upright = Image.new("RGB", size, "#fffefb")
    draw = ImageDraw.Draw(upright)
    title = "演示菜单 · 合成场景"
    draw.text((size[0] * .04, size[1] * .025), title, fill="#715844", font=font, anchor="lt")
    records = []
    for text, x, y in rows:
        position = (int(x * size[0]), int(y * size[1]))
        draw.text(position, text, fill="#1c2220", font=font, anchor="lt")
        records.append({"text": text, "previewBox": draw.textbbox(position, text, font=font, anchor="lt")})
    if rotate:
        exif = Image.Exif()
        exif[274] = 6
        upright.transpose(Image.Transpose.ROTATE_90).save(path, quality=95, exif=exif)
    else:
        upright.save(path)
    return {"name": path.name, "previewWidth": size[0], "previewHeight": size[1], "regions": records}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--output", type=Path, default=Path(".deps/paddleocr-local-v01/samples"))
    parser.add_argument("--font", default="C:/Windows/Fonts/msyh.ttc")
    args = parser.parse_args()
    args.output.mkdir(parents=True, exist_ok=True)
    pages = [
        render(args.output / "01-two-columns.png", ORDINARY, ImageFont.truetype(args.font, 48), (2160, 1280)),
        render(args.output / "02-options-exif6.jpg", SPECIAL, ImageFont.truetype(args.font, 42), (1500, 1120), rotate=True),
    ]
    (args.output / "printed-regions.json").write_text(json.dumps(pages, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    print("Two synthetic files with independent printed-region references are ready.")


if __name__ == "__main__":
    main()
