# CampusNav — YOLO & metric-map update

This updates the **existing CampusNav app**: original camera UI, microphone
visualization, menu, `AndroidSpeechAsr`, `AndroidTtsEngine` and navigation service
are preserved. Only the visual-localization backend is migrated from MobileNet
to the **trained YOLO26n detector**, empirical object range and metric map.
See [OBJECT_DEPTH.md](OBJECT_DEPTH.md) for mathematics, research
references, data audit, experimental evidence and remaining calibration work.

Branch: `feature/yolo-object-depth-localization`.
Package: **`com.example.campusnav`**, app name **CampusNav**, version code 3.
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
2. Tap **Deteksi gambar dengan YOLO** to see boxes/classes/confidence.
3. Select the physical landmark and target room, and enter **the camera heading
   when that photo was taken**, plus its FOV. Current phone IMU is not used.
4. Enable explicit experiment mode only if you accept the unvalidated assumptions.
5. Tap **Uji koordinat & rute ke tujuan**. It shows an experimental route or the
   reason it cannot produce one. Unmapped rooms are selectable for negative tests.
6. Optionally enter surveyed camera X/Y to get position error for this one sample.
   No ground truth means unknown accuracy, not 100%.
7. Save a JSON diagnostic with model/map/image hashes, boxes, pose, route and error.

One photo is never duplicated to simulate three independent frames. Changing
inputs invalidates the old report; photo results never become live camera fixes.
Regression coverage includes 42 actual TFLite output fixtures checked against
Python NMS, all 64 mapped room-pair routes compared with a separate Floyd–Warshall
oracle, stale/future fixes, heading loss, draft/calibration gates and image-test
success/failure cases. Device smoke/UI tests are compiled but require a phone.

Latest correction: **126 JVM tests passed**, debug APK + Android-test APK built,
lint completed without errors (nonfatal warnings remain), and **5/5 device tests
passed on the Galaxy A36 / Android 16**. These cover original package identity,
native detector, original Settings navigation and image loading/EXIF. CampusNav
was upgraded in place and its restored camera/voice-panel UI was checked on the
phone. Exact checksums/status are in `BUILD_VERIFICATION.json`.
