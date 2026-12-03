#!/usr/bin/env python3
"""Local photo-only inference; reference labels are not query pose inputs."""
import base64
import hashlib
import io
import json
import os
import re
import threading
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from urllib.parse import urlsplit

import cv2
import numpy as np
from PIL import Image, ImageOps, UnidentifiedImageError
os.environ.setdefault('YOLO_AUTOINSTALL', 'false')
from ultralytics import YOLO
import visual_localizer

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[1]
UNIVERSITY = ROOT.parent
REPORT = UNIVERSITY / 'CampusNav_dataset_route_experiment_20261101_v2'
CHECKPOINT = UNIVERSITY / 'train/runs/detect/runs/detect/runs/key_objects/yolo26n_allclass_exploratory_20261026/weights/best.pt'
EXPECTED_SHA256 = '65bc64513cd73e16b26d82c40aa7254306a28e19e7612d753fb4a6d81257a39d'
MAX_BYTES = 10 * 1024 * 1024
MAX_PIXELS = 24_000_000
LOCK = threading.Lock()
MODEL = None
DEVICE = '0'
REFERENCES = []


def load_model():
    global MODEL, REFERENCES
    if hashlib.sha256(CHECKPOINT.read_bytes()).hexdigest() != EXPECTED_SHA256:
        raise RuntimeError('Hash checkpoint tidak cocok dengan manifest aplikasi.')
    MODEL = YOLO(str(CHECKPOINT))
    cv2.setNumThreads(1)
    REFERENCES = visual_localizer.reference_bank()


def read_image(blob):
    if not blob or len(blob) > MAX_BYTES:
        raise ValueError('Ukuran foto harus antara 1 byte dan 10 MB.')
    try:
        with Image.open(io.BytesIO(blob)) as im:
            if im.format not in ('JPEG', 'PNG', 'WEBP'):
                raise ValueError('Format harus JPEG, PNG, atau WebP.')
            if im.width * im.height > MAX_PIXELS or min(im.width, im.height) <= 0:
                raise ValueError('Ukuran gambar melebihi 24 megapiksel.')
            rgb = np.array(ImageOps.exif_transpose(im).convert('RGB'))
    except (UnidentifiedImageError, OSError, Image.DecompressionBombError) as exc:
        raise ValueError('Foto tidak valid atau tidak dapat dibaca.') from exc
    return cv2.cvtColor(rgb, cv2.COLOR_RGB2BGR)


def infer(blob):
    image = read_image(blob)
    with LOCK:
        result = MODEL.predict(image, imgsz=640, conf=.35, iou=.45, rect=False,
                               device=DEVICE, verbose=False)[0]
        detections = [{'class': result.names[int(b.cls.item())],
                       'confidence': float(b.conf.item()),
                       'xyxy_normalized': [float(x) for x in b.xyxyn[0].tolist()]}
                      for b in result.boxes]
        preview = result.plot(labels=True, conf=True)
    pose = visual_localizer.localize(image, detections, REFERENCES)
    h, w = preview.shape[:2]
    scale = min(1, 1000 / max(h, w))
    if scale < 1:
        preview = cv2.resize(preview, (round(w * scale), round(h * scale)))
    ok, encoded = cv2.imencode('.jpg', preview, [int(cv2.IMWRITE_JPEG_QUALITY), 85])
    if not ok:
        raise ValueError('Gagal membuat gambar hasil.')
    return {'detections': detections, 'preview_data_url': 'data:image/jpeg;base64,' + base64.b64encode(encoded).decode('ascii'),
            **pose}


class Handler(BaseHTTPRequestHandler):
    def send_data(self, status, data, mime='application/json; charset=utf-8'):
        if isinstance(data, (dict, list)):
            data = json.dumps(data, ensure_ascii=False, allow_nan=False).encode()
        self.send_response(status)
        self.send_header('Content-Type', mime)
        self.send_header('Content-Length', str(len(data)))
        self.send_header('Cache-Control', 'no-store')
        self.send_header('X-Content-Type-Options', 'nosniff')
        self.end_headers()
        self.wfile.write(data)

    def do_GET(self):
        path = urlsplit(self.path).path
        if path in ('/', '/index.html', '/preview.html', '/app.js', '/style.css', '/dataset.json'):
            name = 'index.html' if path in ('/', '/preview.html') else path[1:]
            mime = {'index.html': 'text/html; charset=utf-8', 'app.js': 'text/javascript; charset=utf-8',
                    'style.css': 'text/css; charset=utf-8', 'dataset.json': 'application/json; charset=utf-8'}[name]
            try:
                return self.send_data(200, (HERE / name).read_bytes(), mime)
            except OSError:
                return self.send_data(404, {'error': 'File tidak tersedia.'})
        match = re.fullmatch(r'/images/(\d{3})\.jpg', path)
        if match:
            try:
                return self.send_data(200, (REPORT / 'images' / (match.group(1) + '.jpg')).read_bytes(), 'image/jpeg')
            except OSError:
                pass
        return self.send_data(404, {'error': 'Tidak ditemukan.'})

    def do_POST(self):
        if self.path not in ('/api/detect', '/api/dataset-detect'):
            return self.send_data(404, {'error': 'Tidak ditemukan.'})
        origin = self.headers.get('Origin')
        if origin and origin not in (f'http://127.0.0.1:{self.server.server_port}', f'http://localhost:{self.server.server_port}'):
            return self.send_data(403, {'error': 'Origin ditolak.'})
        try:
            size = int(self.headers.get('Content-Length', '0'))
            if size <= 0 or size > MAX_BYTES:
                raise ValueError('Ukuran foto harus antara 1 byte dan 10 MB.')
            body = self.rfile.read(size)
            if self.path == '/api/dataset-detect':
                if size > 4096: raise ValueError('Permintaan dataset terlalu besar.')
                doc = json.loads(body)
                key = doc.get('image')
                photos = json.loads((HERE / 'dataset.json').read_text())['images']
                if not isinstance(key, str) or not any(p['image'] == key for p in photos):
                    raise ValueError('Foto dataset tidak ditemukan.')
                path = (visual_localizer.DATASET / key).resolve()
                if not path.is_relative_to(visual_localizer.DATASET.resolve()) or not path.is_file():
                    raise ValueError('Foto dataset tidak tersedia.')
                body = path.read_bytes()
            self.send_data(200, infer(body))
        except (ValueError, OSError, AttributeError, cv2.error) as exc:
            self.send_data(400, {'error': str(exc)})
        except Exception:
            self.send_data(500, {'error': 'Gagal menjalankan YOLO. Periksa server lokal.'})


if __name__ == '__main__':
    import argparse
    parser = argparse.ArgumentParser()
    parser.add_argument('--port', type=int, default=8767)
    parser.add_argument('--device', default='0', help='CUDA device, or cpu')
    args = parser.parse_args()
    DEVICE = args.device
    load_model()
    server = ThreadingHTTPServer(('127.0.0.1', args.port), Handler)
    print(f'CampusNav foto saja: http://127.0.0.1:{args.port}', flush=True)
    server.serve_forever()
