#!/usr/bin/env python3
"""One-time export of detector output only. Excludes pose and direction fields."""
import json
from pathlib import Path

HERE = Path(__file__).resolve().parent
source = HERE.parents[1].parent / 'CampusNav_dataset_route_experiment_20261101_v2/results.json'
target = HERE / 'dataset.json'
if target.exists():
    raise SystemExit('Output sudah ada; tidak ditimpa.')
report = json.loads(source.read_text())
photos = []
for r in report['images']:
    photos.append({'image': r['image'], 'folder': r['folder'], 'preview': '/' + r['preview'],
                   'exact_duplicate_of': r.get('exact_duplicate_of'),
                   'detections': [{'class': d['class'], 'confidence': d['confidence'],
                                   'xyxy_normalized': d['xyxy_normalized']} for d in r['detections']]})
segments = [{'start': s['start'], 'end': s['end']} for s in report['map']['segments']]
rooms = [{'id': i['id'], 'name': i['name']} for i in report['map']['items'] if i['type'] == 'room']
target.write_text(json.dumps({'images': photos, 'map_segments': segments, 'rooms': rooms}, ensure_ascii=False, indent=2) + '\n')
print(f'{len(photos)} file; hasil YOLO saja: {target}')
