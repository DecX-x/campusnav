#!/usr/bin/env python3
"""Report annotated-target recall at IoU .5, not precision/mAP or pose accuracy."""
import argparse
import json
from collections import defaultdict
from pathlib import Path


def iou(a,b):
    x1=max(a[0],b[0]); y1=max(a[1],b[1]); x2=min(a[2],b[2]); y2=min(a[3],b[3])
    intersection=max(0,x2-x1)*max(0,y2-y1)
    union=(a[2]-a[0])*(a[3]-a[1])+(b[2]-b[0])*(b[3]-b[1])-intersection
    return intersection/union if union>0 else 0.


def summarize(report, dataset):
    by_image={r['image']:r for r in report['images']}
    classes=defaultdict(lambda: {'support':0,'matched':0,'misses':[]})
    for source in sorted(dataset.glob('*/landmarks.json')):
        if source.parent.name.lower().startswith('data_batch'): continue
        for obj in json.loads(source.read_text())['objects']:
            key=source.parent.name+'/'+obj['image']
            if key not in by_image: continue
            x,y,w,h=obj['bbox']; gt=(x,y,x+w,y+h)
            scores=[iou(gt,d['xyxy_normalized']) for d in by_image[key]['detections'] if d['class']==obj['label']]
            score=max(scores, default=0.)
            c=classes[obj['label']]; c['support']+=1; c['matched']+=score>=.5
            if score<.5:c['misses'].append({'image':key,'best_iou':round(score,4)})
    total=sum(c['support'] for c in classes.values()); matched=sum(c['matched'] for c in classes.values())
    return {'annotated_instances':total,'matched_iou50':matched,'recall':matched/total if total else None,
            'classes':dict(classes),'warning':'Target annotation recall only, threshold 0.35 and IoU 0.5; incomplete object inventories, not precision or mAP. Four classes share training sessions; not independent field accuracy. Duplicate originals excluded.'}


if __name__ == '__main__':
    p=argparse.ArgumentParser();p.add_argument('results',type=Path);p.add_argument('--dataset',type=Path,required=True);p.add_argument('--out',type=Path,required=True);a=p.parse_args()
    if a.out.exists():raise SystemExit('Output exists; not overwritten.')
    data=summarize(json.loads(a.results.read_text()),a.dataset)
    a.out.write_text(json.dumps(data,ensure_ascii=False,indent=2)+'\n')
    print(json.dumps(data,ensure_ascii=False,indent=2))
