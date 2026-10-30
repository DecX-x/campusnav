import json
import tempfile
import threading
import unittest
import urllib.error
import urllib.request
from pathlib import Path

import server


class LabelerTest(unittest.TestCase):
    def test_validation_preserves_unknown_and_rejects_partial_coordinates(self):
        self.assertIsNone(server.validate({"source": "unknown"})["heading_degrees"])
        with self.assertRaises(ValueError): server.validate({"x": 1, "source": "estimated"})
        with self.assertRaises(ValueError): server.validate({"heading_degrees": 360, "source": "measured"})
        with self.assertRaises(ValueError): server.validate({"source": "invented"})

    def test_http_save_and_reload_uses_separate_file(self):
        old = server.OUTPUT
        with tempfile.TemporaryDirectory() as temp:
            server.OUTPUT = Path(temp) / "labels.json"
            http = server.ThreadingHTTPServer(("127.0.0.1", 0), server.Handler)
            thread = threading.Thread(target=http.serve_forever, daemon=True)
            thread.start()
            root = f"http://127.0.0.1:{http.server_port}"
            try:
                data = json.load(urllib.request.urlopen(root + "/api/data"))
                self.assertTrue(data["photos"])
                key = data["photos"][0]["id"]
                body = {"id": key, "label": {"x": 3, "y": 4, "heading_degrees": 90, "source": "estimated", "notes": "test"}}
                request = urllib.request.Request(root + "/api/label", data=json.dumps(body).encode(), method="POST", headers={"Content-Type": "application/json"})
                self.assertTrue(json.load(urllib.request.urlopen(request))["ok"])
                loaded = json.load(urllib.request.urlopen(root + "/api/data"))
                self.assertEqual(90, loaded["labels"][key]["heading_degrees"])
                self.assertEqual("estimated", loaded["labels"][key]["source"])
                with self.assertRaises(urllib.error.HTTPError) as rejected:
                    urllib.request.urlopen(root + "/api/photo?id=../../etc/passwd")
                rejected.exception.close()
            finally:
                http.shutdown(); http.server_close(); thread.join(); server.OUTPUT = old


if __name__ == "__main__": unittest.main()
