#!/usr/bin/env python3
"""Read-only localhost server; labels stay in the browser until exported."""
import argparse
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path

HERE = Path(__file__).resolve().parent
MAP = HERE.parents[1] / 'app/src/main/assets/object_depth/map.json'
FILES = {'/': ('index.html', 'text/html'), '/app.js': ('app.js', 'text/javascript'),
         '/style.css': ('style.css', 'text/css')}

class Handler(BaseHTTPRequestHandler):
    def do_GET(self):
        route = self.path.split('?', 1)[0]
        if route == '/map.json':
            file, mime = MAP, 'application/json'
        elif route in FILES:
            name, mime = FILES[route]; file = HERE / name
        else:
            self.send_error(404); return
        try:
            data = file.read_bytes()
        except OSError:
            self.send_error(500); return
        self.send_response(200)
        self.send_header('Content-Type', mime + '; charset=utf-8')
        self.send_header('Cache-Control', 'no-store')
        self.send_header('X-Content-Type-Options', 'nosniff')
        self.send_header('Content-Length', str(len(data)))
        self.end_headers(); self.wfile.write(data)

if __name__ == '__main__':
    parser = argparse.ArgumentParser()
    parser.add_argument('--port', type=int, default=5175)
    args = parser.parse_args()
    print(f'Room Labeler: http://127.0.0.1:{args.port}', flush=True)
    ThreadingHTTPServer(('127.0.0.1', args.port), Handler).serve_forever()
