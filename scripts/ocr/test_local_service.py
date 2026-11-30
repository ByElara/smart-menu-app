import io
import unittest

from PIL import Image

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


if __name__ == "__main__":
    unittest.main()
