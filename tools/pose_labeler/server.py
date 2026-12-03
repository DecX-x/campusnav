#!/usr/bin/env python3
"""Local-only editor for camera pose labels; never modifies the source dataset."""
import argparse
import json
import math
import os
import threading
from functools import lru_cache
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from urllib.parse import parse_qs, urlparse

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[2]
DATASET = ROOT / "ta" / "dataset"
MAP = ROOT / "ta-object-depth" / "app/src/main/assets/object_depth/map.json"
OUTPUT = HERE / "pose_annotations.json"
WRITE_LOCK = threading.Lock()


@lru_cache(maxsize=1)
def inventory():
    # Keep object annotations when present, but also expose unannotated frames.
    items = {}
    for source in sorted(DATASET.glob("*/landmarks.json")):
        for obj in json.loads(source.read_text()).get("objects", []):
            image = (source.parent / obj.get("image", "")).resolve()
            if not image.is_relative_to(DATASET.resolve()) or not image.is_file():
                continue
            key = str(image.relative_to(DATASET.resolve()))
            items.setdefault(key, {"id": key, "session": source.parent.name,
                                  "class": obj.get("label", ""), "bbox": obj.get("bbox"),
                                  "distance_m": obj.get("distance_m"), "object_id": obj.get("id", "")})
    for source in sorted(DATASET.glob("*/frames/*.jpg")):
        image = source.resolve()
        if not image.is_relative_to(DATASET.resolve()) or not image.is_file(): continue
        key = str(image.relative_to(DATASET.resolve()))
        items.setdefault(key, {"id": key, "session": source.parent.parent.name,
                              "class": "", "bbox": None, "distance_m": None, "object_id": ""})
    return sorted(items.values(), key=lambda item: item["id"])


@lru_cache(maxsize=1)
def inventory_ids():
    return {item["id"] for item in inventory()}


def load_document():
    if not OUTPUT.exists():
        return {"schema": "campusnav.photo-pose-labels.v1", "coordinate_system": "map x right, y up; heading 0 right, 90 up, 180 left, 270 down", "labels": {}}
    data = json.loads(OUTPUT.read_text())
    if data.get("schema") != "campusnav.photo-pose-labels.v1" or not isinstance(data.get("labels"), dict):
        raise ValueError("File anotasi tidak sesuai skema; tidak ditimpa.")
    return data


def load_labels():
    return load_document()["labels"]


def validate(value):
    if not isinstance(value, dict):
        raise ValueError("Data harus berupa objek JSON.")
    confidence = value.get("source")
    if confidence not in ("measured", "estimated", "unknown"):
        raise ValueError("Pilih sumber posisi: diukur, perkiraan, atau belum diketahui.")
    def number(key):
        val = value.get(key)
        if val is None or val == "": return None
        if isinstance(val, bool) or not isinstance(val, (int, float)) or not math.isfinite(val):
            raise ValueError(f"{key} harus angka yang valid.")
        return float(val)
    x, y, heading = number("x"), number("y"), number("heading_degrees")
    if heading is not None and not 0 <= heading < 360:
        raise ValueError("Arah harus dari 0 sampai kurang dari 360 derajat.")
    if (x is None) != (y is None): raise ValueError("Isi X dan Y bersama, atau kosongkan keduanya.")
    notes = value.get("notes", "")
    if not isinstance(notes, str) or len(notes) > 1000: raise ValueError("Catatan terlalu panjang.")
    position_source = value.get("position_source", "unknown")
    heading_source = value.get("heading_source", "unknown")
    if position_source not in ("measured", "estimated", "unknown") or heading_source not in ("measured", "estimated", "unknown"):
        raise ValueError("Sumber posisi atau arah tidak valid.")
    if x is None and position_source != "unknown": raise ValueError("Sumber posisi harus belum diketahui jika koordinat kosong.")
    if heading is None and heading_source != "unknown": raise ValueError("Sumber arah harus belum diketahui jika arah kosong.")
    if "position_source" in value and x is not None and position_source == "unknown": raise ValueError("Pilih sumber posisi untuk koordinat yang diisi.")
    if "heading_source" in value and heading is not None and heading_source == "unknown": raise ValueError("Pilih sumber arah untuk sudut yang diisi.")
    return {"x": x, "y": y, "heading_degrees": heading, "source": confidence,
            "position_source": position_source, "heading_source": heading_source, "notes": notes.strip()}


class Handler(BaseHTTPRequestHandler):
    def send(self, status, data, mime="application/json; charset=utf-8"):
        if isinstance(data, (dict, list)): data = json.dumps(data, ensure_ascii=False, allow_nan=False).encode()
        self.send_response(status)
        self.send_header("Content-Type", mime)
        self.send_header("Cache-Control", "no-store")
        self.send_header("X-Content-Type-Options", "nosniff")
        self.send_header("Content-Length", str(len(data)))
        self.end_headers()
        self.wfile.write(data)

    def do_GET(self):
        route = urlparse(self.path)
        try:
            if route.path == "/api/data":
                self.send(200, {"photos": inventory(), "labels": load_labels(), "map": json.loads(MAP.read_text())})
            elif route.path == "/api/photo":
                key = parse_qs(route.query).get("id", [""])[0]
                if key not in inventory_ids(): return self.send(404, {"error": "Foto tidak ditemukan."})
                self.send(200, (DATASET / key).read_bytes(), "image/jpeg")
            elif route.path in ("/", "/index.html", "/app.js", "/style.css"):
                name = "index.html" if route.path == "/" else route.path[1:]
                content = (HERE / name).read_bytes()
                self.send(200, content, {"index.html": "text/html; charset=utf-8", "app.js": "text/javascript; charset=utf-8", "style.css": "text/css; charset=utf-8"}[name])
            else: self.send(404, {"error": "Tidak ditemukan."})
        except (OSError, ValueError, json.JSONDecodeError) as exc:
            self.send(500, {"error": str(exc)})

    def do_POST(self):
        if self.path not in ("/api/label", "/api/heading", "/api/folder-heading"): return self.send(404, {"error": "Tidak ditemukan."})
        origin = self.headers.get("Origin")
        if origin and origin not in (f"http://127.0.0.1:{self.server.server_port}", f"http://localhost:{self.server.server_port}"):
            return self.send(403, {"error": "Origin ditolak."})
        try:
            size = int(self.headers.get("Content-Length", "0"))
            if size <= 0 or size > 8192: raise ValueError("Ukuran permintaan tidak valid.")
            body = json.loads(self.rfile.read(size))
            if self.path == "/api/folder-heading":
                session = body.get("session")
                keys = [item["id"] for item in inventory() if item["session"] == session]
                if not isinstance(session, str) or not keys: raise ValueError("Folder tidak ditemukan.")
            else:
                key = body.get("id")
                if key not in inventory_ids(): raise ValueError("Foto tidak ditemukan.")
            if self.path in ("/api/heading", "/api/folder-heading"):
                heading = body.get("heading_degrees")
                if isinstance(heading, bool) or not isinstance(heading, (int, float)) or not math.isfinite(heading) or not 0 <= heading < 360:
                    raise ValueError("Pilih arah yang valid dari 0 sampai kurang dari 360 derajat.")
            else:
                label = validate(body.get("label"))
            with WRITE_LOCK:
                document = load_document()
                labels = document["labels"]
                if self.path in ("/api/heading", "/api/folder-heading"):
                    updates = {}
                    for image_id in (keys if self.path == "/api/folder-heading" else [key]):
                        existing = labels.get(image_id)
                        if existing is not None and not isinstance(existing, dict): raise ValueError("Label lama tidak valid; tidak ditimpa.")
                        updated = dict(existing) if existing is not None else {
                            "x": None, "y": None, "source": "unknown", "position_source": "unknown", "notes": ""}
                        if updated.get("heading_degrees") != heading or updated.get("heading_source") not in ("measured", "estimated"):
                            # Folder-level direction is an annotation, not a surveyed measurement.
                            updated["heading_source"] = "estimated"
                        updated["heading_degrees"] = float(heading)
                        updates[image_id] = updated
                    labels.update(updates)
                else:
                    labels[key] = label
                temp = OUTPUT.with_suffix(".tmp")
                temp.write_text(json.dumps(document, indent=2, ensure_ascii=False, allow_nan=False) + "\n")
                os.replace(temp, OUTPUT)
            if self.path == "/api/folder-heading":
                self.send(200, {"ok": True, "session": session, "count": len(updates), "labels": updates})
            else:
                self.send(200, {"ok": True, "label": updates[key] if self.path == "/api/heading" else label})
        except (OSError, ValueError, json.JSONDecodeError, AttributeError) as exc:
            self.send(400, {"error": str(exc)})


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--port", type=int, default=8765)
    args = parser.parse_args()
    server = ThreadingHTTPServer(("127.0.0.1", args.port), Handler)
    print(f"CampusNav Label Foto: http://127.0.0.1:{server.server_port}", flush=True)
    server.serve_forever()
