#!/usr/bin/env python3
"""Export ORB reference descriptors and estimated headings, never query poses.

Run with the same Python environment as the website from tools/vision_only.
Output is reproducible from the existing dataset and pose annotations.
"""
import base64
import gzip
import json
import visual_localizer as v

refs = v.reference_bank()
records = []
for ref in refs:
    records.append({
        'id': ref['id'], 'heading': ref['heading'],
        'points': [[round(k.pt[0], 3), round(k.pt[1], 3)] for k in ref['keys']],
        'descriptors': base64.b64encode(ref['desc'].tobytes()).decode('ascii'),
    })
output = v.ASSETS / 'visual_references.json.gz'
if output.exists():
    raise SystemExit(f'Refusing to overwrite {output}')
with output.open('wb') as f:
    with gzip.GzipFile(filename='', mode='wb', fileobj=f, mtime=0) as compressed:
        compressed.write(json.dumps({'schema': 1, 'references': records}, separators=(',', ':')).encode())
print(f'{len(records)} references -> {output}')
