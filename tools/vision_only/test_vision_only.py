import io
import json
import unittest
from pathlib import Path

from PIL import Image
import server


class VisionOnlyTest(unittest.TestCase):
    def test_dataset_contains_only_detector_fields(self):
        data = json.loads((Path(server.HERE) / 'dataset.json').read_text())
        self.assertEqual(len(data['images']), 57)
        self.assertEqual(set(data), {'images', 'map_segments', 'rooms'})
        for row in data['images']:
            self.assertEqual(set(row), {'image', 'folder', 'preview', 'exact_duplicate_of', 'detections'})
            for detection in row['detections']:
                self.assertEqual(set(detection), {'class', 'confidence', 'xyxy_normalized'})
        self.assertEqual(sum(not r['exact_duplicate_of'] for r in data['images']), 47)

    def test_decodes_real_image_and_rejects_invalid(self):
        b = io.BytesIO()
        Image.new('RGB', (40, 30), (255, 0, 0)).save(b, format='PNG')
        image = server.read_image(b.getvalue())
        self.assertEqual(image.shape, (30, 40, 3))
        self.assertEqual(image[0, 0].tolist(), [0, 0, 255])
        with self.assertRaises(ValueError): server.read_image(b'not a photo')
        with self.assertRaises(ValueError): server.read_image(b'')
        with self.assertRaises(ValueError): server.read_image(b'x' * (server.MAX_BYTES + 1))


if __name__ == '__main__':
    unittest.main()
