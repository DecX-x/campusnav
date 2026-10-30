#!/usr/bin/env python3
"""Experimental image retrieval baseline, not a metric pose solver or navigation system.

Compares an image to human-labelled reference photos using ORB features and
homography RANSAC. The reference pose is only a rough retrieval suggestion:
it is NOT the query camera's recovered position or orientation.
"""
import argparse
import json
from pathlib import Path

import cv2
import numpy as np

import server


def features(path):
    image = cv2.imread(str(path), cv2.IMREAD_GRAYSCALE)
    if image is None:
        raise ValueError(f"Tidak dapat membaca foto: {path}")
    h, w = image.shape
    scale = min(1.0, 1024 / max(h, w))
    if scale < 1:
        image = cv2.resize(image, (round(w * scale), round(h * scale)), interpolation=cv2.INTER_AREA)
    keys, descriptors = cv2.ORB_create(nfeatures=1800).detectAndCompute(image, None)
    return keys, descriptors


def match(query, reference):
    qk, qd = query; rk, rd = reference
    if qd is None or rd is None or len(qd) < 2 or len(rd) < 2:
        return {"matches": 0, "inliers": 0, "inlier_ratio": 0.0}
    pairs = cv2.BFMatcher(cv2.NORM_HAMMING).knnMatch(qd, rd, k=2)
    good = [p[0] for p in pairs if len(p) == 2 and p[0].distance < .75 * p[1].distance]
    if len(good) < 4:
        return {"matches": len(good), "inliers": 0, "inlier_ratio": 0.0}
    qpts = np.float32([qk[m.queryIdx].pt for m in good]).reshape(-1, 1, 2)
    rpts = np.float32([rk[m.trainIdx].pt for m in good]).reshape(-1, 1, 2)
    _, mask = cv2.findHomography(qpts, rpts, cv2.RANSAC, 4.0)
    inliers = int(mask.sum()) if mask is not None else 0
    return {"matches": len(good), "inliers": inliers, "inlier_ratio": round(inliers / len(good), 4)}


def search(query_path, excluded_session=None, include_estimated=False):
    query = features(query_path)
    if query[1] is None: raise ValueError("Foto query tidak memiliki fitur visual yang cukup.")
    labels = server.load_labels()
    candidates = []
    for item in server.inventory():
        label = labels.get(item["id"])
        accepted = ("measured", "estimated") if include_estimated else ("measured",)
        # Old single-source labels cannot establish independent provenance for
        # position and heading; require explicit confirmation of both fields.
        if not label or label.get("position_source") not in accepted or label.get("heading_source") not in accepted:
            continue
        if excluded_session and item["session"] == excluded_session: continue
        if any(label.get(k) is None for k in ("x", "y", "heading_degrees")): continue
        path = (server.DATASET / item["id"]).resolve()
        if path == query_path.resolve(): continue
        score = match(query, features(path))
        if score["inliers"] < 8: continue  # exploratory filter, not a validated confidence threshold
        candidates.append({"image": item["id"], "session": item["session"], "reference_label": label, **score})
    candidates.sort(key=lambda item: (item["inliers"], item["inlier_ratio"]), reverse=True)
    return {"query": str(query_path), "excluded_session": excluded_session,
            "method": "ORB + ratio match + homography RANSAC; candidate retrieval only",
            "warning": "Reference coordinates and heading are not the query pose. No metric pose, absolute heading, field accuracy, or navigation is validated.",
            "candidates": candidates[:5]}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("query", type=Path)
    parser.add_argument("--exclude-session", help="Exclude this source session (recommended for a meaningful holdout)")
    parser.add_argument("--include-estimated", action="store_true", help="Allow explicitly estimated labels in the reference set")
    args = parser.parse_args()
    print(json.dumps(search(args.query, args.exclude_session, args.include_estimated), indent=2, ensure_ascii=False))


if __name__ == "__main__": main()
