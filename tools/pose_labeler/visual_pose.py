#!/usr/bin/env python3
"""Experimental pure-camera 2D/3D visual pose prototype, not navigation-ready.

Input is an ORB descriptor-to-surveyed-3D-point map in CampusNav coordinates
(x right on map, y up on map, z vertical) plus camera intrinsics. It computes
camera position and optical-axis heading with PnP-RANSAC. No IMU is used.
This code does not produce the 3D map from photo-pose labels; that still needs
reconstruction, scale and registration against measured campus coordinates.
"""
import argparse
import json
import math
from pathlib import Path

import cv2
import numpy as np


def solve_correspondences(xyz, pixels, camera, distortion=None, min_inliers=10,
                          min_fraction=.5, max_mean_error_px=4.0):
    """Solve world-to-camera PnP; quality thresholds are experimental, not validated."""
    xyz = np.asarray(xyz, np.float64).reshape(-1, 3)
    pixels = np.asarray(pixels, np.float64).reshape(-1, 2)
    camera = np.asarray(camera, np.float64).reshape(3, 3)
    if len(xyz) != len(pixels) or len(xyz) < max(6, min_inliers):
        raise ValueError("Titik 2D–3D tidak cukup untuk menghitung pose.")
    if not np.isfinite(xyz).all() or not np.isfinite(pixels).all() or not np.isfinite(camera).all():
        raise ValueError("Input pose mengandung nilai tidak valid.")
    if camera[0, 0] <= 0 or camera[1, 1] <= 0 or not np.allclose(camera[2], [0, 0, 1]):
        raise ValueError("Matriks intrinsics kamera tidak valid.")
    distortion = np.zeros((5, 1), np.float64) if distortion is None else np.asarray(distortion, np.float64).reshape(-1, 1)
    if not np.isfinite(distortion).all(): raise ValueError("Distorsi kamera tidak valid.")
    ok, rvec, tvec, inliers = cv2.solvePnPRansac(xyz, pixels, camera, distortion,
        iterationsCount=1000, reprojectionError=4.0, confidence=.999, flags=cv2.SOLVEPNP_EPNP)
    ids = [] if inliers is None else inliers.reshape(-1)
    if not ok or len(ids) < min_inliers or len(ids) / len(xyz) < min_fraction:
        raise ValueError("Kecocokan 2D–3D kurang atau ambigu; pose ditolak.")
    refined_r, refined_t = cv2.solvePnPRefineLM(xyz[ids], pixels[ids], camera, distortion, rvec, tvec)
    projected, _ = cv2.projectPoints(xyz[ids], refined_r, refined_t, camera, distortion)
    error = float(np.linalg.norm(projected.reshape(-1, 2) - pixels[ids], axis=1).mean())
    if not math.isfinite(error) or error > max_mean_error_px: raise ValueError("Kesalahan reproyeksi terlalu tinggi; pose ditolak.")
    rotation, _ = cv2.Rodrigues(refined_r)
    center = (-rotation.T @ refined_t).reshape(3)
    forward = rotation.T @ np.array([0., 0., 1.])
    if not np.isfinite(center).all() or not np.isfinite(forward).all() or math.hypot(forward[0], forward[1]) < .1:
        raise ValueError("Arah optik mendekati vertikal; arah pada denah tidak dapat dihitung.")
    heading = math.degrees(math.atan2(forward[1], forward[0])) % 360
    return {"position": {"x": float(center[0]), "y": float(center[1]), "z": float(center[2])},
            "heading_degrees": heading, "matches": len(xyz), "inliers": int(len(ids)),
            "inlier_fraction": len(ids) / len(xyz), "mean_reprojection_error_px": error,
            "experimental": True, "eligible_for_navigation": False}


def localize(image_path, visual_map, calibration):
    if visual_map.get("schema") != "campusnav.orb-3d-map.v1": raise ValueError("Skema peta visual tidak dikenal.")
    points = visual_map.get("points", [])
    if len(points) < 10: raise ValueError("Peta visual membutuhkan setidaknya 10 fitur 3D.")
    try:
        descriptors = np.array([list(bytes.fromhex(p["orb_hex"])) for p in points], dtype=np.uint8)
        xyz = np.array([p["xyz"] for p in points], dtype=np.float64).reshape(-1, 3)
    except (KeyError, TypeError, ValueError) as exc: raise ValueError("Data descriptor atau titik 3D tidak valid.") from exc
    if descriptors.shape != (len(points), 32): raise ValueError("Descriptor ORB harus memiliki 32 byte per titik.")
    img = cv2.imread(str(image_path), cv2.IMREAD_GRAYSCALE)
    if img is None: raise ValueError("Foto query tidak dapat dibaca.")
    h, w = img.shape
    if [w, h] != calibration.get("image_size"):
        raise ValueError("Ukuran foto tidak sesuai kalibrasi kamera; crop atau resize tidak boleh diasumsikan.")
    keys, query_descriptors = cv2.ORB_create(nfeatures=2500).detectAndCompute(img, None)
    if query_descriptors is None: raise ValueError("Fitur visual pada foto query tidak cukup.")
    pairs = cv2.BFMatcher(cv2.NORM_HAMMING).knnMatch(query_descriptors, descriptors, k=2)
    good = [pair[0] for pair in pairs if len(pair) == 2 and pair[0].distance < .75 * pair[1].distance]
    # A map point may be selected by only one query feature.
    best = {}
    for match in good:
        previous = best.get(match.trainIdx)
        if previous is None or match.distance < previous.distance: best[match.trainIdx] = match
    selected = list(best.values())
    result = solve_correspondences([xyz[m.trainIdx] for m in selected], [keys[m.queryIdx].pt for m in selected],
                                   calibration["camera_matrix"], calibration.get("distortion"))
    result["warning"] = "Eksperimen saja: ambang belum tervalidasi; pose belum boleh dipakai navigasi."
    result["map_id"] = visual_map.get("map_id")
    return result


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("query", type=Path); parser.add_argument("--map", type=Path, required=True)
    parser.add_argument("--calibration", type=Path, required=True)
    args = parser.parse_args()
    try:
        result = localize(args.query, json.loads(args.map.read_text()), json.loads(args.calibration.read_text()))
        print(json.dumps(result, indent=2, allow_nan=False))
    except (ValueError, KeyError, OSError, cv2.error) as exc:
        raise SystemExit(f"Lokalisasi ditolak: {exc}")


if __name__ == "__main__": main()
