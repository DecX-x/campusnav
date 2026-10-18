#!/usr/bin/env python3
"""Audit YOLO + fit camera/instance-specific empirical range, never claim XY accuracy.

Run in .venv-yolo. Evaluates all annotated images, reports train vs held-out
sessions separately, fits only train annotations, and exports reproducible JSON.
Distances must be independently defined as horizontal/optical/slant before pose use.
"""
import argparse
import hashlib
import json
from collections import defaultdict
from pathlib import Path

import numpy as np


def feature(box, kind):
    w, h = box[2:4]
    return {"height": h, "width": w, "sqrt_area": (w*h)**0.5}[kind]


def fit_inverse(rows, kind):
    return float(np.median([r['distance_m'] * feature(r['bbox'], kind) for r in rows]))


def fit_profiles(rows):
    profiles = []
    groups = defaultdict(list)
    for r in rows:
        if r['split'] == 'train':
            groups[r['label']].append(r)
    for label, samples in sorted(groups.items()):
        scores = {}
        for kind in ['height', 'width', 'sqrt_area']:
            errors = []
            for i, sample in enumerate(samples):
                train = samples[:i] + samples[i+1:]
                if train:
                    errors.append(abs(fit_inverse(train, kind)/feature(sample['bbox'],kind)-sample['distance_m']))
            scores[kind] = float(np.mean(errors)) if errors else None
        kind = min(scores, key=lambda k: scores[k] if scores[k] is not None else float('inf'))
        values = [feature(s['bbox'],kind) for s in samples]
        profiles.append(dict(label=label, feature=kind, coefficient=fit_inverse(samples,kind),
            trainCount=len(samples), sourceSessions=sorted({r['session'] for r in samples}),
            sourceAspectRatios=sorted({r['image_width']/r['image_height'] for r in samples if r.get('image_width') and r.get('image_height')}),
            minFeature=min(values), maxFeature=max(values), minDistanceM=min(r['distance_m'] for r in samples),
            maxDistanceM=max(r['distance_m'] for r in samples),
            featureSelectionLooMaeM=scores, validatedForLocalization=False))
    return profiles


def iou(a, b):
    ax, ay, aw, ah = a; bx, by, bw, bh = b
    intersection = max(0, min(ax+aw,bx+bw)-max(ax,bx))*max(0,min(ay+ah,by+bh)-max(ay,by))
    return intersection/(aw*ah+bw*bh-intersection) if aw*ah+bw*bh>intersection else 0


def main():
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument('--dataset-root',type=Path,required=True)
    p.add_argument('--checkpoint',type=Path,required=True)
    p.add_argument('--map',type=Path,required=True)
    p.add_argument('--out',type=Path,required=True)
    p.add_argument('--val-session',default='kursib')
    p.add_argument('--conf',type=float,default=.35,help='Detection threshold; app default is .35')
    args=p.parse_args()
    if args.out.exists(): raise SystemExit('Refusing to overwrite output directory')
    from ultralytics import YOLO
    model=YOLO(args.checkpoint)
    rows=[]
    for f in sorted(args.dataset_root.glob('*/landmarks.json')):
        data=json.loads(f.read_text())
        for obj in data.get('objects',[]):
            rows.append(dict(obj,session=f.parent.name,split='val' if f.parent.name==args.val_session else 'train',source=str(f.parent/obj['image'])))
    profiles=fit_profiles(rows); profile_by_label={p['label']:p for p in profiles}
    per_class=defaultdict(lambda:defaultdict(list))
    for row in rows:
        prediction=model.predict(row['source'],imgsz=640,conf=args.conf,rect=False,device='cpu',verbose=False)[0]
        h,w=prediction.orig_shape
        matches=[]
        for det in prediction.boxes:
            label=model.names[int(det.cls.item())]
            xy=det.xyxy[0].cpu().numpy().tolist()
            bbox=[xy[0]/w,xy[1]/h,(xy[2]-xy[0])/w,(xy[3]-xy[1])/h]
            if label==row['label']:matches.append((iou(row['bbox'],bbox),bbox,float(det.conf.item())))
        best=max(matches,key=lambda m:m[0]) if matches else None
        row['matchedIoU']=best[0] if best else 0
        row['matchedAtIoU50']=bool(best and best[0]>=0.5)
        profile=profile_by_label[row['label']]
        row['annotationRangeEstimateM']=profile['coefficient']/feature(row['bbox'],profile['feature'])
        row['predictedRangeEstimateM']=profile['coefficient']/feature(best[1],profile['feature']) if row['matchedAtIoU50'] else None
        row['runtimeBoxRangeAccepted']=False
        if row['matchedAtIoU50']:
            x,y,bw,bh=best[1]
            value=feature(best[1],profile['feature'])
            row['runtimeBoxRangeAccepted']=bool(best[2]>=.35 and x>.005 and y>.005 and x+bw<.995 and y+bh<.995
                and profile['minFeature']<=value<=profile['maxFeature']
                and profile['minDistanceM']<=row['predictedRangeEstimateM']<=profile['maxDistanceM'])
        per_class[row['label']][row['split']].append(row)
    summary={}
    for label,splits in per_class.items():
        summary[label]={}
        for split, samples in splits.items():
            errors=[r['predictedRangeEstimateM']-r['distance_m'] for r in samples if r['predictedRangeEstimateM'] is not None]
            accepted_errors=[r['predictedRangeEstimateM']-r['distance_m'] for r in samples if r['runtimeBoxRangeAccepted']]
            summary[label][split]=dict(count=len(samples),matchedAtIoU50=sum(r['matchedAtIoU50'] for r in samples),
                detectorRangeMaeM=float(np.mean(np.abs(errors))) if errors else None,
                detectorRangeRmseM=float(np.sqrt(np.mean(np.square(errors)))) if errors else None,
                runtimeBoxRangeAccepted=sum(r['runtimeBoxRangeAccepted'] for r in samples),
                acceptedRangeMaeM=float(np.mean(np.abs(accepted_errors))) if accepted_errors else None,
                acceptanceNote='Box/range gates only; camera calibration, identity, heading, map readiness and pose gates not included.',
                independentSession=split=='val', warning='No precision metric: incomplete object inventories/background coverage may omit other objects.')
    metric_map=json.loads(args.map.read_text())
    args.out.mkdir(parents=True)
    range_data=dict(schema_version=1,formula='distance_m = coefficient / feature(normalized_bbox)',
        rangeSemantics='unverified',cameraCalibrationVerified=False,profiles=profiles,
        limitations=['Same camera, lens, FOV, orientation and object dimensions required.',
            'Four classes have no independent-session validation.',
            'LOO feature selection is exploratory, not an unbiased final test.',
            'Ground-truth depth is not ground-truth camera XY or heading.'])
    report=dict(checkpoint=str(args.checkpoint.resolve()),checkpointSha256=hashlib.sha256(args.checkpoint.read_bytes()).hexdigest(),
        classes=model.names,confidenceThreshold=args.conf,letterboxInputSize=640,rectangularAutoPadding=False,annotatedCount=len(rows),perClass=summary,mapNavigationReady=metric_map['navigationReady'],
        mapWarnings=metric_map['validation']['warnings'],cameraXYGroundTruthAvailable=False,localizationAccuracyM=None,
        conclusion='No valid 100% or field-XY accuracy claim is possible from current data.')
    for filename,data in [('range_profiles.json',range_data),('evaluation.json',report),('per_image.json',rows)]:
        (args.out/filename).write_text(json.dumps(data,indent=2,allow_nan=False)+'\n')
    print(json.dumps(report,indent=2))


if __name__=='__main__': main()
