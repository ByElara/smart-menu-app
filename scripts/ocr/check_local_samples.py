"""Submit the generated image bytes to PaddleOCR and check their source geometry."""

import argparse
import hashlib
import json
from pathlib import Path
import unicodedata
from urllib.request import Request, urlopen
from uuid import uuid4

from PIL import Image


def normalized(text):
    return "".join(unicodedata.normalize("NFKC", text).split())


def submit(root, page, reference, port, task):
    file = root / reference["name"]
    raw = file.read_bytes()
    with Image.open(file) as image:
        width, height = image.size
        orientation = image.getexif().get(274, 1)
        mime = Image.MIME[image.format]
    digest = hashlib.sha256(raw).hexdigest()
    headers = {
        "Content-Type": mime, "X-Task-Id": task, "X-Attempt-Id": str(uuid4()),
        "X-Page-Id": str(uuid4()), "X-Asset-Id": str(uuid4()), "X-Image-SHA256": digest,
        "X-Page-Number": str(page), "X-Image-Width": str(width), "X-Image-Height": str(height),
        "X-Image-Orientation": str(orientation),
    }
    with urlopen(Request(f"http://127.0.0.1:{port}/ocr", raw, headers), timeout=32) as response:
        content = response.read()
    (root / f"actual-ocr-page-{page}.json").write_bytes(content)
    result = json.loads(content)
    source = result["source"]
    assert (source["pageNumber"], source["width"], source["height"], source["orientation"], source["sha256"]) == (
        page, width, height, orientation, digest,
    )
    layout = result["layout"]
    assert (layout["previewWidth"], layout["previewHeight"]) == (reference["previewWidth"], reference["previewHeight"])
    assert layout["device"] == "cpu" and layout["paddleocr"] == "3.7.0" and layout["paddlepaddle"] == "3.2.0"
    assert layout["inferenceMs"] > 0
    regions = result["regions"]
    assert regions
    for item in regions:
        assert 0 <= item["confidence"] <= 1
        assert len(item["polygon"]) == len(item["pixelPolygon"]) == len(item["previewPolygon"]) == 4
        for norm, pixel, preview in zip(item["polygon"], item["pixelPolygon"], item["previewPolygon"], strict=True):
            for axis, limit in (("x", width), ("y", height)):
                assert 0 <= norm[axis] <= 1 and 0 <= preview[axis] <= 1
                assert abs(norm[axis] * limit - pixel[axis]) <= .001

    matches = []
    for printed in reference["regions"]:
        x0, y0, x1, y1 = printed["previewBox"]
        for item in regions:
            if normalized(item["text"]) != normalized(printed["text"]):
                continue
            points = item["previewPolygon"]
            x = sum(p["x"] for p in points) / 4 * layout["previewWidth"]
            y = sum(p["y"] for p in points) / 4 * layout["previewHeight"]
            if x0 <= x <= x1 and y0 <= y <= y1:
                matches.append(printed["text"])
                break
    required = (
        {"红烧排骨", "38元/份", "凉拌黄瓜", "12元/份", "清炒时蔬"},
        {"酸菜鱼", "68元/斤", "手工饺子", "双人套餐"},
    )[page - 1]
    assert required <= set(matches), (file.name, required - set(matches))
    print(f"{file.name}: {len(regions)} detected regions, {len(matches)} correctly located printed items, {layout['inferenceMs']} ms")
    for item in regions:
        print(f"  {item['text']}  confidence={item['confidence']:.4f}  original={item['pixelPolygon']}")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--samples", type=Path, default=Path(".deps/paddleocr-local-v01/samples"))
    parser.add_argument("--port", type=int, default=18081)
    args = parser.parse_args()
    printed = json.loads((args.samples / "printed-regions.json").read_text(encoding="utf-8"))
    task = str(uuid4())
    for page, reference in enumerate(printed, start=1):
        submit(args.samples, page, reference, args.port, task)


if __name__ == "__main__":
    main()
