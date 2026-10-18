#!/usr/bin/env python3
"""Score independent surveyed positions, retaining missing fixes in coverage.

CSV columns: sample_id,true_x_m,true_y_m,estimated_x_m,estimated_y_m.
Leave both estimates empty for no-fix. Never fill them with ground truth.
"""
import argparse
import csv
import json
import math
from pathlib import Path


def score(rows):
    errors=[];missing=0;ids=set()
    for row in rows:
        key=row['sample_id'].strip()
        if not key or key in ids:raise ValueError('Sample IDs must be unique and non-empty')
        ids.add(key)
        truth=[float(row[k]) for k in ['true_x_m','true_y_m']]
        if not all(math.isfinite(v) for v in truth):raise ValueError('Ground truth must be finite')
        estimates=[row[k].strip() for k in ['estimated_x_m','estimated_y_m']]
        if estimates==['','']:missing+=1;continue
        if not all(estimates):raise ValueError('Provide both estimated coordinates or neither')
        estimate=list(map(float,estimates))
        if not all(math.isfinite(v) for v in estimate):raise ValueError('Estimates must be finite')
        errors.append(math.hypot(estimate[0]-truth[0],estimate[1]-truth[1]))
    if not ids:raise ValueError('No surveyed samples; field accuracy cannot be computed')
    ordered=sorted(errors)
    return dict(totalSamples=len(ids),validFixes=len(errors),noFixes=missing,coverage=len(errors)/len(ids),
        positionMaeM=sum(errors)/len(errors) if errors else None,
        positionRmseM=math.sqrt(sum(e*e for e in errors)/len(errors)) if errors else None,
        positionP95M=ordered[max(0,math.ceil(.95*len(ordered))-1)] if ordered else None,
        note='Conditional position errors must be reported together with valid-fix coverage. Independent surveyed data required.')


if __name__=='__main__':
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--input',type=Path,required=True)
    parser.add_argument('--output',type=Path,required=True)
    args=parser.parse_args()
    if args.output.exists():raise SystemExit('Refusing to overwrite report')
    with args.input.open(newline='') as f:report=score(csv.DictReader(f))
    args.output.write_text(json.dumps(report,indent=2,allow_nan=False)+'\n')
    print(json.dumps(report,indent=2))
