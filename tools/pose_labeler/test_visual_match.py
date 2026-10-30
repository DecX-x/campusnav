"""Smoke tests only; nearby frames are correlated and not a localization evaluation."""
import json
import tempfile
import unittest
from pathlib import Path

import server
import visual_match


class VisualMatchTest(unittest.TestCase):
    def test_local_retrieval_of_correlated_campus_photos(self):
        old = server.OUTPUT
        with tempfile.TemporaryDirectory() as temp:
            try:
                server.OUTPUT = Path(temp) / "labels.json"
                refs = [p for p in server.inventory() if p['session'] == 'hydrant1']
                self.assertGreaterEqual(len(refs), 2)
                # Dummy coordinates are a private fixture, never a ground truth label.
                label = {"x": 0, "y": 0, "heading_degrees": 0, "source": "measured", "position_source": "measured", "heading_source": "measured", "notes": "synthetic test label"}
                server.OUTPUT.write_text(json.dumps({"schema": "campusnav.photo-pose-labels.v1", "labels": {refs[0]['id']: label}}))
                result = visual_match.search(server.DATASET / refs[1]['id'])
                self.assertTrue(result['candidates'])
                self.assertEqual(refs[0]['id'], result['candidates'][0]['image'])
                excluded = visual_match.search(server.DATASET / refs[1]['id'], excluded_session='hydrant1')
                self.assertEqual([], excluded['candidates'])
            finally:
                server.OUTPUT = old


if __name__ == '__main__': unittest.main()
