import json
import csv
import tempfile
import threading
import unittest
import urllib.error
import urllib.request
from pathlib import Path

import cv2
import numpy as np
import server


class ShowcaseTest(unittest.TestCase):
    def test_labelled_reference_retrieval_does_not_create_pose(self):
        old = server.labels.OUTPUT
        with tempfile.TemporaryDirectory() as temp:
            try:
                server.labels.OUTPUT = Path(temp) / 'labels.json'
                ref = next(p for p in server.labels.inventory() if p['session'] == 'hydrant1')
                doc = {'schema': 'campusnav.photo-pose-labels.v1', 'labels': {ref['id']: {'heading_degrees': 90, 'heading_source': 'estimated', 'x': None, 'y': None}}}
                server.labels.OUTPUT.write_text(json.dumps(doc))
                before = server.labels.OUTPUT.read_bytes()
                result = server.match_upload((server.labels.DATASET / ref['id']).read_bytes())
                self.assertEqual(1, result['references'])
                self.assertEqual(ref['id'], result['candidates'][0]['id'])
                self.assertEqual(90, result['candidates'][0]['reference_heading'])
                self.assertNotIn('x', result['candidates'][0])
                self.assertEqual(before, server.labels.OUTPUT.read_bytes())
            finally:
                server.labels.OUTPUT = old

    def test_invalid_upload_and_origin(self):
        with self.assertRaises(ValueError):
            server.match_upload(b'not an image')
        http = server.ThreadingHTTPServer(('127.0.0.1', 0), server.Handler)
        t = threading.Thread(target=http.serve_forever, daemon=True); t.start()
        try:
            url = f'http://127.0.0.1:{http.server_port}/api/match'
            request = urllib.request.Request(url, data=b'bad', headers={'Origin': 'http://example.com'})
            with self.assertRaises(urllib.error.HTTPError) as error:
                urllib.request.urlopen(request)
            self.assertEqual(403, error.exception.code); error.exception.close()
            request = urllib.request.Request(url, data=b'bad')
            with self.assertRaises(urllib.error.HTTPError) as error:
                urllib.request.urlopen(request)
            self.assertEqual(400, error.exception.code); error.exception.close()
        finally:
            http.shutdown(); http.server_close(); t.join()

    def test_map_lengths_equal_declared_segment_lengths(self):
        data = json.loads(server.labels.MAP.read_text())
        self.assertFalse(data['navigationReady'])
        csv_path = server.labels.ROOT / 'data_source' / 'panjang-garis-denah (3).csv'
        with csv_path.open(newline='', encoding='utf-8-sig') as source:
            rows = list(csv.DictReader(source, delimiter=';'))
        measured = {r['ID']: float(r['Jarak'].replace(',', '.')) for r in rows if r['Jenis'] == 'Panjang garis'}
        self.assertEqual(set(measured), {segment['id'] for segment in data['segments']})
        for segment in data['segments']:
            a, b = segment['start'], segment['end']
            self.assertAlmostEqual(segment['lengthM'], ((a['x']-b['x'])**2 + (a['y']-b['y'])**2)**.5)
            self.assertAlmostEqual(segment['lengthM'], measured[segment['id']])
        room_a = next(r for r in rows if r['Jenis'] == 'Jarak ruangan' and r['ID'] == 'A')
        self.assertEqual('1800', room_a['Jarak'])
        self.assertEqual(7, next(item['distanceM'] for item in data['items'] if item['id'] == 'A'))


if __name__ == '__main__':
    unittest.main()
