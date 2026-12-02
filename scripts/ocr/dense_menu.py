"""Recover horizontal dish rows when a dense printed price grid is visible."""

import re
from statistics import mean, median
from unicodedata import normalize

import numpy as np
from PIL import Image


def _price(text):
    return re.fullmatch(r"[0-9]{1,3}元", normalize("NFKC", text).strip())


def _price_columns(regions):
    anchors = []
    for region in regions:
        if not _price(region["text"]) or region["confidence"] < .75:
            continue
        polygon = region["previewPolygon"]
        xs = [point["x"] for point in polygon]
        ys = [point["y"] for point in polygon]
        anchors.append((mean(xs), mean(ys), min(xs), max(xs), region))
    columns = []
    for anchor in sorted(anchors, key=lambda item: item[0]):
        if not columns or anchor[0] - columns[-1][-1][0] > .08:
            columns.append([])
        columns[-1].append(anchor)
    if len(columns) != 3 or min(map(len, columns)) < 15 or max(map(len, columns)) - min(map(len, columns)) > 2:
        return []
    for column in columns:
        column.sort(key=lambda item: item[1])
    for column in columns:
        gaps = [right[1] - left[1] for left, right in zip(column, column[1:])]
        pitch = median(gaps)
        if not .008 <= pitch <= .04 or any(not .6 * pitch <= gap <= 1.5 * pitch for gap in gaps):
            return []
        if any(abs(column[0][1] - other[0][1]) > pitch or abs(column[-1][1] - other[-1][1]) > 2 * pitch
               for other in columns if other is not column):
            return []
    return columns


def _nearest(column, y):
    return min(column, key=lambda item: abs(item[1] - y))


def dense_row_tiles(regions):
    columns = _price_columns(regions)
    if not columns:
        return []
    top = min(column[0][1] for column in columns)
    bottom = max(column[-1][1] for column in columns)
    pitch = median((column[-1][1] - column[0][1]) / (len(column) - 1) for column in columns)
    spanning = 0
    for region in regions:
        ys = [point["y"] for point in region["previewPolygon"]]
        if not _price(region["text"]) and top <= mean(ys) <= bottom and max(ys) - min(ys) > 1.5 * pitch:
            spanning += 1
    if spanning < 3:
        return []

    tiles = []
    for col, column in enumerate(columns):
        for row, (x, y, price_left, _, price) in enumerate(column):
            above = y - column[row-1][1] if row else column[1][1] - y
            below = column[row+1][1] - y if row+1 < len(column) else above
            half = min(above, below) * .46
            nearby = _nearest(columns[col-1 if col else 1], y)
            separation = abs(x - nearby[0])
            if not .16 <= separation <= .34:
                return []
            left = nearby[3] + .012 if col else max(0, x - separation * .97)
            right = price_left - .009
            if right - left < .09:
                return []
            slope = (y - nearby[1]) / (x - nearby[0])
            yl, yr = y + (left - x) * slope, y + (right - x) * slope
            quad = [(left, yl-half), (right, yr-half), (right, yr+half), (left, yl+half)]
            if any(not 0 <= px <= 1 or not 0 <= py <= 1 for px, py in quad):
                return []
            tiles.append((quad, price))
    return tiles


def recognize_dense_rows(image, tiles, predict):
    w, h = image.size
    patches = []
    for quad, _ in tiles:
        top_left, top_right, bottom_right, bottom_left = quad
        corners = (top_left, bottom_left, bottom_right, top_right)
        extent = (round((top_right[0] - top_left[0]) * w), round((bottom_left[1] - top_left[1]) * h))
        if min(extent) < 8:
            return []
        pixels = [coord * scale for point in corners for coord, scale in zip(point, (w,h))]
        patch = image.transform(extent, Image.Transform.QUAD, pixels, Image.Resampling.BICUBIC)
        patches.append(np.ascontiguousarray(np.asarray(patch)[:, :, ::-1]))
    output = predict(patches, batch_size=8)
    if len(output) != len(tiles):
        return []
    names = [entry["rec_text"].strip() for entry in output]
    if any(not re.search(r"[\u3400-\u9fff]", name) or float(entry["rec_score"]) < .55
           for name, entry in zip(names, output)):
        return []
    return [(name, float(entry["rec_score"]), quad, price)
            for name, entry, (quad, price) in zip(names, output, tiles)]
