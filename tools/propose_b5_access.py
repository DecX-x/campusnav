#!/usr/bin/env python3
"""Propose, but never activate, nearest-line B5 access segments in image pixels."""
import json
import math
from html import escape
from pathlib import Path

from build_b5_draft_map import ASSETS, ROOT

OUTPUT = ROOT.parent


def project(point, start, end):
    vx, vy = end['x'] - start['x'], end['y'] - start['y']
    d = vx * vx + vy * vy
    if d == 0:
        raise ValueError('Garis koridor tanpa panjang')
    t = max(0., min(1., ((point['x'] - start['x']) * vx + (point['y'] - start['y']) * vy) / d))
    x, y = start['x'] + t * vx, start['y'] + t * vy
    return {'x': x, 'y': y}, math.hypot(point['x'] - x, point['y'] - y)


def propose(sketch, saved):
    if sketch.get('schema') != 'campusnav.reference-b5' or saved.get('schema') != 'campusnav.b5.destination-review':
        raise ValueError('Skema tidak cocok')
    lines = sketch['routeLines']
    if not lines:
        raise ValueError('Tidak ada garis koridor')
    result = []
    for item in saved['destinations']:
        if item.get('kind', 'destination') != 'destination' or not item.get('image'):
            continue
        point = item['image']
        candidates = [(distance, i, corridor) for i, line in enumerate(lines)
                      for corridor, distance in [project(point, line['start'], line['end'])]]
        candidates.sort(key=lambda value: (value[0], value[1]))
        distance, line_index, corridor = candidates[0]
        # Keep all tied segment IDs so a junction is not misrepresented as an unambiguous choice.
        ties = [lines[i]['id'] for dist, i, _ in candidates if abs(dist - distance) < 1e-7]
        result.append({'id': item['id'], 'name': item['name'], 'door': dict(point),
                       'corridor': corridor, 'distancePx': distance, 'lineId': lines[line_index]['id'],
                       'tiedLineIds': ties, 'sourceAccess': item.get('access'), 'status': 'usulan-belum-diperiksa'})
    return result


def svg_for(sketch, proposals):
    text = ['<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 733 605" width="1466" height="1210" role="img" aria-label="Usulan garis akses B5, belum diverifikasi">',
            '<rect width="733" height="605" fill="#f4f7f4"/>',
            '<text x="20" y="25" font-family="sans-serif" font-weight="bold" font-size="13">USULAN DRAFT — bukan rute berjalan / belum cek pintu</text>']
    for feature in sketch['features']:
        r = feature['rect']
        text.append(f'<rect x="{r["x"]}" y="{r["y"]}" width="{r["width"]}" height="{r["height"]}" fill="#e4ece5" stroke="#acbdb1" stroke-width="0.6"/>')
        name = escape(feature['name'][:24])
        text.append(f'<text x="{r["x"]+2}" y="{r["y"]+8}" font-family="sans-serif" font-size="6" fill="#506052">{name}</text>')
    for line in sketch['routeLines']:
        a, b = line['start'], line['end']
        text.append(f'<line x1="{a["x"]}" y1="{a["y"]}" x2="{b["x"]}" y2="{b["y"]}" stroke="#cf7918" stroke-width="2"/>')
    for number, p in enumerate(proposals, 1):
        a, b = p['corridor'], p['door']
        title = escape(f'{number}. {p["name"]} — usulan akses belum diverifikasi')
        text.append(f'<g><title>{title}</title><line x1="{a["x"]:.2f}" y1="{a["y"]:.2f}" x2="{b["x"]:.2f}" y2="{b["y"]:.2f}" stroke="#1559bd" stroke-width="2" stroke-dasharray="4 2"/><circle cx="{a["x"]:.2f}" cy="{a["y"]:.2f}" r="2.5" fill="#1559bd"/><circle cx="{b["x"]:.2f}" cy="{b["y"]:.2f}" r="5" fill="#fff" stroke="#116846" stroke-width="1.5"/><text x="{b["x"]+6:.2f}" y="{b["y"]-4:.2f}" font-family="sans-serif" font-weight="bold" font-size="8" fill="#163d2d">{number}</text></g>')
    text.append('<text x="20" y="465" font-family="sans-serif" font-size="11">Oranye: garis koridor draft · Biru putus: usulan akses terdekat · Nomor: daftar di file MD</text>')
    text.append('<text x="20" y="483" font-family="sans-serif" font-size="11">Periksa dinding, pintu, arah dan jarak di lapangan — tidak otomatis benar.</text></svg>')
    return '\n'.join(text) + '\n'


def main():
    sketch = json.loads((ASSETS / 'sketch.json').read_text())
    data = json.loads((ASSETS / 'destinations.json').read_text())
    proposals = propose(sketch, data)
    result = {'schema': 'campusnav.b5.access-proposals', 'version': 1,
              'warning': 'Usulan garis terdekat di gambar; bukan akses terverifikasi atau instruksi navigasi.',
              'sourceSketch': 'b5-jalur-revisi-06.json', 'sourceDestinations': 'campusnav-b5-destinasi-draft (3).json',
              'proposals': proposals}
    (OUTPUT / 'b5-usulan-akses-draft.json').write_text(json.dumps(result, ensure_ascii=False, indent=2) + '\n')
    (OUTPUT / 'b5-usulan-akses-draft.svg').write_text(svg_for(sketch, proposals))
    rows = ['# Usulan akses B5 — BELUM DIVERIFIKASI', '',
            'Buka `b5-usulan-akses-draft.svg`. Angka di gambar cocok dengan daftar ini. Garis biru dipilih sebagai proyeksi titik terdekat ke garis koridor di gambar; bukan bukti pintu, jarak bebas, orientasi atau akses aman.', '',
            'Periksa setiap nomor; beri tahu nomor yang salah dan posisi sambungan yang benar. Titik yang belum ditempatkan dan objek kunci tidak dibuatkan akses.', '',
            '| No. | Tujuan | ID | Usulan jarak pada gambar |', '|---:|---|---|---:|']
    for number, p in enumerate(proposals, 1):
        name = p['name'].replace('|', '\\|').replace('\n', ' ')
        rows.append(f'| {number} | {name} | `{p["id"]}` | {p["distancePx"]:.1f} px |')
    rows += ['', 'Jarak piksel bukan ukuran lapangan. JSON usulan bukan ekspor editor dan tidak mengubah graph Android, APK, titik pengguna, atau berkas asal.']
    (OUTPUT / 'b5-usulan-akses-draft.md').write_text('\n'.join(rows) + '\n')
    print(f'{len(proposals)} usulan terpisah dibuat di {OUTPUT}')


if __name__ == '__main__':
    main()
