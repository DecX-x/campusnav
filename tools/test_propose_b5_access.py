import copy
import json
import unittest

from build_b5_draft_map import ASSETS
from propose_b5_access import project, propose, svg_for


class AccessProposalTests(unittest.TestCase):
    def test_projection_clamps_to_segment(self):
        self.assertEqual(project({'x': 4, 'y': 3}, {'x': 0, 'y': 0}, {'x': 10, 'y': 0}), ({'x': 4, 'y': 0}, 3))
        self.assertEqual(project({'x': 13, 'y': 4}, {'x': 0, 'y': 0}, {'x': 10, 'y': 0}), ({'x': 10, 'y': 0}, 5))
        with self.assertRaises(ValueError):
            project({'x': 0, 'y': 0}, {'x': 1, 'y': 1}, {'x': 1, 'y': 1})

    def test_proposals_keep_input_and_ignore_objects_and_empty(self):
        sketch = json.loads((ASSETS / 'sketch.json').read_text())
        original = json.loads((ASSETS / 'destinations.json').read_text())
        before = copy.deepcopy(original)
        proposals = propose(sketch, original)
        self.assertEqual(original, before)
        self.assertEqual(len(proposals), 24)
        self.assertEqual([p['door'] for p in proposals], [p['image'] for p in original['destinations'] if p.get('kind', 'destination') == 'destination' and p.get('image')])
        self.assertTrue(all(p['status'] == 'usulan-belum-diperiksa' for p in proposals))
        self.assertIn('belum', svg_for(sketch, proposals).lower())


if __name__ == '__main__':
    unittest.main()
