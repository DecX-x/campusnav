# CampusNav — YOLO & metric-map update

This updates the **existing CampusNav app**: original camera UI, microphone
visualization, menu, `AndroidSpeechAsr`, `AndroidTtsEngine` and navigation service
are preserved. Only the visual-localization backend is migrated from MobileNet
to the **trained YOLO26n detector**, empirical object range and metric map.
See [OBJECT_DEPTH.md](OBJECT_DEPTH.md) for mathematics, research
references, data audit, experimental evidence and remaining calibration work.

Branch: `feature/yolo-object-depth-localization`.
Package: **`com.example.campusnav`**, app name **CampusNav**, version code 5.
ARM64 APK upgrades CampusNav in place with the same signing key; it is NOT a
separate Object Depth application. Do not uninstall the existing app or erase
its data to install this update. The earlier separate-package interpretation
was incorrect and has been removed from the launcher/code path.

```bash
cd /home/aezersx/files/University/ta-object-depth
bash gradlew :app:testDebugUnitTest :app:assembleDebug :app:lintDebug --no-daemon
adb install -r app/build/outputs/apk/debug/app-debug.apk
# Manual device-test deployment avoids uninstalling/resetting the user's app:
bash gradlew :app:assembleDebugAndroidTest --no-daemon
adb install -r -t app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb shell am instrument -w com.example.campusnav.test/androidx.test.runner.AndroidJUnitRunner
```

## Start

Grant camera/microphone access as in the original app. Open the existing gear
icon/menu → **Pengaturan CampusNav** for physical landmark selection, map import,
camera alignment, FOV and test tools. The original voice panel still receives
ASR transcripts and TTS responses. Existing B508/B506/lab aliases resolve only
to matching rooms on the metric map, never the old placeholder routing graph.
Select actual physical landmark, align camera to a known
map axis (hold phone upright/level), and measure FOV for the camera mode. The
bundled map/calibration are **not verified**. Normal mode deliberately rejects
unobservable/unvalidated coordinates. Explicit experiment mode allows a labeled
assumed-horizontal-range demonstration, not a claim of accurate navigation.
Choose a mapped room or speak its full name; refresh directions after a fresh
observation. No automatic arrival from estimated steps.

Use **Import / perbarui denah JSON** to load a newly exported metric map on the
phone without rebuilding. Import validates structure/geometry and preserves its
draft status. The original bundled/source JSON is not overwritten. Camera alignment
is reset after import. App-private imported map persists across restarts.

## Results and limitations

- 42 detector annotations: 36 train / 6 held-out kursi only.
- PyTorch→LiteRT numeric parity passed on 42 identical desktop inputs.
- Actual shipped LiteRT, fixed 640 letterbox, confidence 0.35:
  held-out detections 5/6 matched at IoU≥0.5.
- Conditional empirical range MAE ~0.534 m on those 5 matches, **not camera XY error**.
- Runtime bbox/range gates accept 4/6 held-out samples, MAE ~0.510 m on accepted 4;
  actual pose coverage additionally needs heading, identity and map/calibration.
- Independent surveyed XY ground truth is still unavailable. Native detector,
  image loading and Settings UI tests now pass on the Galaxy A36 (Android 16),
  but this does not establish 100% accuracy, campus XY error or spoken-command
  recognition accuracy in field conditions.

Machine-readable provenance/results: `app/src/main/assets/object_depth/`.
Tools: `tools/evaluate_object_depth.py`, `tools/verify_yolo_litert.py`, and
`tools/evaluate_xy.py` with a blank surveyed-position template.

The old worktree, local ASR changes and prior backups are not modified. No new
training is started by app build. Keep a human companion for prototype route tests.

## Settings → image and destination test

Open the existing **Pengaturan** gear → **Uji gambar & tujuan**. Live analysis
and ASR listening are suspended while settings/testing is open. Returning to
CampusNav restarts the original listening flow; fresh YOLO observations are
required, and camera alignment is required again after a lifecycle pause.

1. Choose an image using the Android file picker; decoding handles EXIF rotation
   and downsampling, with a 25 MB limit. Images stay on the device.
2. Tap **Deteksi gambar dengan YOLO**. Coordinate calculation now runs immediately,
   independently of any destination, and the map is displayed with its camera marker
   as soon as a valid estimate exists. Invalid estimates show X/Y dashes and the reason.
3. Set the photo's map direction using **→ Kanan / ↑ Atas / ← Kiri / ↓ Bawah**.
   The automatic corridor experiment no longer asks for manual FOV: it adjusts box
   size for available EXIF focal/zoom and image aspect, then solves circle/segment
   intersections on the graph. If ratio differs, the crop is **assumed centered**;
   camera crop/EXIF does not prove it. Manual FOV remains only for the optional
   non-automatic mode. Current phone IMU is never substituted for past photo heading.
   Parameter edits recompute coordinates without rerunning YOLO; a new photo clears
   the previous heading/ground truth.
4. The photo page is explicitly labeled an experiment/simulation by default.
   If exactly one detected class matches exactly one mapped landmark, it can use
   that association under the stated assumption that the physical instance matches.
   Multiple possible landmarks/objects are not guessed. Manual landmark selection
   remains available. This does not enable experiment mode on Home.
5. Below the coordinates/map, choose **Tambahkan tujuan ruangan** and tap
   **Hitung langkah ke ruangan**. It shows total distance, summed per-leg step estimates
   and each straight/turn leg. Unmapped targets are rejected. Selecting a target
   never changes the camera coordinates.
6. Optionally enter surveyed camera X/Y under **Ground truth & laporan akurasi**.
   This reports position error for this one sample.
   No ground truth means unknown accuracy, not 100%.
7. Save a JSON diagnostic with model/map/image hashes, boxes, pose, route and error.

One photo is never duplicated to simulate three independent frames. Changing
inputs invalidates the old report; photo results never become live camera fixes.
Photo geometry/report are derived synchronously from current inputs: selecting
the same Auto/parameter again cannot leave a cleared result stuck at “Menghitung”.
Missing heading and source-aspect mismatch are explained together, with actual
image dimensions. Automatic mode logs its EXIF and centered-crop assumptions;
uncertainty remains until the actual camera/crop pipeline is calibrated.
Home retains the original camera/ASR/TTS UI. The coordinate status is always visible;
once live calibration and three fresh observations yield a valid pose, X/Y and
a compact blue-marker map appear automatically. Missing calibration, stale data
or ambiguity show a pending/rejection reason, never fabricated location numbers.

Regression coverage includes 42 actual TFLite output fixtures checked against
Python NMS, all 64 mapped room-pair routes compared with a separate Floyd–Warshall
oracle, stale/future fixes, heading loss, draft/calibration gates and image-test
success/failure cases. A **7 m printer dataset image** also checks that camera
direction left/180° resolves to horizontal **Ruas 03**, while up/90° would resolve
to vertical **Ruas 02**. The result card labels its chosen graph segment. See
`BUILD_VERIFICATION.json` for the latest test run,
including real native photo→coordinate→map→goal→steps UI coverage.

Latest prior device run passed on the Galaxy A36 / Android 16. The current
direction-specific printer test is compiled but ADB disconnected before it could
run. The actual 7 m printer photo and denah geometry have a JVM regression: left/
180° selects horizontal Ruas 03; up/90° selects vertical Ruas 02. Both are
different valid results for different assumed camera headings. See
`validation/device_printer_corridor_segment.txt` after reconnecting the phone.
The latest host suite has **149 JVM tests passed**, debug/Android-test APKs built,
and lint with no errors. The final direction-specific connected-device test remains
pending: ADB disconnected. Use **← Kiri 180°** for a camera on horizontal Ruas 03
facing the printer at its left junction; **↑ Atas 90°** points toward the vertical
branch and can yield Ruas 02. Check `BUILD_VERIFICATION.json` for device-test status;
no field XY accuracy is claimed.

The additional native UI workflow test runs real YOLO on a known image with a
synthetic range/map fixture: it verifies coordinate/map display before a target
and step display afterward. It is an interaction/math regression test, not an
independent field-position accuracy measurement.
The latest negative/reselection regressions also verify that missing photo heading
produces a real reason/report and reselecting unchanged Auto cannot leave an
indefinite loading label.
