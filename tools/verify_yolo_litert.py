#!/usr/bin/env python3
"""Compare PyTorch and exported FLOAT32 NCHW tensors on the exact same letterboxed inputs."""
import argparse
import json
import time
from pathlib import Path

import cv2
import numpy as np
import torch
from ai_edge_litert.interpreter import Interpreter
from ultralytics import YOLO
from ultralytics.data.augment import LetterBox


def main():
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument('--checkpoint',type=Path,required=True)
    p.add_argument('--tflite',type=Path,required=True)
    p.add_argument('--dataset-root',type=Path,required=True)
    p.add_argument('--out',type=Path,required=True)
    args=p.parse_args()
    if args.out.exists():raise SystemExit('Refusing to overwrite report')
    model=YOLO(args.checkpoint).model.eval().fuse(verbose=False)
    engine=Interpreter(model_path=str(args.tflite),num_threads=4);engine.allocate_tensors()
    input=engine.get_input_details()[0];output=engine.get_output_details()[0]
    assert input['shape'].tolist()==[1,3,640,640]
    assert output['shape'].tolist()==[1,9,8400]
    rows=[];seen=set()
    for f in sorted(args.dataset_root.glob('*/landmarks.json')):
        for obj in json.loads(f.read_text()).get('objects',[]):
            image=f.parent/obj['image']
            if image in seen:continue
            seen.add(image)
            pixels=cv2.imread(str(image));assert pixels is not None
            padded=LetterBox(new_shape=(640,640),auto=False,scaleup=True)(image=pixels)
            x=np.ascontiguousarray(padded[:,:,::-1].transpose(2,0,1)[None],dtype=np.float32)/255
            with torch.inference_mode():
                prediction=model(torch.from_numpy(x));reference=prediction[0].numpy() if isinstance(prediction,tuple) else prediction.numpy()
            engine.set_tensor(input['index'],x)
            start=time.perf_counter();engine.invoke();elapsed=(time.perf_counter()-start)*1000
            converted=engine.get_tensor(output['index'])
            # Ultralytics LiteRT wrapper normalizes xywh by the 640 input size;
            # eager PyTorch returns pixel xywh. Match semantics before comparison.
            converted[:,:4]*=640
            difference=np.abs(converted-reference)
            coord=float(difference[:,:4].max());conf=float(difference[:,4:].max())
            assert coord<.5 and conf<.005, (image,coord,conf)
            rows.append(dict(image=str(image),maxBoxCoordinateDeviationPx=coord,maxClassProbabilityDeviation=conf,desktopInferenceMs=elapsed))
    report=dict(inputShape=input['shape'].tolist(),outputShape=output['shape'].tolist(),samples=len(rows),
        allPassed=True,maxBoxCoordinateDeviationPx=max(r['maxBoxCoordinateDeviationPx'] for r in rows),
        maxClassProbabilityDeviation=max(r['maxClassProbabilityDeviation'] for r in rows),
        medianDesktopInferenceMs=float(np.median([r['desktopInferenceMs'] for r in rows])),
        caveat='Export parity on identical desktop tensors, NOT Android camera preprocessing equivalence, phone speed or field localization accuracy.',perImage=rows)
    args.out.write_text(json.dumps(report,indent=2)+'\n')
    print(json.dumps({k:v for k,v in report.items() if k!='perImage'},indent=2))


if __name__=='__main__':main()
