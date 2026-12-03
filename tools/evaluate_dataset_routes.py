#!/usr/bin/env python3
"""Offline diagnostic, NOT navigation. Reimplements the Android corridor experiment in Python.

Human heading and draft class-to-landmark association are inputs, not camera-only pose.
No route or accuracy from this tool is validated for real-world use.
"""
import argparse
import csv
import hashlib
import heapq
import json
import math
import sys
from collections import Counter
from datetime import datetime
from pathlib import Path

import cv2
import numpy as np

ROOT = Path(__file__).resolve().parents[1]
UNIVERSITY = ROOT.parent
ASSETS = ROOT / 'app/src/main/assets/object_depth'
sys.path.insert(0, str(ROOT / 'tools/pose_labeler'))
import server as labeler


def dist(a, b):
    return math.hypot(a[0]-b[0], a[1]-b[1])


def candidates(m, landmark, radius, heading):
    nodes = {n['id']: (n['x'], n['y']) for n in m['nodes']}
    theta = math.radians(heading)
    fx, fy = math.cos(theta), math.sin(theta)
    out = []
    for edge in m['edges']:
        a, b = nodes[edge['from']], nodes[edge['to']]
        dx, dy = b[0]-a[0], b[1]-a[1]
        ax, ay = a[0]-landmark[0], a[1]-landmark[1]
        aa, bb, cc = dx*dx+dy*dy, 2*(ax*dx+ay*dy), ax*ax+ay*ay-radius*radius
        if aa <= 1e-12: continue
        disc = bb*bb-4*aa*cc
        if disc < -1e-8: continue
        root = math.sqrt(max(0, disc))
        for t in [(-bb-root)/(2*aa), (-bb+root)/(2*aa)]:
            if t < -1e-8 or t > 1+1e-8: continue
            t = max(0, min(1, t))
            p = (a[0]+t*dx, a[1]+t*dy)
            if ((landmark[0]-p[0])*fx+(landmark[1]-p[1])*fy)/radius <= 1e-6: continue
            if all(dist(p, q) >= 1e-5 for q in out): out.append(p)
    return out


def estimate_pose(m, profiles, detections, heading, width, height):
    """Mirror experimental class association, crop assumption and circle/edge solver."""
    if heading is None: return None, 'Arah manual belum tersedia', None
    visible = [d for d in detections if d['confidence'] >= .35]
    profile_by_class = {p['label']: p for p in profiles}
    mapped = []
    for item in m['items']:
        if item['type'] != 'landmark' or not item.get('position'): continue
        label = item.get('detectorClass') or (item['id'] if item['id'] in profile_by_class else '')
        if label and any(d['class'] == label for d in visible): mapped.append((item, label))
    if len(mapped) != 1: return None, f'Asosiasi landmark ambigu/tidak ada ({len(mapped)} kandidat)', None
    item, label = mapped[0]
    boxes = [d for d in visible if d['class'] == label]
    if len(boxes) != 1: return None, f'Deteksi {label} ambigu ({len(boxes)} objek)', None
    profile = profile_by_class.get(label)
    if not profile: return None, 'Profil jarak tidak tersedia', None
    left, top, right, bottom = boxes[0]['xyxy_normalized']
    if left <= .005 or top <= .005 or right >= .995 or bottom >= .995: return None, 'Bounding box terpotong', None
    ref = profile.get('sourceAspectRatios', [])
    if len(ref) != 1: return None, 'Rasio referensi tidak tersedia', None
    aspect = width/height
    sx, sy = 1., 1.
    if abs(aspect-ref[0]) > .02:
        if aspect < ref[0]: sx = aspect/ref[0]
        else: sy = ref[0]/aspect
    # No EXIF focal/zoom passed: assumes reference lens and 1x, as the Android experiment does for missing metadata.
    left, right = .5+(left-.5)*sx, .5+(right-.5)*sx
    top, bottom = .5+(top-.5)*sy, .5+(bottom-.5)*sy
    if left <= .005 or top <= .005 or right >= .995 or bottom >= .995: return None, 'Bbox setelah normalisasi terpotong', None
    w, h = right-left, bottom-top
    value = {'height': h, 'width': w, 'sqrt_area': math.sqrt(w*h)}[profile['feature']]
    r = profile['coefficient']/value
    if not .5*profile['minDistanceM'] <= r <= 2*profile['maxDistanceM']:
        return None, 'Jarak di luar batas ekstrapolasi eksperimen', None
    extrapolated = not(profile['minFeature'] <= value <= profile['maxFeature'] and profile['minDistanceM'] <= r <= profile['maxDistanceM'])
    xy = item['position']; matches = candidates(m, (xy['x'], xy['y']), r, heading)
    meta = {'landmark': item['name'], 'landmark_id': item['id'], 'range_m': r,
            'range_extrapolated': extrapolated, 'candidate_count': len(matches)}
    if len(matches) != 1: return None, f'Posisi koridor ambigu/tidak ada ({len(matches)} kandidat)', meta
    return matches[0], 'Estimasi eksperimen; belum tervalidasi', meta


def routes(m, pos):
    nodes = {n['id']: (n['x'], n['y']) for n in m['nodes']}
    nearest = None
    for edge in m['edges']:
        a, b = nodes[edge['from']], nodes[edge['to']]
        dx, dy = b[0]-a[0], b[1]-a[1]
        t = max(0, min(1, ((pos[0]-a[0])*dx+(pos[1]-a[1])*dy)/(dx*dx+dy*dy)))
        p = (a[0]+t*dx, a[1]+t*dy)
        if nearest is None or dist(pos,p) < nearest[0]: nearest = (dist(pos,p), edge, p)
    offset, edge, p = nearest
    graph = {key: [] for key in nodes}
    for e in m['edges']:
        graph[e['from']].append((e['to'],e['distanceM']))
        if e.get('bidirectional'): graph[e['to']].append((e['from'],e['distanceM']))
    graph['origin'] = [(edge['from'],dist(p,nodes[edge['from']])),(edge['to'],dist(p,nodes[edge['to']]))]
    costs, prev, queue = {'origin':0.}, {}, [(0.,'origin')]
    while queue:
        cost, u = heapq.heappop(queue)
        if cost > costs[u]: continue
        for v, d in graph[u]:
            if cost+d < costs.get(v, float('inf')):
                costs[v] = cost+d; prev[v] = u; heapq.heappush(queue,(cost+d,v))
    result = []
    for room in [i for i in m['items'] if i['type']=='room']:
        target = room.get('waypointNodeId')
        row = {'id':room['id'],'name':room['name'],'steps':None,'distance_m':None,'path':[], 'status':'Waypoint belum tersedia'}
        if target and target in costs:
            ids = [target]
            while ids[0] != 'origin': ids.insert(0,prev[ids[0]])
            distance = costs[target]+offset
            row.update(distance_m=round(distance, 3), steps=math.ceil(distance/m['stepLengthM']),
                       path=[list(pos),list(p)]+[list(nodes[i]) for i in ids if i != 'origin'], status='simulasi draft')
        result.append(row)
    return result


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument('--checkpoint', type=Path, required=True)
    ap.add_argument('--out', type=Path, required=True)
    ap.add_argument('--device', default='0')
    args = ap.parse_args()
    if args.out.exists(): raise SystemExit('Output sudah ada; tidak ditimpa.')
    from ultralytics import YOLO
    m = json.loads((ASSETS/'map.json').read_text())
    profiles = json.loads((ASSETS/'range_profiles.json').read_text())['profiles']
    annotations = labeler.load_labels()
    known = {p['id']:p for p in labeler.inventory() if not p['session'].lower().startswith('data_batch')}
    # The labeler inventories frames; include original images too. Resolve labels
    # for exact byte duplicates only, never transfer them by visual similarity.
    digest_refs = {}
    for key in known:
        digest = hashlib.sha256((labeler.DATASET/key).read_bytes()).hexdigest()
        if key in annotations: digest_refs.setdefault(digest, []).append(key)
    for image in sorted(labeler.DATASET.rglob('*')):
        if not image.is_file() or image.suffix.lower() not in ('.jpg','.jpeg','.png','.webp'): continue
        relative = image.relative_to(labeler.DATASET)
        if len(relative.parts) < 2 or relative.parts[0].lower().startswith('data_batch'): continue
        key = relative.as_posix()
        if key not in known:
            digest = hashlib.sha256(image.read_bytes()).hexdigest()
            refs = digest_refs.get(digest,[])
            values = {(annotations[r].get('heading_degrees'), annotations[r].get('heading_source')) for r in refs}
            duplicate = refs[0] if len(values)==1 else None
            known[key] = {'id':key,'session':relative.parts[0],'class':'','exact_duplicate_of':duplicate}
    photos = sorted(known.values(), key=lambda p:p['id'])
    model = YOLO(str(args.checkpoint))
    args.out.mkdir(parents=True)
    (args.out/'images').mkdir()
    rows = []
    for index, photo in enumerate(photos):
        image = labeler.DATASET / photo['id']
        prediction = model.predict(str(image), imgsz=640, conf=.35, iou=.45, rect=False, device=args.device, verbose=False)[0]
        h,w = prediction.orig_shape
        detections=[]
        for b in prediction.boxes:
            x1,y1,x2,y2 = map(float,b.xyxy[0].tolist())
            detections.append({'class':model.names[int(b.cls.item())], 'confidence':float(b.conf.item()),
                'xyxy_normalized':[x1/w,y1/h,x2/w,y2/h]})
        annotation = annotations.get(photo['id'],{})
        if not annotation and photo.get('exact_duplicate_of'): annotation = annotations[photo['exact_duplicate_of']]
        heading = annotation.get('heading_degrees')
        pos, status, meta = estimate_pose(m,profiles,detections,heading,w,h)
        allrooms = routes(m,pos) if pos else [{'id':i['id'],'name':i['name'],'steps':None,'distance_m':None,'path':[],'status':'Posisi kamera belum tersedia' if i.get('waypointNodeId') else 'Waypoint belum tersedia'} for i in m['items'] if i['type']=='room']
        # Save annotated previews only in new output; never alter dataset.
        preview = prediction.plot(labels=True, conf=True)
        scale = min(1, 900/max(h,w)); preview = cv2.resize(preview,(round(w*scale),round(h*scale))) if scale<1 else preview
        filename = f'{index:03d}.jpg'
        if not cv2.imwrite(str(args.out/'images'/filename),preview,[int(cv2.IMWRITE_JPEG_QUALITY),85]): raise RuntimeError('Gagal menyimpan preview')
        rows.append({'image':photo['id'],'folder':photo['session'],'preview':'images/'+filename,'heading_degrees':heading,
                     'heading_source':annotation.get('heading_source','unknown'), 'exact_duplicate_of':photo.get('exact_duplicate_of'),
                     'ground_truth_object_class':photo['class'] or None,'detections':detections,'position':list(pos) if pos else None,
                     'position_status':status,'experiment':meta,'rooms':allrooms})
        print(f'{index+1}/{len(photos)} {photo["id"]}: {len(detections)} deteksi; {status}',flush=True)
    modelhash=hashlib.sha256(args.checkpoint.read_bytes()).hexdigest()
    summary={'created':datetime.now().isoformat(timespec='seconds'),'images':len(rows),'exact_duplicate_paths':sum(r['exact_duplicate_of'] is not None for r in rows),'folders':dict(Counter(r['folder'] for r in rows)),
             'with_detection':sum(bool(r['detections']) for r in rows),'with_human_heading':sum(r['heading_degrees'] is not None for r in rows),
             'with_experimental_position':sum(r['position'] is not None for r in rows),
             'with_extrapolated_range':sum(bool(r['position'] and r['experiment']['range_extrapolated']) for r in rows),
             'reasons':dict(Counter(r['position_status'] for r in rows)), 'checkpoint':str(args.checkpoint),'checkpoint_sha256':modelhash,
             'confidence':.35,'iou':.45,'image_size':640,'stride_m':m['stepLengthM'],'device':args.device,
             'warning':'Eksperimen replika Python, bukan eksekusi Android. Arah manual; landmark diasosiasikan menurut kelas, posisi map belum dikonfirmasi; jarak dianggap horizontal, centerline, lens sama dan zoom 1x; crop dan ekstrapolasi dapat diasumsikan. Pelatihan/kalibrasi berbagi sesi. Tidak ada validasi posisi/akurasi rute atau langkah; jangan dipakai berjalan.'}
    report={'summary':summary,'map':m,'images':rows}
    (args.out/'results.json').write_text(json.dumps(report,ensure_ascii=False,indent=2,allow_nan=False))
    with (args.out/'per_image_room.csv').open('w',newline='',encoding='utf-8') as f:
        writer=csv.writer(f);writer.writerow(['image','exact_duplicate_of','heading_manual_deg','yolo_detections','position_status','x_experimental_m','y_experimental_m','room_id','room_name','steps_experimental','distance_m','route_status'])
        for row in rows:
            for room in row['rooms']:
                writer.writerow([row['image'],row['exact_duplicate_of'] or '',row['heading_degrees'],'; '.join(f"{d['class']} {d['confidence']:.2f}" for d in row['detections']),row['position_status'],*(row['position'] or ['', '']),room['id'],room['name'],room['steps'],room['distance_m'],room['status']])
    viewer = (ROOT/'tools/route_preview.html').read_text().replace('/* REPORT_DATA */', 'const REPORT = '+json.dumps(report,ensure_ascii=False).replace('</','<\\/')+';')
    (args.out/'preview.html').write_text(viewer,encoding='utf-8')
    print(json.dumps(summary,ensure_ascii=False,indent=2),flush=True)


if __name__ == '__main__': main()
