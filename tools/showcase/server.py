#!/usr/bin/env python3
"""Local, read-only showcase API. Matches are reference retrieval, not pose."""
import json
import importlib.util
import math
from functools import lru_cache
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from urllib.parse import parse_qs, urlparse

import cv2
import numpy as np

HERE = Path(__file__).resolve().parent
spec = importlib.util.spec_from_file_location('pose_labeler_server', HERE.parent / 'pose_labeler' / 'server.py')
labels = importlib.util.module_from_spec(spec)
spec.loader.exec_module(labels)

MAX_BYTES = 10 * 1024 * 1024


def feature_image(image):
    if image is None or image.ndim != 2 or image.size > 40_000_000:
        raise ValueError('Gambar tidak valid atau terlalu besar.')
    h, w = image.shape
    scale = min(1, 1024 / max(h, w))
    if scale < 1:
        image = cv2.resize(image, (round(w * scale), round(h * scale)), interpolation=cv2.INTER_AREA)
    return cv2.ORB_create(nfeatures=1800).detectAndCompute(image, None)


@lru_cache(maxsize=512)
def reference_features(key):
    return feature_image(cv2.imread(str(labels.DATASET / key), cv2.IMREAD_GRAYSCALE))


def match_upload(blob):
    image = cv2.imdecode(np.frombuffer(blob, dtype=np.uint8), cv2.IMREAD_GRAYSCALE)
    query = feature_image(image)
    if query[1] is None or len(query[1]) < 2:
        return {'candidates': [], 'references': 0}
    candidates = []
    valid_ids = labels.inventory_ids()
    count = 0
    for key, label in labels.load_labels().items():
        heading = label.get('heading_degrees') if isinstance(label, dict) else None
        if key not in valid_ids or isinstance(heading, bool) or not isinstance(heading, (float, int)) or not math.isfinite(heading) or not 0 <= heading < 360:
            continue
        count += 1
        try:
            rk, rd = reference_features(key)
            if rd is None or len(rd) < 2:
                continue
            pairs = cv2.BFMatcher(cv2.NORM_HAMMING).knnMatch(query[1], rd, k=2)
            good = [p[0] for p in pairs if len(p) == 2 and p[0].distance < .75 * p[1].distance]
            if len(good) < 8:
                continue
            a = np.float32([query[0][m.queryIdx].pt for m in good]).reshape(-1, 1, 2)
            b = np.float32([rk[m.trainIdx].pt for m in good]).reshape(-1, 1, 2)
            _, mask = cv2.findHomography(a, b, cv2.RANSAC, 4.0)
            inliers = int(mask.sum()) if mask is not None else 0
            if inliers >= 8:
                candidates.append({'id': key, 'folder': key.split('/')[0], 'reference_heading': heading,
                                   'heading_source': label.get('heading_source', 'unknown'), 'inliers': inliers})
        except (ValueError, cv2.error):
            continue
    candidates.sort(key=lambda c: c['inliers'], reverse=True)
    return {'candidates': candidates[:5], 'references': count}


class Handler(BaseHTTPRequestHandler):
    def send(self, status, content, mime='application/json; charset=utf-8'):
        if isinstance(content, (dict, list)):
            content = json.dumps(content, ensure_ascii=False, allow_nan=False).encode()
        self.send_response(status)
        self.send_header('Content-Type', mime)
        self.send_header('Cache-Control', 'no-store')
        self.send_header('X-Content-Type-Options', 'nosniff')
        self.send_header('Content-Length', str(len(content)))
        self.end_headers()
        self.wfile.write(content)

    def do_GET(self):
        route = urlparse(self.path)
        try:
            if route.path == '/api/map':
                data = json.loads(labels.MAP.read_text())
                self.send(200, data)
            elif route.path == '/api/photo':
                key = parse_qs(route.query).get('id', [''])[0]
                if key not in labels.inventory_ids():
                    return self.send(404, {'error': 'Foto tidak ditemukan.'})
                self.send(200, (labels.DATASET / key).read_bytes(), 'image/jpeg')
            elif route.path in ('/', '/index.html', '/app.js', '/style.css'):
                name = 'index.html' if route.path == '/' else route.path[1:]
                mime = {'index.html': 'text/html; charset=utf-8', 'app.js': 'text/javascript; charset=utf-8', 'style.css': 'text/css; charset=utf-8'}[name]
                self.send(200, (HERE / name).read_bytes(), mime)
            else:
                self.send(404, {'error': 'Tidak ditemukan.'})
        except (OSError, ValueError) as exc:
            self.send(500, {'error': str(exc)})

    def do_POST(self):
        if self.path != '/api/match':
            return self.send(404, {'error': 'Tidak ditemukan.'})
        origin = self.headers.get('Origin')
        if origin and origin not in (f'http://127.0.0.1:{self.server.server_port}', f'http://localhost:{self.server.server_port}'):
            return self.send(403, {'error': 'Origin ditolak.'})
        try:
            size = int(self.headers.get('Content-Length', '0'))
            if size <= 0 or size > MAX_BYTES:
                raise ValueError('Ukuran gambar harus di bawah 10 MB.')
            self.send(200, match_upload(self.rfile.read(size)))
        except (ValueError, OSError, cv2.error) as exc:
            self.send(400, {'error': str(exc)})


if __name__ == '__main__':
    import argparse
    parser = argparse.ArgumentParser()
    parser.add_argument('--port', type=int, default=8766)
    args = parser.parse_args()
    http = ThreadingHTTPServer(('127.0.0.1', args.port), Handler)
    print(f'CampusNav showcase: http://127.0.0.1:{http.server_port}', flush=True)
    http.serve_forever()
