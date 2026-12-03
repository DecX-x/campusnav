import json
import unittest

import evaluate_dataset_routes as e


class DatasetRoutesTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.m = json.loads((e.ASSETS/'map.json').read_text())
        cls.profiles = json.loads((e.ASSETS/'range_profiles.json').read_text())['profiles']

    def test_camera_facing_direction_and_intersection(self):
        m={'nodes':[{'id':'a','x':0,'y':0},{'id':'b','x':10,'y':0}], 'edges':[{'from':'a','to':'b'}]}
        self.assertEqual([(3.,0.)], e.candidates(m,(5,0),2,0))
        self.assertEqual([(7.,0.)], e.candidates(m,(5,0),2,180))

    def test_missing_heading_never_produces_position(self):
        result, reason, meta = e.estimate_pose(self.m,self.profiles,[],None,100,100)
        self.assertIsNone(result); self.assertIn('Arah',reason); self.assertIsNone(meta)

    def test_known_graph_routing_and_missing_room_waypoints(self):
        allrooms = {r['id']:r for r in e.routes(self.m,(31,7))}
        self.assertEqual(0, allrooms['A']['steps'])
        self.assertEqual(1, allrooms['B']['distance_m'])
        self.assertEqual(2, allrooms['B']['steps'])
        self.assertEqual('Waypoint belum tersedia', allrooms['G']['status'])
        self.assertIsNone(allrooms['G']['steps'])

    def test_no_association_when_no_detection(self):
        pos, reason, _ = e.estimate_pose(self.m,self.profiles,[],90,3060,4080)
        self.assertIsNone(pos); self.assertIn('0 kandidat',reason)


if __name__ == '__main__': unittest.main()
