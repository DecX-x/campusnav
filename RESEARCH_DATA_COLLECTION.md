# Android Data-Collection Research

> Research only. This document records feasibility, platform constraints, and an implementation direction. Product source code was not changed.

## Executive Decision

The proposed capture session is feasible on Android, but it must be designed as a capability-detected pipeline rather than assuming every device can sustain every stream.

- Use CameraX `Preview`, `VideoCapture`, and `ImageAnalysis` together while the capture UI is visible. CameraX supports these use cases concurrently, but `VideoCapture + ImageAnalysis` can fail on a device or at a selected quality. See [CameraX architecture](https://developer.android.com/media/camera/camerax/architecture) and [CameraX VideoCapture](https://developer.android.com/media/camera/camerax/video-capture).
- Keep video recording and analysis as separate outputs. Use timestamps to correlate them; do not assume an analyzed frame is the same encoded frame that appears in the video.
- Start any camera, microphone, or location foreground service from a visible user action, after runtime permissions are granted. A foreground service must declare the actual service types and their type-specific permissions on Android 14+.
- Collect location and sensor samples with boot-relative monotonic timestamps. Treat altitude, optional `Location` fields, sensors, and raw GNSS as unavailable unless the device and provider report them.
- Finalize the video before extraction. For a simple nearest-frame result use `MediaMetadataRetriever`; for asynchronous extraction with returned presentation timestamps use AndroidX Media3 `FrameExtractor`.
- Use the Storage Access Framework to let the user choose one `.zip` destination. Use WorkManager or a correctly typed processing service for post-recording work, not for live camera/microphone capture.

## Repository Baseline

The repository has no root `docs/` convention. The only existing Markdown file is `app/src/main/assets/vision/README.md`, so this report is intentionally at the repository root.

| Item | Current state |
| --- | --- |
| SDK | `compileSdk` 36.1, `targetSdk = 36`, `minSdk = 24` in `app/build.gradle.kts` |
| CameraX | Version `1.4.2`; `camera-camera2`, `camera-lifecycle`, and `camera-view` are present; `camera-video` is absent |
| Media3 | No Media3 dependency is present |
| Background work | No WorkManager dependency is present |
| Current camera binding | `CampusNavScreen.kt:398-436` binds `Preview` and `ImageAnalysis` only |
| Current analysis behavior | `STRATEGY_KEEP_ONLY_LATEST`, `YUV_420_888`, and a processing gate of at least 800 ms, so the current recognizer processes at most about 1.25 frames per second |
| Current foreground service | `AndroidManifest.xml:33-36` declares only `mediaPlayback`; `NavigationService.kt:49-59` passes only `FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK` |
| Current permissions | Camera, microphone, generic foreground service, media playback foreground service, notifications, and wake lock; no camera, microphone, location, data-sync, or media-processing foreground-service permissions |

## CameraX Recording and Analysis

### Supported Shape

CameraX documents that one `Preview`, one `VideoCapture`, one `ImageAnalysis`, and one `ImageCapture` can be active at the same time. Bind all required use cases in one `bindToLifecycle` call.

`Preview + VideoCapture` is a valid combination on all devices. Adding `ImageAnalysis` is not universally guaranteed. The selected quality can also change support: a device may support the combination at a lower resolution but not at a higher one. On hardware level `FULL` or lower, CameraX may use stream sharing and duplicate a private stream for `Preview` and `VideoCapture`, increasing processing cost, latency, and battery use.

The `VideoCapture` use case is supplied by the separate `androidx.camera:camera-video` artifact. Match it to the repository's CameraX version (`1.4.2`). Configure a `Recorder` with a `QualitySelector` that has an explicit fallback, create `VideoCapture.withOutput(recorder)`, and bind it beside the existing preview and analysis use cases. Check the selected device capabilities and catch binding failure so the app can lower quality or disable analysis rather than crash. See [QualitySelector](https://developer.android.com/reference/androidx/camera/video/QualitySelector).

Audio is opt-in through `PendingRecording.withAudioEnabled()`. Use it only after `RECORD_AUDIO` has been granted. See [PendingRecording](https://developer.android.com/reference/androidx/camera/video/PendingRecording).

### Analysis Consequences

`ImageAnalysis` receives CPU-accessible buffers from a camera stream; it does not expose the encoded video stream. With `STRATEGY_KEEP_ONLY_LATEST`, CameraX keeps a latest-image buffer and overwrites an unprocessed image when analysis falls behind. It is appropriate for real-time recognition, not for guaranteeing archival delivery of every frame. The analyzer must call `ImageProxy.close()` promptly. See [Image analysis](https://developer.android.com/media/camera/camerax/analyze).

The current analyzer runs on the main executor and performs YUV conversion and recognition before closing the proxy. Adding recording will make this more sensitive to stalls. Move expensive analysis to a bounded background executor, keep the analysis resolution modest, and define an explicit sampling policy. Do not use `STRATEGY_BLOCK_PRODUCER` as a naive way to guarantee 30 FPS: blocking analysis can stall the other camera streams, including preview and recording.

If the requirement is a continuous 30 FPS visual record, make `VideoCapture` the authoritative record and extract frames from the finalized video. If the requirement is live ML input, keep `ImageAnalysis` as a sampled, lossy stream and record its actual timestamps.

### Correlation

Store `imageProxy.imageInfo.timestamp` for each analyzed image, plus rotation and dimensions. CameraX documents that timestamp details depend on the image source; see [CameraX `ImageInfo.getTimestamp`](https://developer.android.com/reference/androidx/camera/core/ImageInfo#getTimestamp()). A video recording can have its own presentation timestamps and may be variable-frame-rate, so a requested 30 FPS schedule is not proof that exactly 30 decoded frames exist per second.

## Foreground Services and Target SDK 36

`targetSdk = 36` makes the Android 14 and Android 15 target-gated rules relevant, and the app must also be tested on Android 16. Target SDK and device OS are separate: a target-36 app can run on older devices with older behavior.

| Work | Manifest service type | Type-specific manifest permission | Runtime prerequisite |
| --- | --- | --- | --- |
| Continue camera capture | `camera` | `FOREGROUND_SERVICE_CAMERA` | `CAMERA` |
| Continue microphone capture | `microphone` | `FOREGROUND_SERVICE_MICROPHONE` | `RECORD_AUDIO` |
| Continue location collection | `location` | `FOREGROUND_SERVICE_LOCATION` | `ACCESS_COARSE_LOCATION` or `ACCESS_FINE_LOCATION`, with location enabled |
| Long media processing | `mediaProcessing` | `FOREGROUND_SERVICE_MEDIA_PROCESSING` | None, but it has a time limit on Android 15+ |
| Import/export or local file processing | `dataSync` | `FOREGROUND_SERVICE_DATA_SYNC` | None, but it has a time limit on Android 15+ |

The app also needs the generic `FOREGROUND_SERVICE` permission. If one service performs multiple activities, its manifest declaration and `startForeground` type bitmask must include the actual combination, for example `camera|microphone|location`. Do not retain `mediaPlayback` merely as a generic background-work type; the current `NavigationService` is declared as media playback even though the repository does not show media playback.

Relevant rules are documented in [Foreground service types](https://developer.android.com/develop/background-work/services/fgs/service-types), [Launching a foreground service](https://developer.android.com/develop/background-work/services/fgs/launch), and [Foreground-service background-start restrictions](https://developer.android.com/develop/background-work/services/fgs/restrictions-bg-start).

- Android 12+ restricts starting a foreground service while the app is in the background. Start a capture service from a visible activity and a user action.
- Android 14+ checks the declared type and required permissions when the service is promoted. Camera, microphone, and location permissions are while-in-use permissions; creating the service from the background can fail even when a permission check reports granted.
- A location foreground service does not remove the need to reason about background-location access. Request `ACCESS_BACKGROUND_LOCATION` only if the product truly needs the relevant all-time background behavior and the distribution policy permits it.
- Android 15 limits `dataSync` and `mediaProcessing` foreground services to a shared total of about six hours per 24 hours per app, with an `onTimeout` stop requirement. This limit does not make `dataSync` or `mediaProcessing` suitable for live camera capture.
- Android 16 applies job runtime quotas to jobs running alongside a foreground service, including jobs created through WorkManager. See [Changes to foreground services](https://developer.android.com/develop/background-work/services/fgs/changes) and [Android 16 behavior changes](https://developer.android.com/about/versions/16/behavior-changes-16).

The existing `NavigationService.start()` is called from the Compose screen while the activity is visible, which is the correct timing pattern for a future user-started capture service. It currently does not own camera or location resources and does not satisfy the type configuration that those resources would require.

## Location Data

The platform `LocationManager` is available at the repository's `minSdk` and does not require a Play Services dependency. `FusedLocationProviderClient` is an alternative but would require the Google Play services location artifact. See [LocationManager](https://developer.android.com/reference/android/location/LocationManager) and [FusedLocationProviderClient](https://developers.google.com/android/reference/com/google/android/gms/location/FusedLocationProviderClient).

For every location callback, store the provider and an explicit presence flag or `null` for optional values. `LocationManager`-generated locations guarantee valid latitude, longitude, Unix time, elapsed-realtime time, and horizontal accuracy. Other fields are optional. See [Location](https://developer.android.com/reference/android/location/Location).

| Field | API | Meaning and storage rule |
| --- | --- | --- |
| `provider` | `getProvider()` | Provider name; preserve it and allow `null` for arbitrary/incomplete locations |
| `latitude_deg` | `getLatitude()` | Degrees; valid range -90 to 90 |
| `longitude_deg` | `getLongitude()` | Degrees; valid range -180 to 180 |
| `horizontal_accuracy_m` | `getAccuracy()` with `hasAccuracy()` | 68% horizontal uncertainty radius; coarse permission can obfuscate the result |
| `altitude_wgs84_m` | `getAltitude()` with `hasAltitude()` | Optional height above the WGS84 reference ellipsoid |
| `vertical_accuracy_m` | `getVerticalAccuracyMeters()` with `hasVerticalAccuracy()` | Optional 68% altitude uncertainty; API 26+ |
| `speed_mps` | `getSpeed()` with `hasSpeed()` | Optional speed in metres per second; may use GNSS Doppler information |
| `bearing_deg` | `getBearing()` with `hasBearing()` | Optional direction of travel in [0, 360), not device orientation |
| `elapsed_realtime_ns` | `getElapsedRealtimeNanos()` | Monotonic time since boot; use for ordering and cross-sensor correlation |
| `timestamp_epoch_ms` | `getTime()` | Wall-clock time for display/export; do not use it to order samples |

Do not serialize an absent altitude, speed, bearing, or accuracy as zero. Record the `Location` timestamp at callback receipt without replacing it with the callback delivery time. Check location age when using cached results; `getLastLocation()` can be old.

## Altitude and Barometer Limits

`Location.getAltitude()` is explicitly above the WGS84 reference ellipsoid, not mean sea level. Android 14 (API 34) adds optional `getMslAltitudeMeters()` and `getMslAltitudeAccuracyMeters()`. `AltitudeConverter` can convert WGS84 altitude to mean sea level using the platform model; `addMslAltitudeToLocation` is API 34, may take seconds, and must run off the main thread. `tryAddMslAltitudeToLocation` is API 35 and is useful after the model data has been loaded. See [AltitudeConverter](https://developer.android.com/reference/android/location/altitude/AltitudeConverter).

For this app's `minSdk = 24`, store both `altitude_wgs84_m` and optional `altitude_msl_m` with their separate accuracies and source. Gate API 34+ calls. Never relabel an ellipsoid value as MSL.

`Sensor.TYPE_PRESSURE` reports atmospheric pressure in hPa; it is not an absolute MSL altitude sensor. A barometric altitude estimate needs a reference pressure/altitude and is affected by weather, temperature, indoor HVAC, and sensor bias. Record `pressure_hpa` and calibration metadata if used, but do not claim absolute MSL altitude from pressure alone. See [SensorEvent](https://developer.android.com/reference/android/hardware/SensorEvent) and [Sensor](https://developer.android.com/reference/android/hardware/Sensor#TYPE_PRESSURE).

## Sensors and Time

Use `SensorManager.getDefaultSensor(type)` and treat `null` as unavailable. The default sensor may be a composite or filtered sensor; use `getSensorList(type)` when the selected physical sensor matters. A call to `registerListener` returns whether registration succeeded, but the requested sampling period is only a hint and events can arrive faster or slower. See [SensorManager](https://developer.android.com/reference/android/hardware/SensorManager).

- Store `SensorEvent.sensor.type`, sensor identity, `accuracy`, the complete `values` array, and `SensorEvent.timestamp`.
- `SensorEvent.timestamp` is the event time in nanoseconds and uses the same time base as `SystemClock.elapsedRealtimeNanos()` for a given sensor. It is not the callback delivery time. See [SensorEvent](https://developer.android.com/reference/android/hardware/SensorEvent#timestamp).
- For rates above 200 Hz, Android requires `HIGH_SAMPLING_RATE_SENSORS`; ordinary IMU collection should choose a rate supported by the device.
- Unregister listeners when the capture ends. Non-wake-up sensor events can be lost while the application processor is suspended; a partial wake lock prevents that sleep at a battery cost. The current service already acquires a partial wake lock, but the resulting power behavior still needs device testing.

### Cross-Subsystem Timestamps

`Location.getElapsedRealtimeNanos()` and `SensorEvent.timestamp` are suitable for monotonic ordering during one boot. Camera2's `CaptureResult.SENSOR_TIMESTAMP` is comparable to elapsed realtime only when `CameraCharacteristics.SENSOR_INFO_TIMESTAMP_SOURCE` is `REALTIME`. If the camera source is `UNKNOWN`, its timestamps are only guaranteed comparable to other captures from that camera. See [CaptureResult.SENSOR_TIMESTAMP](https://developer.android.com/reference/android/hardware/camera2/CaptureResult#SENSOR_TIMESTAMP) and [SENSOR_INFO_TIMESTAMP_SOURCE](https://developer.android.com/reference/android/hardware/camera2/CameraCharacteristics#SENSOR_INFO_TIMESTAMP_SOURCE).

Therefore, include the following in the export manifest:

- `timestamp_epoch_ms` for human-readable dates;
- `elapsed_realtime_ns` for location and sensor rows;
- `camera_timestamp_ns` and the camera timestamp source/timebase for analysis rows;
- `requested_time_ms` and, when available, actual `presentation_time_ms` for extracted video frames;
- device OS/API level and whether each capability was available.

Do not compare boot-relative values across devices or across reboot cycles.

## Raw GNSS Measurements

`LocationManager.registerGnssMeasurementsCallback` is available from API 24 and requires `ACCESS_FINE_LOCATION`. The reference API states that measurements arrive only while `GPS_PROVIDER` is enabled and the client app is in the foreground. Not all chipsets support measurement updates. On API 31+, preflight with `LocationManager.getGnssCapabilities().hasMeasurements()`; on older versions handle a failed registration, no callback, or the legacy unsupported status. See [LocationManager GNSS callbacks](https://developer.android.com/reference/android/location/LocationManager#registerGnssMeasurementsCallback(java.util.concurrent.Executor,android.location.GnssMeasurementsEvent.Callback)) and [GnssCapabilities](https://developer.android.com/reference/android/location/GnssCapabilities).

When available, persist `GnssMeasurementsEvent.getClock()` and every `GnssMeasurement` rather than only a count. Useful fields include SVID, constellation, `getTimeOffsetNanos()`, received satellite time, C/N0, pseudorange rate, accumulated-delta-range state/value, and carrier frequency/phase when the corresponding `has...()` method is true. These are raw receiver measurements, not a guaranteed computed position. See [GnssMeasurementsEvent](https://developer.android.com/reference/android/location/GnssMeasurementsEvent) and [GnssMeasurement](https://developer.android.com/reference/android/location/GnssMeasurement).

For background collection, start the location foreground service while the activity is visible and test the callback on the target device matrix. The API's foreground/provider conditions and chipset capability remain separate from the foreground-service permission model. Android R devices before the relevant QPR1 release have a documented raw-measurement crash caveat; use the AndroidX compatibility API for that legacy case.

## Post-Recording Frame Extraction

Extract only after CameraX has finalized and closed the recording output.

### MediaMetadataRetriever

`MediaMetadataRetriever.getFrameAtTime(timeUs, OPTION_CLOSEST)` accepts microseconds and returns the frame closest to the requested position, but there is no guarantee that an exact timestamped frame exists. `OPTION_CLOSEST_SYNC`, `OPTION_PREVIOUS_SYNC`, and `OPTION_NEXT_SYNC` select keyframes and are usually cheaper but less precise. See [MediaMetadataRetriever](https://developer.android.com/reference/android/media/MediaMetadataRetriever).

For a requested 30 FPS schedule, generate `requestedTimeUs = frameIndex * 1_000_000L / 30L`, use `OPTION_CLOSEST` when nearest-frame semantics are acceptable, and record the requested timestamp. The returned `Bitmap` does not by itself prove the actual presentation timestamp, so use the video timeline for validation.

### AndroidX Media3 FrameExtractor

The `androidx.media3:media3-inspector-frame` artifact provides `FrameExtractor.getFrame(positionMs)`, which returns a future containing a `Bitmap` and `presentationTimeMs`. Its default seek parameters are exact, so the decoder may process intermediate frames from the preceding keyframe. Configuring `SeekParameters.CLOSEST_SYNC` can improve speed when exact precision is unnecessary. The API is asynchronous and the extractor must be closed. See [FrameExtractor](https://developer.android.com/reference/androidx/media3/inspector/frame/FrameExtractor) and the [Media3 inspector-frame source](https://github.com/androidx/media/blob/release/libraries/inspector_frame/README.md).

Media3 is not currently in this repository. If selected, add a version-compatible artifact and keep all Media3 modules on the same version. Downscale during extraction when full resolution is unnecessary to reduce memory and processing cost.

## SAF and ZIP Export

For a user-triggered single-file export, launch `Intent.ACTION_CREATE_DOCUMENT` with MIME type `application/zip`, an `EXTRA_TITLE`, and `CATEGORY_OPENABLE`. The returned content URI can be written through `ContentResolver.openOutputStream(uri)`. The Storage Access Framework lets the user choose a provider without the app requesting broad shared-storage access. See [Open files using the Storage Access Framework](https://developer.android.com/guide/topics/providers/document-provider), [`ACTION_CREATE_DOCUMENT`](https://developer.android.com/reference/android/content/Intent#ACTION_CREATE_DOCUMENT), and [ContentResolver](https://developer.android.com/reference/android/content/ContentResolver).

If export continues in a worker after the activity returns, persist the URI grant when the selected provider supports it, or copy from app-private files while the temporary grant is still valid. Do not pass a raw filesystem path as the only reference to a user-selected document.

Use `java.util.zip.ZipOutputStream` over the selected output stream and write entries incrementally. A practical archive layout is:

```text
manifest.json
video/video.mp4
analysis/frames/frame_000001.jpg
telemetry/location.csv
telemetry/sensors.csv
telemetry/gnss.jsonl
```

Use UTF-8, quote CSV values, include units in the schema, preserve nullable fields, and write the actual device/capability/timebase metadata. Do not retain all decoded frames in memory before creating the archive.

## WorkManager and Foreground Processing

WorkManager is appropriate for retryable post-recording operations such as reading a finalized video, extracting a bounded set of frames, building the ZIP, and reporting progress. It is not the mechanism for live camera or microphone capture.

For work that can exceed the ordinary worker execution window, use a long-running `CoroutineWorker` with `getForegroundInfo()`/`setForeground()` and a notification. WorkManager runs a foreground service on the app's behalf, so a target-34+ app must merge a correctly typed `SystemForegroundService` declaration and pass the matching type in `ForegroundInfo`. See [WorkManager long-running workers](https://developer.android.com/develop/background-work/background-tasks/persistent/how-to/long-running) and [CoroutineWorker](https://developer.android.com/reference/androidx/work/CoroutineWorker).

On Android 16, a long-running WorkManager worker can still consume the app's job quota because it uses JobScheduler underneath. For a very long local media operation, compare a direct `mediaProcessing` foreground service against WorkManager and handle the Android 15 six-hour processing limit. A user-initiated data-transfer job is a separate API introduced in Android 14 and is primarily for user-requested network transfers; it has no Jetpack WorkManager implementation. See [User-initiated data transfer](https://developer.android.com/develop/background-work/background-tasks/uidt). A local ZIP export should not be described as a UIDT network transfer merely to avoid quotas.

## Recommended Archive Schema

Use a manifest-driven schema so missing capabilities are explicit:

```json
{
  "schema_version": 1,
  "target_sdk": 36,
  "video": {"requested_fps": 30, "actual_fps": null},
  "timestamps": {
    "location_and_sensor": "elapsed_realtime_ns",
    "camera": "source-dependent; see camera_timestamp_source"
  },
  "capabilities": {
    "image_analysis": true,
    "barometer": false,
    "gnss_measurements": false,
    "msl_altitude": false
  }
}
```

Recommended row fields are:

- Location: `provider`, `latitude_deg`, `longitude_deg`, `horizontal_accuracy_m`, `altitude_wgs84_m`, `altitude_msl_m`, `vertical_accuracy_m`, `speed_mps`, `bearing_deg`, `timestamp_epoch_ms`, and `elapsed_realtime_ns`.
- Sensor: `sensor_type`, `sensor_name`, `accuracy`, `values[]`, `timestamp_ns`, and requested/observed sampling metadata.
- GNSS: event clock fields, measurement time offset, SVID, constellation, signal quality, pseudorange-rate fields, and presence/state flags for optional carrier/ADR fields.
- Analysis/video: requested time, actual available timestamp, rotation, width, height, image format, and video presentation time when known.

## Validation Matrix

Before implementation is considered complete, test at least API 24/30/34/35/36 and more than one camera hardware tier.

- Bind and record `Preview + VideoCapture + ImageAnalysis` at the selected quality; verify the fallback when binding fails.
- Record with and without microphone permission, then stop and finalize cleanly.
- Lock the screen, background the app, revoke permissions, and stop the service from the notification.
- Test absent pressure sensor, absent GNSS measurement capability, coarse location, missing optional altitude/speed/bearing, and provider disabled.
- Compare location, sensor, camera, and extracted video timestamps over a session and record the camera timestamp source.
- Cancel and retry frame extraction/export with insufficient storage and a revoked SAF URI grant.
- Verify ZIP contents, UTF-8 encoding, nullable fields, archive size, and that extraction does not hold all bitmaps simultaneously.
