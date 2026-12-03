import json
import unittest
from pathlib import Path

import cv2
import numpy as np
import visual_localizer as v


class VisualLocalizerTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cv2.setNumThreads(1)
        cls.refs = v.reference_bank()
        cls.data = json.loads((v.HERE / 'dataset.json').read_text())['images']

    def test_blank_image_rejected(self):
        result = v.localize(np.zeros((400, 400, 3), np.uint8), [], self.refs)
        self.assertIsNone(result['position'])
        self.assertFalse(result['rooms'])

    def test_unstable_first_hydrant_rejected(self):
        name = 'hydrant1/frames/frame_000000.jpg'
        row = next(r for r in self.data if r['image'] == name)
        result = v.localize(cv2.imread(str(v.DATASET / name)), row['detections'], self.refs)
        self.assertIsNone(result['position'])
        self.assertIn('sensitif', result['reason'])

    def test_unique_hypothesis_has_warning_and_routes(self):
        name = 'hydrant1/frames/frame_000002.jpg'
        row = next(r for r in self.data if r['image'] == name)
        result = v.localize(cv2.imread(str(v.DATASET / name)), row['detections'], self.refs)
        self.assertIsNotNone(result['position'])
        self.assertIn('bukan', result['warning'])
        self.assertEqual(13, len(result['rooms']))
        self.assertIsNone(next(r for r in result['rooms'] if r['id'] == 'G')['steps'])

    def test_excluded_folder_does_not_match_reference(self):
        name = 'hydrant1/frames/frame_000000.jpg'
        heading, info = v.reference_direction(cv2.imread(str(v.DATASET / name)), self.refs, ('hydrant1',))
        if heading is not None:
            self.assertFalse(info['best']['id'].startswith('hydrant1/'))


if __name__ == '__main__':
    unittest.main()
