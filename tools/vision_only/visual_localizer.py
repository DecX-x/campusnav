"""Photo-only *experimental* corridor hypothesis, not a camera pose solver.

ORB retrieves reference photos whose human direction labels act as a rough
proxy for query direction. The retrieved direction is not measured query pose.
No query identifier, query coordinates or query direction are accepted.
"""
import importlib.util
import json
import math
from pathlib import Path

import cv2
import numpy as np

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[1]
ASSETS = ROOT / 'app/src/main/assets/object_depth'
DATASET = ROOT.parent / 'ta/dataset'
LABELS = ROOT / 'tools/pose_labeler/pose_annotations.json'
spec = importlib.util.spec_from_file_location('offline_corridor', ROOT / 'tools/evaluate_dataset_routes.py')
corridor = importlib.util.module_from_spec(spec)
spec.loader.exec_module(corridor)


def features(image):
    gray = cv2.cvtColor(image, cv2.COLOR_BGR2GRAY) if image.ndim == 3 else image
    h, w = gray.shape
    scale = min(1., 1024 / max(h, w))
    if scale < 1:
        gray = cv2.resize(gray, (round(w * scale), round(h * scale)), interpolation=cv2.INTER_AREA)
    return cv2.ORB_create(nfeatures=1800).detectAndCompute(gray, None)


def reference_bank():
    labels = json.loads(LABELS.read_text())['labels']
    refs = []
    for key, value in sorted(labels.items()):
        heading = value.get('heading_degrees')
        path = (DATASET / key).resolve()
        if not path.is_relative_to(DATASET.resolve()) or not path.is_file(): continue
        if isinstance(heading, bool) or not isinstance(heading, (int, float)) or not math.isfinite(heading) or not 0 <= heading < 360: continue
        image = cv2.imread(str(path))
        if image is None: continue
        keys, desc = features(image)
        if desc is not None and len(desc) >= 2:
            refs.append({'id': key, 'heading': float(heading), 'keys': keys, 'desc': desc})
    return refs


def reference_direction(image, refs, excluded_folders=()):
    keys, desc = features(image)
    if desc is None or len(desc) < 2:
        return None, {'reason': 'Fitur visual foto tidak cukup.', 'references': len(refs)}
    found = []
    matcher = cv2.BFMatcher(cv2.NORM_HAMMING)
    for ref in refs:
        if ref['id'].split('/')[0] in excluded_folders: continue
        pairs = matcher.knnMatch(desc, ref['desc'], k=2)
        good = [pair[0] for pair in pairs if len(pair) == 2 and pair[0].distance < .75 * pair[1].distance]
        if len(good) < 20: continue
        a = np.float32([keys[m.queryIdx].pt for m in good]).reshape(-1, 1, 2)
        b = np.float32([ref['keys'][m.trainIdx].pt for m in good]).reshape(-1, 1, 2)
        _, mask = cv2.findHomography(a, b, cv2.RANSAC, 4.)
        inliers = int(mask.sum()) if mask is not None else 0
        if inliers >= 20 and inliers / len(good) >= .4:
            found.append({'id': ref['id'], 'heading': ref['heading'], 'inliers': inliers, 'matches': len(good)})
    found.sort(key=lambda r: r['inliers'], reverse=True)
    if not found:
        return None, {'reason': 'Tidak ada referensi visual yang cukup cocok.', 'references': len(refs)}
    best = found[0]
    conflicting = next((r for r in found if r['heading'] != best['heading'] and r['inliers'] >= .6 * best['inliers']), None)
    if conflicting:
        return None, {'reason': 'Referensi visual dengan arah berbeda sama-sama cocok.', 'best': best, 'conflict': conflicting}
    return best['heading'], {'best': best, 'references': len(refs),
        'warning': 'Arah berasal dari label referensi visual sebagai asumsi, bukan orientasi query yang diukur. Ambang belum tervalidasi.'}


def localize(image, detections, refs, excluded_folders=()):
    heading, visual = reference_direction(image, refs, excluded_folders)
    if heading is None:
        return {'position': None, 'reason': visual['reason'], 'visual_reference': visual, 'rooms': []}
    m = json.loads((ASSETS / 'map.json').read_text())
    profiles = json.loads((ASSETS / 'range_profiles.json').read_text())['profiles']
    h, w = image.shape[:2]
    pos, status, meta = corridor.estimate_pose(m, profiles, detections, heading, w, h)
    if pos is not None and meta:
        # Reject branch-sensitive solutions: if plausible range perturbations
        # change uniqueness or move the pose by >1m, do not hide that instability.
        # This is a heuristic sensitivity screen, not a confidence interval.
        profile = next((p for p in profiles if p['label'] == detections[0]['class']), None) if len(detections) == 1 else None
        item = next((i for i in m['items'] if i['id'] == meta['landmark_id']), None)
        if profile and item:
            error = profile.get('featureSelectionLooMaeM', {}).get(profile['feature'])
            if isinstance(error, (int, float)) and error > 0:
                radius = meta['range_m']; xy = item['position']; landmark = (xy['x'], xy['y'])
                for varied in (radius - error, radius + error):
                    alternatives = corridor.candidates(m, landmark, varied, heading) if varied > 0 else []
                    if len(alternatives) != 1 or corridor.dist(pos, alternatives[0]) > 1.:
                        return {'position': None, 'reason': 'Hasil terlalu sensitif terhadap perkiraan jarak; posisi tidak dipastikan.',
                                'visual_reference': visual, 'experiment': meta, 'rooms': []}
    return {'position': list(pos) if pos else None, 'reason': status, 'visual_reference': visual,
            'experiment': meta, 'rooms': corridor.routes(m, pos) if pos else [],
            'warning': 'Hipotesis eksperimen, bukan pose terukur: arah referensi diasumsikan, denah/landmark/jarak belum tervalidasi. Bukan navigasi.'}
