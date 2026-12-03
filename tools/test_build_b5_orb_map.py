import copy
import json
import unittest
from build_b5_draft_map import ASSETS
from build_b5_orb_map import NEW_LANDMARKS, OBJECT_ASSETS, make_map


class OrbMapTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.draft = json.loads((ASSETS / 'metric_map_draft.json').read_text())
        cls.legacy = json.loads((OBJECT_ASSETS / 'map.json').read_text())
        cls.profiles = json.loads((OBJECT_ASSETS / 'range_profiles.json').read_text())

    def test_reuses_ids_classes_and_b5_positions_without_changes(self):
        draft_before = copy.deepcopy(self.draft)
        m = make_map(self.draft, self.legacy, self.profiles)
        actual = {i['id']: i for i in m['items'] if i['type'] == 'landmark'}
        self.assertEqual({k: v['detectorClass'] for k, v in actual.items()}, {'meja1':'meja', 'kursi1':'kursi', 'trahsbin':'trashbin', 'printer':'printer', 'hydrant':'hydrant', 'kursib':'kursi'})
        self.assertEqual(self.draft, draft_before)
        renamed = {k: v[0] for k, v in NEW_LANDMARKS.items()}
        for item in self.draft['items']:
            if item['type'] == 'landmark': self.assertEqual(item['position'], actual[renamed.get(item['id'], item['id'])]['position'])
        self.assertFalse(m['navigationReady'])

    def test_rejects_missing_or_renamed_landmark(self):
        d = copy.deepcopy(self.draft)
        next(i for i in d['items'] if i['id'] == 'meja1')['name'] = 'different'
        with self.assertRaises(ValueError): make_map(d, self.legacy, self.profiles)


if __name__ == '__main__': unittest.main()
