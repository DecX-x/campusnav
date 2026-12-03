import copy
import json
import unittest
from build_b5_draft_map import ASSETS
from build_b5_access_graph import add_access, distance


class AccessGraphTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.sketch = json.loads((ASSETS / 'sketch.json').read_text())
        cls.saved = json.loads((ASSETS / 'destinations.json').read_text())
        cls.proposals = json.loads((ASSETS / 'access_proposals.json').read_text())

    def test_graph_connected_and_draft(self):
        graph = add_access(self.sketch, self.saved, self.proposals)
        self.assertFalse(graph['navigationReady'])
        self.assertEqual(len([x for x in graph['items'] if x['waypointNodeId']]), 24)
        self.assertTrue(all(not x['confirmed'] for x in graph['items']))
        nodes = {n['id']: n for n in graph['nodes']}; adj = {n: set() for n in nodes}
        self.assertEqual(len(nodes), len(graph['nodes']))
        self.assertEqual(len(set(e['id'] for e in graph['edges'])), len(graph['edges']))
        for e in graph['edges']:
            self.assertAlmostEqual(e['distanceM'], distance(nodes[e['from']], nodes[e['to']]))
            adj[e['from']].add(e['to']); adj[e['to']].add(e['from'])
        seen, todo = set(), [next(iter(nodes))]
        while todo:
            n = todo.pop()
            if n not in seen:
                seen.add(n); todo.extend(adj[n] - seen)
        self.assertEqual(seen, set(nodes))

    def test_rejects_changed_door(self):
        proposals = copy.deepcopy(self.proposals)
        proposals['proposals'][0]['door']['x'] += 3
        with self.assertRaises(ValueError):
            add_access(self.sketch, self.saved, proposals)

    def test_rejects_corridor_not_on_claimed_line(self):
        proposals = copy.deepcopy(self.proposals)
        proposals['proposals'][0]['corridor']['x'] += 3
        with self.assertRaises(ValueError):
            add_access(self.sketch, self.saved, proposals)


if __name__ == '__main__': unittest.main()
