#!/usr/bin/env python3
"""Convert the saved B5 sketch to an unconnected, non-navigable metric draft.

Intersections are mathematical drawing intersections only, NOT verified openings.
Door and object positions remain unconnected unless explicit access is provided;
the present converter rejects such access rather than silently losing it.
"""
import argparse
import json
import math
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
ASSETS = ROOT / 'app/src/main/assets/b5_review'
EPS = 1e-8


def cross(a, b):
    return a[0] * b[1] - a[1] * b[0]


def intersection(a, b, c, d):
    r = (b[0] - a[0], b[1] - a[1])
    s = (d[0] - c[0], d[1] - c[1])
    ca = (c[0] - a[0], c[1] - a[1])
    den = cross(r, s)
    if abs(den) < EPS:
        # Reject positive-length overlapping collinear segments; their topology is ambiguous.
        if abs(cross(ca, r)) < EPS:
            rr = r[0] ** 2 + r[1] ** 2
            if rr <= EPS:
                raise ValueError('Garis tanpa panjang')
            t0 = (ca[0] * r[0] + ca[1] * r[1]) / rr
            t1 = t0 + (s[0] * r[0] + s[1] * r[1]) / rr
            if min(1, max(t0, t1)) - max(0, min(t0, t1)) > EPS:
                raise ValueError('Garis tumpang tindih; periksa sambungannya')
        return None
    t, u = cross(ca, s) / den, cross(ca, r) / den
    if -EPS <= t <= 1 + EPS and -EPS <= u <= 1 + EPS:
        return max(0, min(1, t)), max(0, min(1, u))
    return None


def build(sketch, destinations):
    if sketch.get('schema') != 'campusnav.reference-b5' or destinations.get('schema') != 'campusnav.b5.destination-review':
        raise ValueError('Format masukan tidak cocok')
    anchors, targets = sketch['anchors'], sketch['mapPoints']
    a, b = anchors
    p, q = targets
    if (a, b, p, q) != ({'x': 524, 'y': 414}, {'x': 524, 'y': 205}, {'x': 31, 'y': 0}, {'x': 31, 'y': 26}):
        raise ValueError('Acuan berubah; hitung ulang dan periksa transformasi')
    if any(item.get('access') is not None for item in destinations['destinations']):
        raise ValueError('Garis akses ada; converter belum mendukung integrasinya')
    scale = 26 / 209

    def metric(pt):
        return {'x': 31 + (pt[0] - 524) * scale, 'y': (414 - pt[1]) * scale}

    lines = sketch['routeLines']
    ends = [((l['start']['x'], l['start']['y']), (l['end']['x'], l['end']['y'])) for l in lines]
    cuts = [{0.0, 1.0} for _ in lines]
    for i in range(len(lines)):
        for j in range(i + 1, len(lines)):
            found = intersection(*ends[i], *ends[j])
            if found:
                cuts[i].add(found[0]); cuts[j].add(found[1])
    nodes, edges, node_ids, edge_pairs = [], [], {}, set()

    def node_id(x, y):
        key = (round(x, 8), round(y, 8))
        if key not in node_ids:
            node_ids[key] = f'n{len(nodes) + 1}'
            nodes.append({'id': node_ids[key], **metric(key)})
        return node_ids[key]

    for i, ((x1, y1), (x2, y2)) in enumerate(ends):
        previous = None
        for t in sorted(cuts[i]):
            point = (x1 + t * (x2 - x1), y1 + t * (y2 - y1))
            node = node_id(*point)
            if previous and node != previous[0]:
                pair = tuple(sorted((previous[0], node)))
                if pair in edge_pairs:
                    raise ValueError('Ruas ganda')
                edge_pairs.add(pair)
                length = math.hypot(point[0] - previous[1][0], point[1] - previous[1][1]) * scale
                edges.append({'id': f'e{len(edges) + 1}', 'segmentId': lines[i]['id'], 'from': previous[0], 'to': node, 'distanceM': length, 'bidirectional': True})
            previous = (node, point)
    items = []
    for item in destinations['destinations']:
        image = item.get('image')
        items.append({'id': item['id'], 'name': item['name'], 'type': 'landmark' if item.get('kind') == 'landmark' else 'room',
                      'detectorClass': '', 'position': metric((image['x'], image['y'])) if image else None,
                      'waypointNodeId': None, 'confirmed': False,
                      'note': 'Titik visual saja; belum ada sambungan akses terverifikasi.'})
    return {'schema': 'campusnav.metric-map', 'schema_version': 1, 'name': 'B5 graph draft — bukan navigasi',
            'coordinateSystem': {'units': 'meter', 'origin': 'T1 gambar (524,414) = (31,0), sementara', 'xAxis': 'right on drawing', 'yAxis': 'up on drawing', 'northCalibrated': False},
            'navigationReady': False, 'validation': {'errors': [], 'warnings': [
                'Sambungan dari gambar belum diverifikasi sebagai jalur fisik; bukan untuk berjalan.',
                'Tidak ada akses pintu–koridor atau landmark yang terverifikasi.',
                'Skala dan orientasi menggunakan T1–T2; pengukuran independen belum ada.']},
            'stepLengthM': 0.7, 'nodes': nodes, 'edges': edges, 'items': items,
            'source': 'b5-jalur-revisi-06.json + campusnav-b5-destinasi-draft (3).json',
            'draftOnly': True}


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument('--output', type=Path, default=ASSETS / 'metric_map_draft.json')
    args = parser.parse_args()
    data = build(json.loads((ASSETS / 'sketch.json').read_text()), json.loads((ASSETS / 'destinations.json').read_text()))
    args.output.write_text(json.dumps(data, ensure_ascii=False, indent=2) + '\n')
    print(f"Draft: {len(data['nodes'])} nodes, {len(data['edges'])} edges, {len(data['items'])} items; tidak ada akses terhubung. {args.output}")


if __name__ == '__main__':
    main()
