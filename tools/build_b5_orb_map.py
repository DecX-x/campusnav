#!/usr/bin/env python3
"""Bind existing landmark classes to B5 positions for ORB localization experiments."""
import copy
import json
from pathlib import Path
from build_b5_draft_map import ASSETS

OBJECT_ASSETS = ASSETS.parent / 'object_depth'

# Key objects added on the B5 review page (not in the legacy map). Explicit manual mapping:
# page custom ID -> (stable map ID, expected page name, YOLO class). The ID matches the
# ORB reference session name so VisualReferenceLocalizer can bind it.
NEW_LANDMARKS = {
    'custom-9f3714e2-6388-4e31-ac19-6419fecf3f1a': ('kursib', 'kursi B', 'kursi'),  # added 2026-11-12
}


def make_map(draft, legacy, profiles):
    result = copy.deepcopy(draft)
    previous = {p['id']: p for p in legacy['items'] if p['type'] == 'landmark'}
    labels = {p['label'] for p in profiles['profiles']}
    landmarks = [p for p in result['items'] if p['type'] == 'landmark']
    added = [p for p in landmarks if p['id'] in NEW_LANDMARKS]
    landmarks = [p for p in landmarks if p['id'] not in NEW_LANDMARKS]
    if {p['id'] for p in landmarks} != set(previous):
        raise ValueError('ID landmark B5 tidak identik dengan peta lama; perlu pemetaan manual')
    for item in added:
        new_id, name, label = NEW_LANDMARKS[item['id']]
        if item['name'] != name or item['position'] is None or label not in labels:
            raise ValueError('Objek kunci baru berubah nama/posisi atau kelasnya tanpa profil jarak')
        if any(p['id'] == new_id for p in result['items']):
            raise ValueError(f'ID {new_id} sudah dipakai')
        item['id'] = new_id
        item['detectorClass'] = label
        item['note'] = 'Objek kunci baru dari halaman tinjau B5 (2026-11-12); kelas ditetapkan manual. Posisi, identitas dan arah referensi belum diuji di lapangan.'
    for item in landmarks:
        old = previous[item['id']]
        if old['name'] != item['name'] or item['position'] is None:
            raise ValueError('Identitas/nama/posisi landmark berubah; perlu pemeriksaan')
        label = old.get('detectorClass') or (item['id'] if item['id'] in labels else '')
        if label not in labels:
            raise ValueError('Kelas landmark tidak punya profil jarak')
        item['detectorClass'] = label
        item['note'] = 'Kelas dari peta/profil lama; posisi dari titik B5. Identitas, akurasi dan referensi arah belum diuji di lapangan.'
    result['name'] = 'B5 · lokalisasi ORB eksperimen'
    result['validation']['warnings'].append('Referensi visual lama diasumsikan memakai orientasi sumbu gambar B5 yang sama; belum divalidasi di lapangan.')
    result['navigationReady'] = False
    return result


def main():
    load = lambda path: json.loads(Path(path).read_text())
    graph = make_map(load(ASSETS / 'metric_map_draft.json'), load(OBJECT_ASSETS / 'map.json'), load(OBJECT_ASSETS / 'range_profiles.json'))
    path = ASSETS / 'metric_orb_localization_draft.json'
    path.write_text(json.dumps(graph, ensure_ascii=False, indent=2) + '\n')
    print(f'{len([p for p in graph["items"] if p["type"] == "landmark"])} landmark dipetakan. {path}')


if __name__ == '__main__': main()
