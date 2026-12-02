"""Run the PP-OCRv6 demo service on loopback, using local CPU inference."""

import argparse
import hashlib
import io
import json
import os
from http.server import BaseHTTPRequestHandler, HTTPServer
from importlib.metadata import version
from pathlib import Path
import time

import numpy as np
from PIL import Image, UnidentifiedImageError
from dense_menu import dense_row_tiles, recognize_dense_rows, unpriced_row_orders


MAX_BYTES = 25 * 1024 * 1024
MAX_PIXELS = 48_000_000
MAX_SIDE = 1920
TRANSPOSE = {
    2: Image.Transpose.FLIP_LEFT_RIGHT,
    3: Image.Transpose.ROTATE_180,
    4: Image.Transpose.FLIP_TOP_BOTTOM,
    5: Image.Transpose.TRANSPOSE,
    6: Image.Transpose.ROTATE_270,
    7: Image.Transpose.TRANSVERSE,
    8: Image.Transpose.ROTATE_90,
}


def original_point(x, y, orientation):
    """Map a normalized preview point back to the encoded original."""
    return (
        (x, y), (1 - x, y), (1 - x, 1 - y), (x, 1 - y),
        (y, x), (y, 1 - x), (1 - y, 1 - x), (1 - y, x),
    )[orientation - 1]


def region(text, score, polygon, analysis_size, original_size, orientation, order):
    analysis_width, analysis_height = analysis_size
    width, height = original_size
    preview = [
        (max(0, min(1, float(x) / analysis_width)), max(0, min(1, float(y) / analysis_height)))
        for x, y in polygon
    ]
    source = [original_point(x, y, orientation) for x, y in preview]
    return {
        "text": text,
        "confidence": float(score),
        "readingOrder": order,
        "pixelPolygon": [{"x": round(x * width, 3), "y": round(y * height, 3)} for x, y in source],
        "polygon": [{"x": x, "y": y} for x, y in source],
        "previewPolygon": [{"x": x, "y": y} for x, y in preview],
    }


def prepare_image(data, size, orientation, max_side=MAX_SIDE):
    with Image.open(io.BytesIO(data)) as image:
        if image.format not in ("JPEG", "PNG") or image.size != size or image.width * image.height > MAX_PIXELS:
            raise ValueError("Unexpected original image format or dimensions")
        display = image.transpose(TRANSPOSE[orientation]) if orientation in TRANSPOSE else image
        preview_size = display.size
        display.thumbnail((max_side, max_side), Image.Resampling.LANCZOS)
        rgb = np.asarray(display.convert("RGB"))
        return np.ascontiguousarray(rgb[:, :, ::-1]), display.size, preview_size


class OcrHandler(BaseHTTPRequestHandler):
    def send_json(self, status, value):
        data = json.dumps(value, ensure_ascii=False, allow_nan=False, separators=(",", ":")).encode()
        self.send_response(status)
        self.send_header("Content-Type", "application/json; charset=utf-8")
        self.send_header("Content-Length", str(len(data)))
        self.end_headers()
        try:
            self.wfile.write(data)
        except (BrokenPipeError, ConnectionResetError, ConnectionAbortedError):
            pass

    def do_GET(self):
        if self.path == "/health":
            self.send_json(200, self.server.identity)
        else:
            self.send_json(404, {"error": "NOT_FOUND"})

    def do_POST(self):
        if self.path != "/ocr":
            self.send_json(404, {"error": "NOT_FOUND"})
            return
        request_id = self.headers.get("X-Attempt-Id")
        try:
            length = int(self.headers["Content-Length"])
            page = int(self.headers["X-Page-Number"])
            size = (int(self.headers["X-Image-Width"]), int(self.headers["X-Image-Height"]))
            orientation = int(self.headers["X-Image-Orientation"])
            if not 0 < length <= MAX_BYTES or page < 1 or orientation not in range(1, 9) or min(size) < 1:
                raise ValueError("Invalid OCR request parameters")
            self.connection.settimeout(8)
            data = self.rfile.read(length)
            digest = hashlib.sha256(data).hexdigest()
            if len(data) != length or digest != self.headers["X-Image-SHA256"]:
                raise ValueError("Original image checksum mismatch")
            pixels, analysis_size, preview_size = prepare_image(data, size, orientation, self.server.max_side)
        except (ValueError, TypeError, OSError, Image.DecompressionBombError, UnidentifiedImageError):
            self.send_json(422, {"requestId": request_id, "error": "INVALID_ORIGINAL_IMAGE"})
            return

        start = time.perf_counter()
        try:
            output = next(iter(self.server.engine.predict(pixels)))
            regions = [
                region(text, score, polygon, analysis_size, size, orientation, order)
                for order, (text, score, polygon) in enumerate(
                    zip(output["rec_texts"], output["rec_scores"], output["rec_polys"], strict=True), start=1
                )
            ]
            if any(len(item["polygon"]) != 4 for item in regions):
                raise ValueError("Expected a quadrilateral for each OCR region")
            dense_layout = {"priceAnchoredRows": False}
            if self.server.recognize_row_tiles is not None:
                tiles = dense_row_tiles(regions)
                if tiles:
                    original_count = len(regions)
                    dense_layout["originalRegionCount"] = original_count
                    try:
                        with Image.open(io.BytesIO(data)) as original:
                            display = original.transpose(TRANSPOSE[orientation]) if orientation in TRANSPOSE else original
                            rows = recognize_dense_rows(display.convert("RGB"), tiles, self.server.recognize_row_tiles)
                    except Exception as error:
                        print("Dense menu row recovery failed:", type(error).__name__, flush=True)
                        rows = []
                    if rows:
                        unpriced = unpriced_row_orders(regions, rows)
                        pairs = []
                        for name, confidence, quad, price in rows:
                            order = len(regions) + 1
                            regions.append(region(name, confidence, quad, (1, 1), size, orientation, order))
                            pairs.append([order, price["readingOrder"]])
                        dense_layout = {"priceAnchoredRows": True, "originalRegionCount": original_count,
                                        "denseRows": pairs + [[order] for order in unpriced]}
            self.send_json(200, {
                "requestId": request_id,
                "source": {
                    "taskId": self.headers.get("X-Task-Id"),
                    "pageId": self.headers.get("X-Page-Id"),
                    "assetId": self.headers.get("X-Asset-Id"),
                    "sha256": digest,
                    "pageNumber": page,
                    "width": size[0],
                    "height": size[1],
                    "orientation": orientation,
                },
                "layout": {
                    **self.server.identity,
                    "analysisWidth": analysis_size[0],
                    "analysisHeight": analysis_size[1],
                    "previewWidth": preview_size[0],
                    "previewHeight": preview_size[1],
                    "inferenceMs": round((time.perf_counter() - start) * 1000, 1),
                    **dense_layout,
                },
                "regions": regions,
            })
        except Exception as error:
            print("PaddleOCR inference error:", type(error).__name__, str(error), flush=True)
            self.send_json(503, {"requestId": request_id, "error": "LOCAL_OCR_INFERENCE_FAILED"})


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--port", type=int, default=18081)
    parser.add_argument("--model", choices=("medium", "small"), default="medium")
    parser.add_argument("--threads", type=int, default=4)
    parser.add_argument("--recover-dense-rows", action="store_true",
                        help="Re-read dense three-column price grids row by row")
    parser.add_argument("--max-side", type=int, choices=range(960, MAX_SIDE + 1, 32), default=MAX_SIDE,
                        metavar="PIXELS", help="Maximum image side for inference (960–1920, in steps of 32)")
    parser.add_argument("--cache-dir", type=Path, default=Path(".deps/paddleocr-local-v01/models"))
    args = parser.parse_args()
    os.environ["PADDLE_PDX_CACHE_HOME"] = str(args.cache_dir.absolute())
    os.environ["PADDLE_PDX_DISABLE_MODEL_SOURCE_CHECK"] = "True"
    os.environ.setdefault("PADDLE_PDX_MODEL_SOURCE", "BOS")
    from paddleocr import PaddleOCR, TextRecognition

    model = f"PP-OCRv6_{args.model}"
    engine = PaddleOCR(
        ocr_version="PP-OCRv6",
        text_detection_model_name=f"{model}_det",
        text_recognition_model_name=f"{model}_rec",
        use_doc_orientation_classify=False,
        use_doc_unwarping=False,
        use_textline_orientation=False,
        text_det_limit_side_len=1536,
        text_det_limit_type="max",
        device="cpu",
        cpu_threads=args.threads,
        enable_mkldnn=False,
    )
    row_engine = TextRecognition(model_name=f"{model}_rec", device="cpu", cpu_threads=args.threads,
                                 enable_mkldnn=False) if args.recover_dense_rows else None
    with HTTPServer(("127.0.0.1", args.port), OcrHandler) as server:
        server.identity = {
            "model": model,
            "paddleocr": version("paddleocr"),
            "paddlepaddle": version("paddlepaddle"),
            "device": "cpu",
        }
        server.engine = engine
        server.recognize_row_tiles = row_engine.predict if row_engine is not None else None
        server.max_side = args.max_side
        print(json.dumps({"ready": True, **server.identity}), flush=True)
        server.serve_forever()


if __name__ == "__main__":
    main()
