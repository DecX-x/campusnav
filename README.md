# CampusNav v2 — Local Navigation for Blind Users

Android prototype for the paper *"Local Navigation System for Blind Users Using
Computer Vision and Monocular Object Distance Estimation"* (Informatics, Faculty
of Technology and Design, Universitas Pembangunan Jaya). It runs on one campus
floor: Building B, fifth floor.

Pipeline: camera → YOLO26n key-object detection → object-specific monocular
distance estimate → ORB visual reference matching (assumed viewing direction) →
corridor-circle intersection on a metric floor plan → spoken destination
(SpeechRecognizer) → Dijkstra route → step instructions via Text-to-Speech.

Everything in this README describes what the code in this repository does
today. Values that are only analysed offline are marked as such.

- Package: `com.example.campusnav.v2`, version `2.0-draft-review`
- Test device: Samsung Galaxy A36 5G (SM-A366B, Snapdragon 6 Gen 3, Android 16 / API 36)
- Previous README: `README.md.bak_20261203`

## Build and install

```bash
cd versions/CampusNav-v2-source
bash ./gradlew --offline assembleDebug testDebugUnitTest --continue
adb install -r app/build/outputs/apk/debug/app-debug.apk   # -r keeps app data
```

## Key objects and detector

| Item | Value |
|---|---|
| Model | YOLO26n, COCO-pretrained, fine-tuned (`yolo26n_lowlight_fixed30_20261112`, `last.pt`, epoch 30) |
| Detector classes | **5**: Fire Hydrant (`hydrant`), Chair (`kursi`), Table (`meja`), Printer (`printer`), Trash Bin (`trashbin`) |
| Physical key objects on the map | 6 landmarks: hydrant, meja1, printer, trashbin, kursi1 and kursib. Both chairs are the same `kursi` class; the ORB reference session tells them apart. |
| Export | LiteRT `.tflite`, FLOAT32, input `[1,3,640,640]` RGB /255, letterbox 114, output `[1,9,8400]` |
| Runtime | `com.google.ai.edge.litert:litert:2.2.0`, Interpreter API, 4 threads, no GPU/NNAPI delegate |
| Post-processing | class-aware NMS, confidence 0.35, IoU 0.45, top 1,000 candidates, at most 30 detections |
| Export parity | PyTorch vs LiteRT agreed on 42/42 identical desktop inputs (`object_depth/tflite_parity.json`) |

Training: 30 epochs, 640 × 640, batch 8, seed 42, AdamW (lr 0.001111, auto),
Ultralytics 8.4.182, RTX 4060 Laptop GPU. Fixed schedule; the final-epoch
checkpoint is exported, not `best.pt` (epoch 1).

Dataset: 600 base images split 70:30 by source-image hash (420 train / 180
validation), 5,880 training images after appearance and low-light variants.
The configured test split reuses validation, so these are validation results,
not an independent field test.

### Validation results (`last.pt`, 180 images)

| Class | P | R | F1 | AP@50 | AP@50–95 |
|---|---|---|---|---|---|
| Fire Hydrant | 97.59 | 100.00 | 98.78 | 99.50 | 87.82 |
| Chair | 100.00 | 100.00 | 100.00 | 99.50 | 72.72 |
| Table | 100.00 | 66.67 | 80.00 | 66.50 | 58.94 |
| Printer | 100.00 | 97.91 | 98.94 | 99.50 | 74.17 |
| Trash Bin | 95.67 | 100.00 | 97.78 | 99.50 | 67.19 |
| **Mean (5 classes)** | **98.65** | **92.92** | **95.10** | **92.90** | **72.17** |

- P/R/F1 are taken at the validation F1 optimum (confidence ≈ 0.432). At the app
  threshold 0.35 the macro P/R/F1 are 98.42 / 92.99 / 95.02.
- Confusion matrix at confidence 0.35: 170/180 correct (94.44%), no inter-class
  confusion. Misses: 8 Table and 2 Printer.
- Synthetic low-light validation: mAP@50 95.5, mAP@50–95 72.9.
- Full package: `train/runs/paper_yolo26n_lowlight_20261112/`.

## Distance estimation

**In the app** (`object_depth/range_profiles.json`, `DepthMath.kt`), the distance
uses one coefficient per class:

```
d = k / f        f = normalized bbox height h, or sqrt(w·h)
```

| Class | Feature f | k | Calibration range | MAE / RMSE |
|---|---|---|---|---|
| Fire Hydrant | sqrt(w·h) | 1.1360 | 1.0–8.0 m | 0.26 / 0.36 m |
| Chair | sqrt(w·h) | 0.7568 | 3.0–11.3 m | 0.64 / 0.96 m |
| Table | h | 0.6906 | 2.0–5.8 m | 0.06 / 0.10 m |
| Printer | h | 0.7062 | 2.0–11.0 m | 0.37 / 0.58 m |
| Trash Bin | sqrt(w·h) | 0.7515 | 1.5–4.5 m | 0.24 / 0.34 m |

k is the median of d·f over the calibration photos (36 annotated observations:
8 / 11 / 4 / 10 / 3). Estimates outside 0.5× to 2× the calibrated range are
rejected. The profiles are marked `validatedForLocalization: false`.

**Offline analysis only (not used by the app):** a monotone fourth-degree
polynomial on the z-normalized bbox area, `D = β0 + β1 z + β2 z² + β3 z³ + β4 z⁴`,
with `z = (A − μ)/s` and `A = (w·h)/(W·H)`.

| Profile | μ | s | β0 | β1 | β2 | β3 | β4 |
|---|---|---|---|---|---|---|---|
| Fire Hydrant | 0.138004 | 0.152597 | 2.566586 | −2.189949 | 3.625485 | −2.419402 | 0.488817 |
| Chair | 0.020298 | 0.019319 | 5.084290 | −2.254154 | 2.797674 | −1.843587 | 0.382062 |
| Table* | 0.051392 | 0.049355 | 3.444313 | −1.886544 | 2.785132 | −1.654338 | 0.295647 |
| Printer | 0.028438 | 0.034676 | 4.206903 | −3.694128 | 4.685604 | −2.432320 | 0.400912 |
| Trash Bin* | 0.046890 | 0.037036 | 3.087726 | −1.952903 | 1.474923 | −0.710601 | 0.132148 |

\* Table (4 photos) and Trash Bin (3 photos) were fitted with added synthetic
zoom-out variants (distance = source distance / scale). Those points are not
measurements.

In-sample MAE / RMSE on the real photos: Hydrant 0.24/0.31, Chair 0.47/0.60,
Table 0.30/0.36, Printer 0.38/0.43, Trash Bin 0.24/0.35 m. Leave-one-out error is
much larger (for example Hydrant 10.4 m, Printer 31.0 m), so the quartic is
unstable outside its calibration points. Scripts:
`train/tools/fit_quartic_distance.py`, `train/tools/fit_quartic_with_zoom_variants.py`.

## Visual reference matching and localization

- ORB, up to 1,800 features; BFMatcher (Hamming) with KNN, ratio 0.75, RANSAC
  homography. A reference is accepted at ≥ 20 inliers and ≥ 40% inlier ratio.
  Two references with different headings that both reach ≥ 60% of the best
  inlier count are reported as ambiguous.
- The last matched reference is tried first; within a single-session class the
  search stops at the first accepted match.
- Reference heading is an assumed viewing direction, not a measured compass angle.
- Localization: intersect the circle (centre = landmark, radius = estimated
  distance) with each corridor segment `P(t) = A + t(B − A)`, drop candidates
  behind the assumed view direction, and accept only a unique candidate. A pose
  needs 3 consistent samples within 0.75 m over ≥ 800 ms.
- Localization graph: 19 nodes / 18 edges (`b5_review/metric_orb_localization_draft.json`).

## Routing and guidance

- Navigation graph: 63 nodes / 62 edges, 38 rooms (`b5_review/metric_access_graph_draft.json`).
  The route starts at the corridor point nearest the observed landmark.
- Dijkstra with Euclidean edge weights; consecutive segments within 15° are merged.
- Steps per segment = ceil(segment length / **0.7 m**).
- The first turn is relative to the direction of the reference photo (user facing
  the key object). Turns: > 150° turn around, > 30° left, < −30° right.
- Spoken step sequence: 550 ms per step, 2,000 ms per turn. Finish message:
  "Anda telah sampai di tujuan." This is a timer, not a measured arrival.

## Floor plan

Coordinates in the paper and tables are read from the floor-plan axes (metres,
X = east, Y = north), which use the same T1–T2 calibration as the app map
(26 m = 209 px). Only the axis orientation differs from the app's internal frame.

- Floor plan (EN): `versions/Floor-plan-B5-north-up-EN.png`
- Floor plan (ID): `versions/Denah-B5-utara-lurus-font-seragam.png`
- Generators: `map-editor/export-b5-en.py`, `map-editor/export-b5-utara-lurus-font-seragam.py`
- North (≈ 15° tilt) is a visual estimate and has not been surveyed.

## Black-box route test

10 scenarios (4 key objects): 9 passed and 1 failed because speech recognition
did not catch the destination. Reference instructions come from the same graph,
so the test checks that the app reproduces the planned route, not physical
walking accuracy. Route table: `versions/Jarak_rute_dan_langkah_B5.csv`,
`versions/Ground_truth_instruksi_rute_B5.csv`.

## Known limitations

- No independent test set; validation images share capture sessions with training.
- Table recall is 66.67%; all Table validation images come from one source photo.
- Distance profiles, floor-plan coordinates, door/access points and north are
  drafts and have not been surveyed.
- No localization accuracy against surveyed ground truth and no usability test
  with blind users yet.
- 29 pre-existing unit-test failures in 6 legacy test classes (unchanged baseline).
