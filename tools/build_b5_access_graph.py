#!/usr/bin/env python3
"""Add proposed door-access edges to a non-navigable B5 graph copy.

This is for review and graph testing only. Geometric connections are not field
validation. It never replaces the bundled legacy map or enables guidance.
"""
import json
import math
from build_b5_draft_map import ASSETS, build


def metric(point):
    return {'x': 31 + (point['x'] - 524) * 26 / 209, 'y': (414 - point['y']) * 26 / 209}


def distance(a, b):
    return math.hypot(a['x'] - b['x'], a['y'] - b['y'])


def add_access(sketch, saved, proposal_file):
    if proposal_file.get('schema') != 'campusnav.b5.access-proposals':
        raise ValueError('Skema usulan akses tidak cocok')
    graph = build(sketch, saved)
    nodes = graph['nodes']; edges = graph['edges']
    by_id = {item['id']: item for item in graph['items']}
    original = {item['id']: item for item in saved['destinations']}
    used = set()

    def node(point):
        match = next((n for n in nodes if distance(n, point) < 1e-7), None)
        if match:
            return match['id']
        ident = f'n{len(nodes) + 1}'
        nodes.append({'id': ident, **point})
        return ident

    def lookup(ident):
        return next(n for n in nodes if n['id'] == ident)

    def edge(a, b, segment):
        if a == b:
            return
        length = distance(lookup(a), lookup(b))
        if length < 1e-7:
            raise ValueError('Edge terlalu pendek')
        edges.append({'id': f'access-edge-{edge.serial}', 'segmentId': segment, 'from': a, 'to': b, 'distanceM': length, 'bidirectional': True})
        edge.serial += 1
    edge.serial = 1

    for p in proposal_file['proposals']:
        ident = p['id']
        if ident in used or ident not in by_id or original[ident].get('image') != p['door'] or by_id[ident]['type'] != 'room':
            raise ValueError(f'Usulan tidak sesuai titik asal: {ident}')
        used.add(ident)
        access = metric(p['corridor'])
        candidates = []
        for e in edges:
            if e['segmentId'] != p['lineId']:
                continue
            a, b = lookup(e['from']), lookup(e['to'])
            if abs(distance(a, access) + distance(access, b) - distance(a, b)) < 1e-6:
                candidates.append(e)
        if not candidates:
            raise ValueError(f'Akses bukan di garis yang dipilih: {ident}')
        selected = candidates[0]
        junction = node(access)
        if junction not in (selected['from'], selected['to']):
            edges.remove(selected)
            edge(selected['from'], junction, selected['segmentId'])
            edge(junction, selected['to'], selected['segmentId'])
        door = node(metric(p['door']))
        edge(junction, door, f'proposed-door-{ident}')
        item = by_id[ident]
        item.update({'waypointNodeId': door, 'waypoint': dict(item['position']), 'offsetM': 0,
                     'note': 'Akses usulan visual terpendek, disetujui pengguna tetapi belum diverifikasi di lapangan.'})
    graph['name'] = 'B5 dengan usulan akses — DRAFT, bukan navigasi'
    graph['validation']['warnings'].append('Akses pintu proyeksi terdekat belum diuji terhadap dinding, pintu atau clearance.')
    return graph


def main():
    sketch = json.loads((ASSETS / 'sketch.json').read_text())
    saved = json.loads((ASSETS / 'destinations.json').read_text())
    proposals = json.loads((ASSETS / 'access_proposals.json').read_text())
    graph = add_access(sketch, saved, proposals)
    output = ASSETS / 'metric_access_graph_draft.json'
    output.write_text(json.dumps(graph, ensure_ascii=False, indent=2) + '\n')
    print(f"{len(graph['nodes'])} node, {len(graph['edges'])} edge; {sum(x['waypointNodeId'] is not None for x in graph['items'])} usulan akses; tetap DRAFT. {output}")


if __name__ == '__main__':
    main()
