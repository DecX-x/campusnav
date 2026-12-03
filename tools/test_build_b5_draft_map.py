import copy
import json
import unittest
from pathlib import Path

from build_b5_draft_map import ASSETS, build, intersection


class DraftGraphTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.sketch = json.loads((ASSETS / 'sketch.json').read_text())
        cls.data = json.loads((ASSETS / 'destinations.json').read_text())

    def test_crossings_and_non_intersections(self):
        self.assertEqual(intersection((0, 0), (10, 0), (5, -1), (5, 1)), (0.5, 0.5))
        self.assertIsNone(intersection((0, 0), (1, 0), (5, -1), (5, 1)))
        with self.assertRaises(ValueError):
            intersection((0, 0), (5, 0), (3, 0), (8, 0))

    def test_preserves_items_without_inventing_access(self):
        graph = build(self.sketch, self.data)
        self.assertEqual(len(graph["items"]), 44)  # 43 + kursi B (2026-11-12)
        self.assertEqual(len(graph['nodes']), 19)
        self.assertEqual(len(graph['edges']), 18)
        self.assertFalse(graph['navigationReady'])
        self.assertTrue(all(x['waypointNodeId'] is None and not x['confirmed'] for x in graph['items']))
        self.assertEqual([x['id'] for x in graph['items']], [x['id'] for x in self.data['destinations']])
        item = next(x for x in graph['items'] if x['id'] == 'A')
        self.assertAlmostEqual(item['position']['x'], 31 + (538 - 524) * 26 / 209)
        self.assertAlmostEqual(item['position']['y'], (414 - 368.6) * 26 / 209)

    def test_graph_connected_by_drawn_intersections(self):
        graph = build(self.sketch, self.data)
        links = {n['id']: set() for n in graph['nodes']}
        for e in graph['edges']:
            links[e['from']].add(e['to']); links[e['to']].add(e['from'])
        seen, stack = set(), [graph['nodes'][0]['id']]
        while stack:
            n = stack.pop()
            if n not in seen:
                seen.add(n); stack.extend(links[n] - seen)
        self.assertEqual(len(seen), len(links))

    def test_rejects_new_access_or_changed_anchors_instead_of_guessing(self):
        data = copy.deepcopy(self.data); data['destinations'][0]['access'] = {'x': 524, 'y': 368}
        with self.assertRaises(ValueError): build(self.sketch, data)
        sketch = copy.deepcopy(self.sketch); sketch['anchors'][0]['x'] += 1
        with self.assertRaises(ValueError): build(sketch, self.data)


if __name__ == '__main__':
    unittest.main()
