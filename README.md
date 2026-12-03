# CampusNav

**Computer vision-powered indoor navigation for blind users.**

![Platform](https://img.shields.io/badge/Platform-Android-3DDC84?logo=android&logoColor=white)
![Model](https://img.shields.io/badge/Model-YOLO26n-222222)
![Runtime](https://img.shields.io/badge/Runtime-LiteRT%202.2.0-FF6F00)
![Status](https://img.shields.io/badge/Status-Research%20Prototype-blue)

## Overview

CampusNav is an Android-based indoor navigation research prototype designed to provide nonvisual navigation guidance for blind users in campus environments. It combines object detection, monocular distance estimation, visual reference matching, metric floor-plan localization, and voice-guided shortest-path routing.

The system addresses indoor GPS limitations and magnetic interference by using predefined physical landmarks and a smartphone camera to estimate the user's initial position and viewing direction.

The prototype was evaluated on the fifth floor of Building B at Universitas Pembangunan Jaya, Indonesia.

## Key Features

- On-device YOLO26n landmark detection.
- Seven object-specific distance-estimation profiles using fourth-degree polynomial regression.
- Visual reference matching for landmark identification and assumed viewing direction.
- Metric floor-plan localization using circle–corridor intersection.
- Voice-based destination selection and spoken navigation instructions.
- Shortest-path routing using Dijkstra's algorithm.
- Step-based navigation guidance with an assumed step length of 0.6 m.
- Indonesian-language application interface.

## System Architecture

```mermaid
flowchart TD
    A[Smartphone Camera] --> B[Image Preprocessing]
    B --> C[YOLO26n Object Detection]
    C --> D[Monocular Distance Estimation]
    C --> E[Visual Reference Matching]
    D --> F[Floor-plan Localization]
    E --> F
    G[Spoken Destination] --> H[Speech Recognition]
    H --> I[Destination Waypoint]
    F --> J[Dijkstra Route Planning]
    I --> J
    J --> K[Direction and Step Calculation]
    K --> L[Text-to-Speech Guidance]
```

## Technology Stack

| Component | Technology |
| --- | --- |
| Mobile platform | Android |
| Object detection | YOLO26n / Ultralytics |
| Model training | PyTorch |
| Model deployment | TensorFlow Lite / Google LiteRT 2.2.0 |
| Visual reference matching | Hamming BFMatcher, KNN, RANSAC |
| Distance estimation | Fourth-degree polynomial regression |
| Localization | Metric floor plan and circle–corridor intersection |
| Route planning | Dijkstra's algorithm |
| Voice interaction | Android SpeechRecognizer and Text-to-Speech |
| Evaluation device | Samsung Galaxy A36 5G, Snapdragon 6 Gen 3, Android 16 |

## Dataset

The dataset contains **600 base images** captured under varying distances, perspectives, camera angles, and lighting conditions. The source-image split consists of 420 training and 180 validation images.

| Landmark category | Training images | Validation images |
| --- | ---: | ---: |
| Fire Hydrant | 513 | 22 |
| Chair A | 410 | 20 |
| Chair B | 377 | 17 |
| Chair C | 356 | 16 |
| Table | 540 | 24 |
| Printer | 1,476 | 70 |
| Trash Bin | 108 | 11 |
| **Total** | **3,780** | **180** |

An additional low-light augmentation configuration expands the training dataset to 5,880 images. The deployed detector has five output classes (Fire Hydrant, Chair, Table, Printer, Trash Bin); chair variants are distinguished during subsequent identification, giving seven landmark and distance profiles.

## Model Configuration

| Parameter | Value |
| --- | --- |
| Input resolution | 640 × 640 |
| Input tensor | 1 × 3 × 640 × 640, RGB FLOAT32 |
| Output tensor | 1 × 9 × 8400 |
| Confidence threshold | 0.350 |
| NMS IoU threshold | 0.45 |
| LiteRT interpreter threads | 4 |
| Explicit GPU / NNAPI delegate | None |

## Distance Estimation

CampusNav estimates object distance from the normalized area of a detected bounding box using object-specific calibration parameters.

$$A = \frac{w \times h}{W \times H}$$

$$z_c = \frac{A-\mu_c}{s_c}$$

$$\hat{D}_c = \beta_{0,c}+\beta_{1,c}z_c+\beta_{2,c}z_c^2+\beta_{3,c}z_c^3+\beta_{4,c}z_c^4$$

Here, $w,h$ are bounding-box dimensions, $W,H$ are image dimensions, and $\mu_c,s_c,\beta_{0,c}\ldots\beta_{4,c}$ are profile-specific calibration parameters. The polynomial is fitted with monotonicity constraints within its calibration interval.

## Evaluation Results

### Object Detection

| Metric | Seven-category reported evaluation | Grouped five-class detector |
| --- | ---: | ---: |
| mAP@50 | 94.79% | 92.90% |
| mAP@50–95 | 72.33% | 72.17% |
| Operational correct detection | — | 94.44% (170/180) |

The two evaluation groupings are reported separately and should not be treated as interchangeable.

| Landmark category | Precision (%) | Recall (%) | F1 (%) | AP@50 (%) | AP@50–95 (%) |
| --- | ---: | ---: | ---: | ---: | ---: |
| Fire Hydrant | 97.59 | 100.00 | 98.78 | 99.50 | 87.82 |
| Chair A | 100.00 | 100.00 | 100.00 | 99.50 | 72.72 |
| Chair B | 100.00 | 100.00 | 100.00 | 99.40 | 71.72 |
| Chair C | 100.00 | 100.00 | 100.00 | 99.60 | 73.78 |
| Table | 100.00 | 66.67 | 80.00 | 66.50 | 58.94 |
| Printer | 100.00 | 97.91 | 98.94 | 99.50 | 74.17 |
| Trash Bin | 95.67 | 100.00 | 97.78 | 99.50 | 67.19 |

### Distance Estimation

| Profile | MAE (m) | RMSE (m) |
| --- | ---: | ---: |
| Fire Hydrant | 0.26 | 0.36 |
| Chair A | 0.40 | 0.61 |
| Chair B | 0.38 | 0.59 |
| Chair C | 0.35 | 0.55 |
| Table | 0.06 | 0.10 |
| Printer | 0.37 | 0.58 |
| Trash Bin | 0.24 | 0.34 |

These are reported calibration errors. A separate six-observation Chair evaluation yielded MAE of 0.55 m and RMSE of 0.64 m.

### Localization and Navigation

| Metric | Result |
| --- | ---: |
| Localization observations | 7 |
| Distinct reference positions | 5 |
| Mean localization error | 0.36 m |
| Median localization error | 0.36 m |
| Localization error range | 0.23–0.50 m |
| Black-box navigation scenarios | 35 |
| Reference-consistent route outputs | 32 |
| Functional success rate | **91.43%** |
| Speech recognition failures | 2 |
| Object detection failures | 1 |

The localization graph contains 19 nodes and 18 edges. The navigation graph contains 63 nodes and 62 edges. Researcher-led walking checks were conducted in morning, afternoon, and evening sessions, with no incorrect turns reported.

## Limitations

- Evaluation is limited to one mapped campus floor.
- The configured test set reuses validation data; duplicate images and shared acquisition sessions limit independent evaluation claims.
- Detector validation and application testing used builds with different model hashes.
- Distance estimates depend on object geometry, viewing conditions, and calibration range.
- Reference heading is an assumed viewing direction, not a measured compass angle.
- Dynamic obstacle avoidance and physical accessibility have not been independently established.
- No usability testing involving blind users has been conducted. CampusNav is a research prototype, not a validated replacement for mobility aids or independent navigation support.
