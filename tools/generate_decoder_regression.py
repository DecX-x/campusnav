#!/usr/bin/env python3
"""Create compact decoder golden cases from actual TFLite outputs and Python NMS.

Uses only 64 highest-confidence anchors per original image. No image bytes are
stored in the fixture. This checks Kotlin postprocessing, not generalization.
"""
import argparse
import hashlib
import json
from pathlib import Path

import cv2
import numpy as np
import torch
from ai_edge_litert.interpreter import Interpreter
from ultralytics.data.augment import LetterBox
from ultralytics.utils.nms import non_max_suppression


def main():
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--model',type=Path,required=True)
    parser.add_argument('--dataset-root',type=Path,required=True)
    parser.add_argument('--out',type=Path,required=True)
    args=parser.parse_args()
    if args.out.exists():raise SystemExit('Refusing to overwrite fixture')
    engine=Interpreter(model_path=str(args.model),num_threads=4);engine.allocate_tensors()
    input=engine.get_input_details()[0];output=engine.get_output_details()[0]
    cases=[];seen=set()
    for annotation in sorted(args.dataset_root.glob('*/landmarks.json')):
        for obj in json.loads(annotation.read_text()).get('objects',[]):
            source=annotation.parent/obj['image']
            if source in seen:continue
            seen.add(source)
            image=cv2.imread(str(source));h,w=image.shape[:2]
            scale=min(640/w,640/h);nw,nh=round(w*scale),round(h*scale)
            px,py=round((640-nw)/2-.1),round((640-nh)/2-.1)
            padded=LetterBox((640,640),auto=False)(image=image)
            tensor=np.ascontiguousarray(padded[:,:,::-1].transpose(2,0,1)[None],dtype=np.float32)/255
            engine.set_tensor(input['index'],tensor);engine.invoke();raw=engine.get_tensor(output['index'])
            indices=np.argsort(raw[0,4:].max(0))[::-1][:64]
            selected=raw[:,:,indices].copy()
            reference=non_max_suppression(torch.from_numpy(selected.copy()),conf_thres=.35,iou_thres=.45,nc=5,max_det=30)[0].numpy()
            expected=[]
            for x1,y1,x2,y2,confidence,class_id in reference:
                box=[float(np.clip((x1*640-px)/scale/w,0,1)),float(np.clip((y1*640-py)/scale/h,0,1)),
                     float(np.clip((x2*640-px)/scale/w,0,1)),float(np.clip((y2*640-py)/scale/h,0,1))]
                if box[2]>box[0] and box[3]>box[1]:expected.append(dict(classId=int(class_id),confidence=float(confidence),box=box))
            cases.append(dict(id=f'{annotation.parent.name}/{obj["image"]}',width=w,height=h,scale=scale,padLeft=px,padTop=py,
                anchors=64,raw=selected[0].reshape(-1).tolist(),expected=expected))
    args.out.parent.mkdir(parents=True,exist_ok=True)
    args.out.write_text(json.dumps(dict(schema_version=1,modelSha256=hashlib.sha256(args.model.read_bytes()).hexdigest(),
        classes=['hydrant','kursi','meja','printer','trashbin'],cases=cases),separators=(',',':'))+'\n')
    print(f'Wrote {len(cases)} actual-output cases, {args.out.stat().st_size} bytes')


if __name__=='__main__':main()
