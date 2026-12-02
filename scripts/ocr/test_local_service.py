import io
import unittest

from PIL import Image

from dense_menu import dense_row_tiles, recognize_dense_rows
from local_service import prepare_image, region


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


if __name__ == "__main__":
    unittest.main()
