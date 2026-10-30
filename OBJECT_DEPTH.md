# CampusNav Object Depth — implementation and evidence

Branch: `feature/yolo-object-depth-localization`, based on `3d3b27c`.
Worktree: `/home/aezersx/files/University/ta-object-depth`.
App name: **CampusNav**. Package: **`com.example.campusnav`**, current working build version code 17.
It updates the existing CampusNav installation rather than creating another app.
ARM64 build targets the Snapdragon 6 Gen 3 phone. The original dirty `ta`
worktree is untouched; the branch/worktree folder is not a separate app identity.

## What is implemented

- Launcher remains the original **`CampusNavScreen`**, with its existing camera
  chrome, microphone level/voice panel, menus, `AndroidSpeechAsr`, `AndroidTtsEngine`
  and `NavigationService`. `CampusYoloRuntime` replaces the MobileNet backend;
  metric voice navigation uses the same TTS instance owned by the original screen.
  The separate replacement launcher has been deleted. Legacy classes/tests remain
  for comparison, while old model/sample/ASR assets are excluded from this APK.
- Actual trained five-class YOLO26n checkpoint, exported to FLOAT32 LiteRT.
  CameraX backpressure keeps only the latest image; one inference worker owns
  the interpreter. Current code permits inference at 250 ms minimum intervals
  (up to four per second when device inference is faster); this is a sampling
  limit, not a measured phone throughput claim.
- Upright portrait YUV→RGB, 114-gray letterbox to 640, RGB /255, NCHW packing,
  normalized xywh decoding, padding removal, class-aware NMS. Runtime checks
  input/output shape and datatype, instead of assuming classifier contracts.
- The UI preview now fills the portrait viewport with `FILL_CENTER`; the overlay
  applies the same center-crop pixel transform. This display transform does not
  alter the original normalized boxes used by range/position calculations or the
  model's fixed 640×640 inference input.
- Calibration images are not all the same camera aspect: printer images are
  720×1280 (9:16), other classes 3060×4080 (3:4). Profiles record source aspect;
  live capture requests the matching ratio. Photo experiment normalizes a different
  ratio with an explicit centered-crop assumption, but that is not proven to match
  camera-sensor crop/FOV; assumptions are included in the JSON result.
- Exact final metric-map JSON supplied by the user, without changing coordinates,
  names, empty printer class, or validation flags. SHA-256 recorded in manifest.
- On-phone JSON import allows a new map export without rebuilding; validation
  flags are retained and camera alignment resets. Imported map is stored only
  in app-private storage, not the original source file.
- Empirical, class-specific monotonic inverse-size range profiles, fit from
  train annotations only. Validation is not used for coefficients/feature choice.
- Identity can be selected manually. In the explicitly experimental modes only,
  one visible class uniquely matching one mapped instance may be auto-associated
  under the stated physical-instance assumption. Multiple possible matches are
  rejected instead of using highest confidence as identity. This is not learned
  instance recognition or evidence that all campus objects of that class are the same.
- Rear-camera optical-axis heading is aligned by the user to a known map
  direction with Android rotation-vector updates. No assumption that drawing
  +Y equals magnetic/geographic north. Tilt, unreliable/stale sensor samples,
  differing aspect ratio and cut-off boxes are rejected. Out-of-calibration
  ranges can only produce bounded, flagged experimental extrapolations (0.5×–2×);
  this does not add calibration evidence and remains blocked outside experiment mode.
- Three fresh, stable observations before displaying an XY estimate. Expired,
  lost, ambiguous observations clear position; stale position cannot start routes.
- Dijkstra routes from projection onto an existing edge, with partial edge costs.
  There is no nearest-node teleport through walls. Off-corridor estimates >1.5 m
  are rejected; this threshold is a prototype heuristic, not surveyed width.
- Voice destinations match actual map names/room IDs; no fallback to old generic
  prototype locations. TTS speaks route estimates. Refresh directions from a new
  live observation using **Perbarui arahan**; step counts never assert arrival.
- Real navigation is blocked for draft map/calibration. Explicit **EKSPERIMEN**
  mode permits an assumed-horizontal-range demonstration, labeled on screen
  and in TTS. This does not validate the map or upgrade profiles to production.
- Latest working changes add class-aware IoU/center tracking with EMA box
  smoothing. A short visual hold is display-only; stale boxes are not valid range
  observations. The Home upload shortcut opens a photo demo with map-axis and
  camera-yaw inputs (−15°, 0°, +15°); a successful result can be spoken and pinned
  as a clearly labeled photo snapshot on the normal Home screen. This snapshot is
  not three live observations or proof of live tracking accuracy.

## Data audit — why 100% cannot be promised

There are **42 annotated key-object images/boxes**, not 15,615 detector examples.
Those larger old numbers belong to location-classification video frames.
Detector train: 36 boxes; validation: 6 kursi boxes from `kursib`.
Hydrant, meja, printer and trashbin have no held-out session. Do not interpret
their training-set performance as generalization or accuracy in the building.

The supplied `campusnav-metric-map.json` itself has `navigationReady=false`,
unconfirmed junction offsets, unconfirmed placed items, five unplaced sketch
rooms G/H/I/J/K, and printer `detectorClass=""`. The app does not rewrite these.
Experiment mode can propose class `printer` for ID `printer`, explicitly an
unverified association. Confirm class and geometry in the map editor and re-export.
The user subsequently supplied a hydrant annotation: ID `hydrant`, label
`hydrant dekat lab sif`, point 2 + Ruas 12 + 7 m, `(38,26)`. This landmark is now
in the source and bundled map, attached to existing endpoint node `n25`; it stays
unconfirmed with zero centerline offset assumed. YOLO hydrant can now match this
mapped class, but its physical placement must be checked in Map Studio before it
is treated as verified navigation input.

No data currently provides independent **camera x/y**, map-aligned heading,
calibrated intrinsics, physical target-center height, or well-defined distinction
between optical depth / slant distance / horizontal ground-plane range. Therefore
field-XY MAE/RMSE and a claim that the camera reliably knows the user's position
cannot be computed from the available depth annotations alone.

## Mathematical contract

All map coordinates are meters, +X right, +Y up; heading theta is counterclockwise
from +X. Pixel coordinates use u right, v down in the **upright original image**.

1. Pinhole projection: `u = fx*Xc/Zc + cx`, `v = fy*Yc/Zc + cy`.
   Under fronto-parallel known physical height H, `Zc = fy*H/h_px`.
   This estimates optical Z, not Euclidean/slant distance. Intrinsics must be
   scaled/transformed with resize/crop/rotation. Target rotation/occlusion changes
   visible projected size, so class size alone is insufficient in arbitrary views.
2. Empirical model used for the current dataset: `D = k_class / s`, where s is
   normalized bbox height, width or sqrt(width*height). k is the median `D_i*s_i`
   on train annotations. Feature is selected by exploratory train leave-one-out
   MAE, not the six-image validation session. LOO after feature selection is
   exploratory/model-selection evidence, not an unbiased final test score.
3. Calibrated horizontal bearing for centered, distortion-free camera:
   `beta_right = atan((u/W - 0.5)*2*tan(FOVx/2))`.
   Here principal point at image center is an assumption; 60° default is a UI
   placeholder, NOT a measured Galaxy A36 FOV. Automatic corridor mode bypasses
   bearing-from-pixels and assumes the user-selected photo heading points along the
   detected landmark ray (centerline assumption); this limits it to corridor
   centerline hypotheses. The optional FOV mode uses the formula but remains
   uncalibrated.
4. Horizontal range from measured slant R and known center-height difference dh:
   `r = sqrt(R²-dh²)`. This is invalid when R <= abs(dh).
   For optical Z, project to ground plane using calibrated camera rotation first;
   do not insert optical Z as radial range into a 2D equation.
5. Automatic corridor mode solves each graph edge against circle
   `|camera-landmark|=r` and retains forward intersections under the selected map
   heading. Zero intersections or multiple plausible positions fail closed. The
   sole remaining intersection is projected onto the centerline and labelled an
   experimental corridor estimate; it is not unrestricted 2D camera localization.
6. With physically identified landmark L=(Lx,Ly), horizontal r and map heading:
   `phi = theta - beta_right`, `camera = L - r*[cos(phi), sin(phi)]`.
   One range alone traces a circle: unknown heading/identity cannot produce a
   unique position. The app requires alignment and identity; experiment mode
    treats D as horizontal ONLY under an explicit unvalidated user assumption.
   Regression example from the supplied map: printer L=(0,13.5) and empirical
   range 6.66 m. Heading left/180° yields camera (6.66,13.5) on horizontal Ruas 03;
   heading up/90° yields (0,6.84) on vertical Ruas 02. The photo test displays the
   selected segment. Direction is the camera's map direction at capture; if actual
   capture faced along the horizontal corridor toward the printer, select left,
   not up. These are different valid poses for different assumed headings.
7. First-order error grows with distance: `|deltaD|/D ≈ |deltas|/s` and bearing
   error causes lateral error `r*deltatheta_rad`. At 10 m, a 5° heading error is
   already about 0.87 m, before bbox/range/map errors. Displaying two decimal
   places does not establish centimeter accuracy.
8. Route cost is along the graph, `steps = ceil(distance/stride)` with stride
   initially 0.7 m. This is an estimate, not a guaranteed stride or arrival proof.

Robust multi-landmark observations or PnP with known 3D correspondences and
intrinsics would improve observability, but are not fabricated here from a
single bounding box. The current app does not claim full SLAM, automatic global
relocalization, autonomous landmark-instance recognition, or dense depth.

## Evidence generated on this workstation

`app/src/main/assets/object_depth/evaluation.json` and `tflite_parity.json`
are machine-readable results, with source/checkpoint hashes in `manifest.json`.

- Desktop export parity: all **42** identical letterboxed image tensors passed;
  maximum bbox-coordinate difference ~0.0134 input pixels and class-probability
  difference ~0.0000042. This is numerical equivalence, NOT detection accuracy,
  Android camera preprocessing parity or an on-device latency result.
- Actual shipped LiteRT, fixed square 640 letterbox, confidence 0.35,
  same-class matching at IoU >=0.5:
  36/36 training annotations matched; **5/6 held-out kursi annotations matched**.
  Precision is not reported because complete multi-object/background labeling
  has not been established. These thresholds now match the shipped app.
- Empirical distance evaluated on matched held-out kursi detections:
  **MAE 0.534 m, RMSE 0.600 m, n=5**. This is conditional on a match, with one
  missed image excluded, and without all runtime rejection gates. It is NOT XY
  localization error and not coverage of every class/operating condition.
- Applying only the app's confidence/border/range-support gates accepts **4/6**
  validation samples, conditional distance MAE **0.510 m (n=4)**. This is not pose
  coverage: identity, camera, heading, map and temporal gates still apply.
- Matched training-set distance MAE: hydrant 0.294 m, kursi 0.420 m, meja 0.213 m,
  printer 0.359 m, trashbin 0.413 m. These are optimistic seen-session diagnostics.
- Synthetic/JVM tests cover known analytical positions, bearing signs, slant vs
  horizontal correction, invalid calibration, letterbox/NMS, supplied map graph,
  partial-edge routing, draft blocking, identity ambiguity and fresh-view gates.

After restoring the original CampusNav identity/UI, the update was installed
in place on the **Galaxy A36 / Android 16**. Latest run: **7/7 instrumentation tests passed**:
  package identity, actual native LiteRT model execution, original Settings/photo
test navigation, EXIF image rotation, and invalid-image rejection. The original
camera/voice-panel UI was opened and visually checked. No app-data reset/uninstall
was used. This is not a measured spoken-ASR accuracy, FOV calibration, thermal
benchmark or campus-XY accuracy result. Re-run device tests without deployment
cleanup that might remove the user's installation:

```bash
cd /home/aezersx/files/University/ta-object-depth
bash gradlew :app:testDebugUnitTest :app:assembleDebug --no-daemon
# After connecting the ARM64 phone, enabling USB debugging and authorizing ADB:
adb devices -l
adb install -r app/build/outputs/apk/debug/app-debug.apk
bash gradlew :app:assembleDebugAndroidTest --no-daemon
adb install -r -t app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb shell am instrument -w com.example.campusnav.test/androidx.test.runner.AndroidJUnitRunner
```

`DetectorDeviceTest` loads the actual runtime/model and a known training image;
its passing result is a runtime smoke test only, not independent detector quality.
LiteRT 2.2.0 has duplicate namespaces in its litert/litert-api AARs; the local
AGP 9 compatibility option is documented in `gradle.properties`.

## Demo preparation, in order

1. Back up the existing final map and editor project. Confirm measured junctions,
   each used room and landmark, printer class, and physical object-center offsets.
   Never mark unknown coordinates confirmed merely to silence warnings.
2. Install the CampusNav update APK with `adb install -r`, without uninstalling
   the old CampusNav. Grant camera/mic; Android VTT may need
   the installed speech provider and network/on-device language model. Preview
   should show actual object boxes. Resolve native runtime errors before demo.
3. For a photo experiment choose direction at capture, select/verify the landmark,
   then run automatic range-circle/centerline solving. No FOV field is required.
   Inspect the listed EXIF/crop/instance assumptions; if ambiguity is reported,
   do not force a single XY. It is not a field-verified localization.
4. For live use set the known physical landmark and align camera to a surveyed map
   axis, hold phone level/upright and verify camera ratio. Three stable observations
   are needed before XY. FOV/range semantics and instance identity remain experimental.
5. Speak full room name/room ID or use destination button. Inspect route on map.
   Refresh directions after a new observation; never walk unaccompanied using
   this unvalidated prototype. Losing the landmark invalidates the old fix.
6. For actual XY evaluation, mark at least 10 surveyed camera positions, record
   coordinates, heading, lens/zoom/resolution and landmark IDs, and collect fresh
   sessions not used for fit/training. Report position MAE/RMSE/p95, valid-fix
   coverage, failure modes, heading error and latency/thermal behavior. Do not
   drop failed/no-fix samples and report the remaining successes as 100%.

## Sources informing the implementation

- OpenCV Camera Calibration & 3D Reconstruction, pinhole model, intrinsic scaling,
  distortion, world↔camera transforms and PnP:
  https://docs.opencv.org/4.x/d9/d0c/group__calib3d.html
- Ultralytics YOLO26 documentation and installed 8.4.182 exporter/head code;
  trained checkpoint is conventional one-to-many `[1,9,8400]`, not assumed NMS-free:
  https://docs.ultralytics.com/models/yolo26/
  https://docs.ultralytics.com/integrations/litert/
- Google LiteRT benchmark guidance: separate warmup/inference/memory and measure
  Android performance in the actual runtime, not infer phone FPS from desktop:
  https://ai.google.dev/edge/litert/models/measurement
- Ultralytics code/models use AGPL-3.0 / alternative Enterprise terms. Review
  licensing for distribution: https://www.ultralytics.com/license

No external claim of benchmark speed or perfect accuracy was substituted for
measurement on this project/device. No new training was run during integration.

## Follow-up regression fixes and photo test

- **Printer corridor direction:** the supplied metric-map printer landmark is at
  `(0, 13.5)`. With the dataset's ~6.66 m empirical range, heading **left/180°**
  intersects horizontal Ruas 03 at about `(6.66, 13.5)`; heading **up/90°** instead
  intersects vertical Ruas 02 at `(0, 6.84)`. The screenshot's old position was
  therefore consistent with an up-facing input, but not with the horizontal
  corridor the user intended. Direction buttons now state they refer to the
  denah axes, not “up” on the portrait photo, and results identify the chosen
  Ruas ID. The real 7 m dataset photo regression checks both bearings. It is not
  possible for the software to infer that the user intended the other heading.
- Latest ADB disconnect prevented re-running the newest segment-specific
  instrumentation test. Host suite/build/lint passed; report device status
  honestly in `BUILD_VERIFICATION.json` until the next connected-device run.

- Repeating/updating live directions now always rechecks pose age and heading;
  old text is not replayed when position/sensor orientation is lost. TTS stops
  when live fixes expire, inputs change, or the app pauses.
- Camera calibration/configuration changes have a revision token so in-flight
  inference cannot silently restore the old pose afterward.
- Snapshot math is separated from the three-view live confirmation buffer. The
  Settings photo screen requests the photo's actual map heading, not today's IMU.
- Photo result labels remain diagnostic/experimental. A known XY entered by the
  user reports a single-sample Euclidean error; missing truth never implies success.
- Graph parser rejects duplicate edges/nodes, self-edges, invalid item types and
  inconsistent metric weights. Route planning rejects nonfinite snap radii,
  unregistered destination objects and uncalibrated/nonfinite heading.
- NMS runs on unclipped proposals, then clips to the original image, matching
  the reference ordering even for border proposals. Golden tests cover actual
  outputs from all 42 dataset images plus a synthetic border regression case.
- Automatic corridor localization normalizes the 9:16 printer photo to the 3:4
  range profile with a centered-crop assumption, uses EXIF focal/zoom when present,
  and solves range-circle/graph-edge intersections. A 7 m printer photo, left/180°,
  resolves to Ruas 03; the unit test verifies the alternate up/90° solution is
  Ruas 02. A device test is added to run that photo through native LiteRT and verify
  selected segment + route steps, but **it is compiled and not run yet because ADB
  disconnected**. The JVM test verifies the geometry under the stated assumption,
  not actual capture orientation or center-crop truth.
- `validation/20261018_regression/` holds the rerun on the actual deployed LiteRT,
  matching its 0.35 threshold and square preprocessing. Earlier eager-PyTorch
  diagnostic numbers should not be substituted for this deployment evaluation.
- The instrumentation package-name assertion now verifies the original
  `com.example.campusnav` identity. Integration regression tests guard original
  launcher/UI and ASR→metric navigation→same-TTS binding against accidental
  replacement by a separate app again.

See README for photo screen instructions and exported diagnostic details.

## Independent position scoring tool

Copy `tools/xy_ground_truth_template.csv` and record **surveyed** camera X/Y and
the app's experimental X/Y at each test point. Keep failed fixes as empty estimate
columns. Do not fill estimated values with ground truth to manufacture accuracy.

```bash
python3 tools/evaluate_xy.py --input measured_positions.csv --output xy_results.json
python3 -m unittest discover -s tools -p 'test_*.py'
```

The tool reports MAE/RMSE/p95 on valid fixes AND total/no-fix coverage. It refuses
an empty template because no position accuracy can be established without data.
