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
        value = server.validate({"x": 1, "y": 2, "heading_degrees": 90, "source": "estimated", "position_source": "measured", "heading_source": "estimated"})
        self.assertEqual("measured", value["position_source"])
        self.assertEqual("estimated", value["heading_source"])
        legacy = server.validate({"x": 1, "y": 2, "heading_degrees": 90, "source": "measured"})
        self.assertEqual("unknown", legacy["heading_source"])
        with self.assertRaises(ValueError): server.validate({"source": "unknown", "heading_source": "measured"})
        with self.assertRaises(ValueError): server.validate({"source": "unknown", "heading_degrees": 90, "heading_source": "unknown"})

    def test_inventory_includes_unannotated_frames(self):
        items = server.inventory()
        self.assertTrue(any(p["id"].startswith("data_batch_1/frames/") and p["bbox"] is None for p in items))
        self.assertEqual(len(items), len({p["id"] for p in items}))

    def test_folder_heading_updates_only_folder_preserving_other_data(self):
        old = server.OUTPUT
        with tempfile.TemporaryDirectory() as temp:
            server.OUTPUT = Path(temp) / "labels.json"
            photos = server.inventory()
            ids = [p["id"] for p in photos if p["session"] == "hydrant1"]
            other = next(p["id"] for p in photos if p["session"] != "hydrant1")
            original = {"x": 3, "y": 4, "heading_degrees": 90, "heading_source": "measured", "notes": "keep"}
            document = {"schema": "campusnav.photo-pose-labels.v1", "extra": "keep", "labels": {ids[0]: original, other: {"heading_degrees": 180}}}
            server.OUTPUT.write_text(json.dumps(document))
            http = server.ThreadingHTTPServer(("127.0.0.1", 0), server.Handler)
            thread = threading.Thread(target=http.serve_forever, daemon=True); thread.start()
            url = f"http://127.0.0.1:{http.server_port}/api/folder-heading"
            def post(body):
                return urllib.request.urlopen(urllib.request.Request(url, data=json.dumps(body).encode(), method="POST", headers={"Content-Type": "application/json"}))
            try:
                response = json.load(post({"session": "hydrant1", "heading_degrees": 270}))
                self.assertEqual(len(ids), response["count"])
                saved = json.loads(server.OUTPUT.read_text())
                self.assertEqual("keep", saved["extra"])
                self.assertEqual({"heading_degrees": 180}, saved["labels"][other])
                self.assertTrue(all(saved["labels"][key]["heading_degrees"] == 270 for key in ids))
                self.assertEqual((3, 4, "keep"), tuple(saved["labels"][ids[0]][key] for key in ("x", "y", "notes")))
                self.assertEqual("estimated", saved["labels"][ids[0]]["heading_source"])
                before = server.OUTPUT.read_bytes()
                with self.assertRaises(urllib.error.HTTPError) as invalid: post({"session": "../../etc", "heading_degrees": 270})
                invalid.exception.close()
                self.assertEqual(before, server.OUTPUT.read_bytes())
            finally:
                http.shutdown(); http.server_close(); thread.join(); server.OUTPUT = old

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
                document = json.loads(server.OUTPUT.read_text())
                document["extra_metadata"] = {"keep": True}
                document["labels"][key]["custom_field"] = "keep"
                server.OUTPUT.write_text(json.dumps(document))
                heading_body = {"id": key, "heading_degrees": 180}
                request = urllib.request.Request(root + "/api/heading", data=json.dumps(heading_body).encode(), method="POST", headers={"Content-Type": "application/json"})
                updated = json.load(urllib.request.urlopen(request))["label"]
                self.assertEqual((3, 4), (updated["x"], updated["y"]))
                self.assertEqual("test", updated["notes"])
                self.assertEqual("keep", updated["custom_field"])
                self.assertEqual(180, updated["heading_degrees"])
                self.assertEqual("estimated", updated["heading_source"])
                self.assertEqual({"keep": True}, json.loads(server.OUTPUT.read_text())["extra_metadata"])
                bad = urllib.request.Request(root + "/api/heading", data=json.dumps({"id": key, "heading_degrees": 360}).encode(), method="POST", headers={"Content-Type": "application/json"})
                with self.assertRaises(urllib.error.HTTPError) as invalid: urllib.request.urlopen(bad)
                invalid.exception.close()
                self.assertEqual(180, json.loads(server.OUTPUT.read_text())["labels"][key]["heading_degrees"])
                with self.assertRaises(urllib.error.HTTPError) as rejected:
                    urllib.request.urlopen(root + "/api/photo?id=../../etc/passwd")
                rejected.exception.close()
            finally:
                http.shutdown(); http.server_close(); thread.join(); server.OUTPUT = old


if __name__ == "__main__": unittest.main()
