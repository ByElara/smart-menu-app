import io
import hashlib
import json
import unittest
from http.server import HTTPServer
from threading import Thread
from urllib.request import Request, urlopen

from PIL import Image

from dense_menu import dense_row_tiles, recognize_dense_rows
from local_service import MAX_SIDE, OcrHandler, prepare_image, region


class CoordinatesTest(unittest.TestCase):
    def test_resize_preserves_original_pixels(self):
        output = io.BytesIO()
        Image.new("RGB", (2400, 1200)).save(output, format="PNG")
        array, analysis, preview = prepare_image(output.getvalue(), (2400, 1200), 1)
        self.assertEqual((1920, 960), analysis)
        self.assertEqual((960, 1920, 3), array.shape)
        self.assertEqual((2400, 1200), preview)
        mapped = region("28元", .93, [(192, 192), (384, 192), (384, 288), (192, 288)], analysis, preview, 1, 1)
        self.assertEqual(mapped["previewPolygon"], mapped["polygon"])
        self.assertEqual({"x": 240, "y": 240}, mapped["pixelPolygon"][0])

    def test_rotate_6_maps_preview_back_to_original(self):
        raw = io.BytesIO()
        Image.new("RGB", (400, 600)).save(raw, format="JPEG")
        array, analysis, preview = prepare_image(raw.getvalue(), (400, 600), 6)
        self.assertEqual((600, 400), preview)
        self.assertEqual((400, 600, 3), array.shape)
        mapped = region("鱼", .8, [(150, 100), (300, 100), (300, 200), (150, 200)], analysis, (400, 600), 6, 1)
        self.assertEqual({"x": 0.25, "y": 0.25}, mapped["previewPolygon"][0])
        self.assertEqual({"x": 0.25, "y": 0.75}, mapped["polygon"][0])
        self.assertEqual({"x": 100, "y": 450}, mapped["pixelPolygon"][0])


class DenseMenuTest(unittest.TestCase):
    def test_recovers_dense_price_columns_only_with_spanning_text_evidence(self):
        def box(text, left, top, right, bottom):
            return region(text, .99, [(left, top), (right, top), (right, bottom), (left, bottom)],
                          (1, 1), (1000, 1600), 1, 1)

        prices = [box("12元", x, y, x+.05, y+.012)
                  for x in (.32, .6, .86) for y in (.2 + i*.025 for i in range(16))]
        spans = [box("连续多行", x, .23, x+.03, .31) for x in (.12, .42, .7)]
        self.assertEqual([], dense_row_tiles(prices))
        self.assertEqual([], dense_row_tiles(prices[:32] + spans))
        tiles = dense_row_tiles(prices + spans)
        self.assertEqual(48, len(tiles))
        seen = []

        def predict(images, batch_size):
            seen.extend(images)
            return [{"rec_text": "示例菜品", "rec_score": .99} for _ in images]

        recovered = recognize_dense_rows(Image.new("RGB", (1000, 1600)), tiles, predict)
        self.assertEqual(48, len(recovered))
        self.assertEqual(48, len(seen))
        self.assertTrue(all(0 < tile.shape[0] < 40 for tile in seen))

    def response(self, extras=(), missing=None, fail=False):
        def box(text, left, top, right, bottom):
            return text, [(left, top), (right, top), (right, bottom), (left, bottom)]

        size = (1000, 1600)
        detections = [box(f"{10 + i}元", x, .2 + i*.025, x+.05, .212 + i*.025)
                      for col, x in enumerate((.32, .6, .86)) for i in range(16) if (col, i) != missing]
        detections += [box("连续多行", x, .23, x+.03, .31) for x in (.12, .42, .7)]
        detections += [box(*extra) for extra in extras]
        pixels = [[(x * size[0], y * size[1]) for x, y in corners] for _, corners in detections]
        raw = [region(name, .99, points, size, size, 1, index)
               for index, ((name, _), points) in enumerate(zip(detections, pixels), 1)]

        class Engine:
            def predict(self, image):
                return iter([{"rec_texts": [name for name, _ in detections],
                              "rec_scores": [.99] * len(detections), "rec_polys": pixels}])

        def predict(images, batch_size):
            if fail:
                raise RuntimeError("synthetic failure")
            return [{"rec_text": f"合成测试菜{index + 1}", "rec_score": .99} for index in range(len(images))]

        image = io.BytesIO()
        Image.new("RGB", size).save(image, format="PNG")
        data = image.getvalue()
        with HTTPServer(("127.0.0.1", 0), OcrHandler) as server:
            server.identity = {"model": "synthetic"}
            server.engine = Engine()
            server.recognize_row_tiles = predict
            server.max_side = MAX_SIDE
            server.timeout = 5
            request = Request(f"http://127.0.0.1:{server.server_port}/ocr", data=data,
                              headers={"X-Page-Number": "1", "X-Image-Width": str(size[0]),
                                       "X-Image-Height": str(size[1]), "X-Image-Orientation": "1",
                                       "X-Image-SHA256": hashlib.sha256(data).hexdigest()})
            worker = Thread(target=server.handle_request)
            worker.start()
            try:
                with urlopen(request, timeout=5) as reply:
                    return json.load(reply), raw
            finally:
                worker.join()

    def test_preserves_raw_regions_and_all_49_rows_without_inventing_a_price(self):
        baseline, baseline_raw = self.response()
        result, raw = self.response([("清蒸豆腐", .1, .6, .19, .612),
                                     ("同一行的原始菜名", .1, .4, .23, .412)])
        self.assertEqual(48, len(baseline["layout"]["denseRows"]))
        self.assertEqual(baseline_raw, baseline["regions"][:len(baseline_raw)])
        self.assertEqual(raw, result["regions"][:len(raw)])
        self.assertEqual(len(raw), result["layout"]["originalRegionCount"])

        def paired(reply):
            return [(reply["regions"][name - 1]["text"], reply["regions"][price - 1]["text"])
                    for name, price in (row for row in reply["layout"]["denseRows"] if len(row) == 2)]

        self.assertEqual([(f"合成测试菜{i+1}", f"{10+i%16}元") for i in range(48)], paired(result))
        self.assertEqual(paired(baseline), paired(result))
        self.assertEqual(49, len(result["layout"]["denseRows"]))
        self.assertEqual([[raw[-2]["readingOrder"]]], [row for row in result["layout"]["denseRows"] if len(row) == 1])

    def test_mid_column_missing_price_has_a_candidate_but_ambiguous_boxes_stay_raw(self):
        result, raw = self.response([("豆豉蒸鱼", .42, .4, .52, .412),
                                     ("上下两行跨区证据", .42, .63, .58, .69),
                                     ("两段文", .10, .6, .17, .612),
                                     ("字无法归属", .19, .6, .29, .612)], missing=(1, 8))
        rows = result["layout"]["denseRows"]
        self.assertEqual(47, sum(len(row) == 2 for row in rows))
        self.assertEqual([[raw[-4]["readingOrder"]]], [row for row in rows if len(row) == 1])
        self.assertEqual(raw, result["regions"][:len(raw)])

    def test_secondary_recognizer_failure_returns_original_regions(self):
        result, raw = self.response(fail=True)
        self.assertFalse(result["layout"]["priceAnchoredRows"])
        self.assertEqual(raw, result["regions"])

    def test_duplicate_unpriced_detection_keeps_both_boxes_and_only_one_candidate(self):
        extra = ("手打鲜奶500ml", .1, .6, .22, .612)
        result, raw = self.response([extra, extra])
        self.assertEqual(raw, result["regions"][:len(raw)])
        self.assertEqual([[raw[-2]["readingOrder"]]], [row for row in result["layout"]["denseRows"] if len(row) == 1])

    def test_unpriced_box_ninety_percent_of_pitch_fits_its_row(self):
        result, raw = self.response([("菌菇豆腐", .10, .59475, .22, .61725),
                                     ("跨入相邻行的文字", .42, .585, .57, .618)])
        rows = result["layout"]["denseRows"]
        self.assertEqual(48, sum(len(row) == 2 for row in rows))
        self.assertEqual([[raw[-2]["readingOrder"]]], [row for row in rows if len(row) == 1])
        self.assertEqual(raw, result["regions"][:len(raw)])

    def test_unpriced_name_can_extend_into_its_empty_price_area(self):
        result, raw = self.response([("香菇豆腐砂锅时蔬拼盘", .10, .6, .34, .612),
                                     ("跨入相邻列的文字", .42, .6, .68, .612)])
        rows = result["layout"]["denseRows"]
        self.assertEqual(48, sum(len(row) == 2 for row in rows))
        self.assertEqual([[raw[-2]["readingOrder"]]], [row for row in rows if len(row) == 1])
        self.assertEqual(raw, result["regions"][:len(raw)])


if __name__ == "__main__":
    unittest.main()
