# CampusNav Handover

Updated: 2026-09-30

## Project at a glance

CampusNav is an Android campus-navigation app built around camera-based place
recognition, Indonesian voice commands, spoken guidance, and phone motion
sensors. The workspace also contains a data-capture app, model-training tools,
a model benchmark app, and a desktop annotation relabeler.

The clean app snapshot is pushed to:

- Branch: `vision-mobilenetv4-conv-small_asr-android-speechrecognizer-clean`
- Commit: `34e77baf6169a7446bfbbd37732adf03614e554a`
- Remote: `origin` (`https://github.com/DecX-x/campusnav.git`)

The `relabeler/` project was explicitly left out of that branch. No pull request
was created.

## Workspace layout

| Path | Purpose |
| --- | --- |
| `/home/aezersx/files/University/ta` | Main Android app and the relabeler subproject |
| `/home/aezersx/files/University/ta/dataset` | Local source exports `data_batch_1` and `data_batch_2`; ignored by Git |
| `/home/aezersx/files/University/OpenOrbs` | Android recording app for video, sensors, location, annotations, and ZIP export |
| `/home/aezersx/files/University/train` | PyTorch training, data audit, and TFLite export pipeline |
| `/home/aezersx/files/University/ModelBench` | Separate on-device inference/ASR benchmark app |

## Android app architecture

### Vision and current location

- `TfliteLocationRecognizer` loads
  `app/src/main/assets/vision/location_classifier.tflite` with TensorFlow Lite
  on-device. Camera analysis uses a single bounded executor and samples frames
  at about 1.25 Hz.
- The camera pipeline maps YUV planes directly into the model input buffer to
  avoid allocating a full-resolution RGB frame for every inference.
- `LivePlaceTracker` combines multiple camera views and uses map adjacency to
  reject implausible jumps. `LocationAnnouncer` speaks the expanded Indonesian
  location name.
- The installed classifier currently has **8 labels** (`labels.txt`). The
  audited combined dataset has **17 classes**, so destinations such as Toilet,
  Mushola, DKV, PSI, and corridors E–G are not all recognized by this model.

Relevant files:

- `app/src/main/java/com/example/campusnav/vision/TfliteLocationRecognizer.kt`
- `app/src/main/java/com/example/campusnav/vision/LivePlaceTracker.kt`
- `app/src/main/java/com/example/campusnav/vision/LivePlaceTopology.kt`
- `app/src/main/java/com/example/campusnav/vision/VisionLocationLabels.kt`
- `app/src/main/assets/vision/labels.txt`

### Voice and speech

- The main screen uses Android `SpeechRecognizer` configured for `id-ID`.
  It prefers the platform's on-device recognizer when available; the Android
  service fallback may use network recognition depending on the device/provider.
- Android `TextToSpeech` supplies Indonesian voice output, depending on the
  installed TTS engine and language voice.
- `PoiMatcher` prioritizes room codes and recognizes names/aliases such as
  B508, B506, Ilkom, SIF, PSI, and DKV.

Relevant files:

- `app/src/main/java/com/example/campusnav/asr/AndroidSpeechAsr.kt`
- `app/src/main/java/com/example/campusnav/asr/PoiMatcher.kt`
- `app/src/main/java/com/example/campusnav/speech/AndroidTtsEngine.kt`

### Steps and motion sensors

- The Android hardware step counter and detector were present in the A36
  inventory but `registerListener` failed in both recorded sessions.
- The app therefore prefers on-device `TYPE_LINEAR_ACCELERATION` projected
  onto the `TYPE_GRAVITY` direction, with raw accelerometer fallback. It uses a
  0.5 Hz high-pass baseline, a 0.62 m/s² vertical threshold, and a 350 ms
  refractory interval. Gravity sampling is requested at 20 ms to match the
  linear-acceleration cadence more closely.
- The user reported that the current step count felt accurate on the Galaxy
  A36 before the gravity-cadence change. That last change passed automated
  tests/build but has not yet had a separate on-device confirmation.
- Replaying the full two-session sensor CSVs gave 112 and 179 candidate step
  events. Pairing those events according to the dataset's two-step convention
  produced 55 and 50 labeled waypoints, matching the bundle's derived counts.
  This is a consistency check, **not independently annotated ground truth**:
  the bundle's waypoint labels were themselves derived from accelerometer
  peaks.

Relevant files:

- `app/src/main/java/com/example/campusnav/sensors/AdaptiveStepDetector.kt`
- `app/src/main/java/com/example/campusnav/sensors/LiveEnvironmentMonitor.kt`
- `app/src/test/java/com/example/campusnav/sensors/AdaptiveStepDetectorTest.kt`

### Dataset-based route speech

- When route topology is loaded, spoken dataset destinations use the latest
  confirmed visual node as the route origin instead of the prototype Lobby
  start node. If the origin or topology is unavailable, the app rejects the
  dataset route instead of inventing a starting location.
- `CampusDatasetMap` runs Dijkstra using the embedded edge list, ignores edges
  marked as video cuts, and derives relative turns from the schematic node
  positions. Straight runs are grouped into one spoken segment.
- Step counts and turns come from a **schematic sketch**, scaled from one
  user-provided 8-step reference (`koridor_a` to B508). It is not a surveyed
  floor plan or independently measured route.
- The current B508-to-Toilet sketch path totals about 51 estimated steps and
  includes turns. If the real hallway is straight, correct the node positions
  and route edges before relying on its turn instructions.
- Dataset navigation now speaks one straight/turn segment at a time. The next
  segment is spoken when the session's estimated step count reaches the current
  segment length; the final cue asks the user to verify the destination instead
  of claiming arrival. Physical arrival is still not confirmed automatically,
  and the installed vision classifier does not recognize Toilet as a destination
  node. Segment lengths/turns remain schematic estimates requiring field checks.

Relevant files:

- `app/src/main/java/com/example/campusnav/navigation/CampusDatasetMap.kt`
- `app/src/main/java/com/example/campusnav/navigation/NavigationSession.kt`
- `app/src/main/java/com/example/campusnav/navigation/NavigationSpeechTemplates.kt`
- `app/src/main/assets/vision_samples/samples.json`

## Data and model status

### OpenOrbs recordings

The two local sessions use a Galaxy A36 (SM-A366B) and 30 FPS videos:

| Session | Video frames | Duration | Sensor rows |
| --- | ---: | ---: | ---: |
| `data_batch_1` | 6,562 | 218.7 s | 126,289 |
| `data_batch_2` | 6,902 | 230.0 s | 132,964 |

The combined audit reports 13,464 frames, 12,168 labeled frames, 1,236 cut
frames, 60 unlabeled/gap frames, and 17 valid classes. Raw data remains local
under `ta/dataset/`; `.gitignore` excludes that folder. The committed
`vision_samples` bundle is a 100-image test/replay subset with nearby sensor
telemetry and route edges, not the complete source recordings.

The source videos are continuous recordings. The bundle's “two-step” images are
nearest frames selected at accelerometer-derived waypoints, not individually
captured photos with manually verified step timestamps. The step sensors did
not register in the source sessions, and cut intervals have no location label.

### Training

Training and export scripts live in `/home/aezersx/files/University/train`.
Combined data audit artifacts and checkpoints are under `train/runs/` and are
not part of the app branch. Existing combined runs include:

- `mnv4s_batch1_batch2_scratch`
- `mnv4m_batch1_batch2_transfer`

The Medium transfer run's best macro recall is 0.5365 (epoch 44); its highest
recorded validation accuracy is 0.6515. These are temporal-block validation
results from the same two source sessions, **not independent-session
generalization results**. The Android app still packages the 8-class model, not
the combined 17-class model. If deploying a new model, copy its matching
`location_classifier.tflite` and `labels.txt` together and verify the class
order.

## Other workspace tools

### Relabeler

`ta/relabeler` is a Tauri/TypeScript desktop tool. Work there includes
direction presets/hotkeys, optional `view_label`, interval splitting, and
legacy annotation preservation. `npm run test:e2e` was previously verified.
It is local/uncommitted and was intentionally excluded from the pushed app
branch per the user's instruction.

### ModelBench

`ModelBench` is a separate app for real-device vision and ASR benchmarking.
Published phone latency numbers are not a substitute for running it on the
actual A36. The current CampusNav Android runtime remains a two-thread CPU TFLite
Interpreter; no NPU/GPU latency claim has been verified for this app.

## Git and verification status

- Pushed clean branch: `origin/vision-mobilenetv4-conv-small_asr-android-speechrecognizer-clean`
- Original clean app snapshot: `34e77baf6169a7446bfbbd37732adf03614e554a`
- A subsequent documentation commit, `2755577`, added this handover to the clean branch.
- The original local branch's app baseline was `a6ac326` (followed by a local
  handover commit). Its ancestry contains a
  120.89 MB legacy Sherpa ONNX encoder, so GitHub rejected a direct push. The
  clean branch is a snapshot based on `origin/development`, omits the unused
  Sherpa assets/runtime, and does not require force-pushing.
- The clean branch has been built and tested in a separate worktree:

  ```bash
  bash gradlew :app:testDebugUnitTest :app:assembleDebug --no-daemon
  ```

  Result: 79 unit tests passed; `assembleDebug` succeeded.

The original worktree also retains unrelated local IDE settings, crash/replay
logs, a proposal draft, and the unused Sherpa experiment. Do not add those to
the clean app branch without checking whether they are intended.

## Recommended next steps

1. Verify the actual B508-to-Toilet turns and distances on-site, then correct
   the schematic topology if it differs from the real route.
2. Record a small manually counted step-validation set on the A36 (including
   stationary 360° camera turns as a no-step control) and compare before/after
   the 20 ms gravity sampling change.
3. Train/export and deploy the selected 17-class model with its exact label
   order; test on a newly recorded session held out from training.
4. Test Android `id-ID` recognition and TTS pronunciation on the target phone.
5. Validate segment transitions and arrival at real landmarks on-site; the
   current step-triggered progress is an estimate, not visual arrival proof.
