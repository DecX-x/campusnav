# CampusNav Vision Runtime: Research and Decisions

## Scope and hardware

Target is the Galaxy A36 family, assumed to use Snapdragon 6 Gen 3 until the
phone's exact regional SKU is checked. The project does not yet have a
connected-device measurement for this model or this application. ModelBench
already provides a CPU thread and optional GPU benchmark for the same target;
its measurements must be run on the actual phone before selecting an
accelerator.

## Research findings

The workspace's sourced research review (`OpenOrbs/RESEARCH_INFERENCE_AND_TIMELINE.md`,
sections **MobileNetV4 and Vision Runtime** and **LiteRT and Accelerator Plan**)
records these constraints and primary sources:

- MobileNetV4 Conv-S is the first candidate because it is the smallest listed
  convolution-only profile. The paper's Pixel 6/S23 latency is not an A36
  result: <https://arxiv.org/abs/2404.10518>.
- LiteRT delegates only accelerate supported operations; a delegated graph can
  still contain CPU partitions. CPU is the correctness baseline; benchmark the
  exact converted model before adopting GPU/NPU:
  <https://developers.google.com/edge/litert/performance/delegates>.
- Qualcomm QNN/HTP is a separate runtime/delegate path and is only an option
  when its exact device backend and packaged runtime are supported:
  <https://developers.google.com/edge/litert/android/npu/qualcomm>.
- NNAPI is deprecated in Android 15's migration guidance; this implementation
  does not add an NNAPI delegate:
  <https://developer.android.com/ndk/guides/neuralnetworks/migration-guide>.
- LiteRT `CompiledModel` accelerator selection is a runtime migration, not a
  property inherited by the existing `org.tensorflow.lite.Interpreter` API:
  <https://developers.google.com/edge/litert/android>.
- CameraX analysis should use a bounded latest-frame queue. CampusNav already
  uses `STRATEGY_KEEP_ONLY_LATEST`; inference is rate-limited to about 1.25 Hz
  (`800 ms`) rather than trying to process every camera frame.

## Changes applied

1. **Moved analysis off the UI thread.** CameraX analyzer, interpreter init,
   inference, and interpreter release share a single `CampusNav-Vision`
   executor. Camera frames are still closed in `finally`, and analyzer removal
   is tied to view disposal.
2. **Bounded camera-analysis resolution.** ImageAnalysis requests 1280x720 and
   lets CameraX fall back to the closest lower supported size. This avoids an
   unnecessarily large YUV surface when the device can provide a smaller one.
3. **Fused YUV sampling and preprocessing.** The old path converted the entire
   camera frame to a full-resolution `IntArray`, allocated another resized
   array, then packed another tensor buffer. The new camera path samples the
   Y/U/V planes at the model input grid, applies orientation/crop mapping and
   bilinear interpolation, and writes directly into one reusable input buffer.
   Coordinate maps, input/output buffers, and channel lookup tables are reused.
4. **Corrected runtime contracts.** The model input is validated as fixed NHWC
   `[1,H,W,3]`; output class count uses the final tensor dimension. FLOAT32,
   UINT8, and INT8 tensors have explicit paths. FLOAT32/quantized logits are
   converted to softmax confidence before applying the 0.6 abstention threshold.
5. **Mmap-safe asset and resource cleanup.** The model remains uncompressed
   (`noCompress += "tflite"`), and asset/file descriptors are scoped and closed
   after mapping.
6. **Retained measured-baseline policy.** No GPU, NNAPI, or QNN dependency was
   added to CampusNav. The current two-thread CPU Interpreter remains the safe
   fallback; thread count and delegate choice should be selected using
   ModelBench on the actual A36.
7. **Added opt-in live telemetry.** CampusNav now declares coarse/fine
   location and activity-recognition permissions. The menu's live telemetry
   action starts foreground-only updates for GNSS/network location, step
   counter/detector when permission and hardware allow, or an explicitly marked
   accelerometer fallback. It registers the useful continuous motion/context
   sensors (accel, gyro, magnetic field, linear acceleration, gravity, rotation
   vector, light and proximity) and reports the full sensor inventory/which
   registrations succeeded. It does not start background location service.

## Indoor location/step evidence

- CampusNav previously had no location permission or `SensorManager` reader;
  OpenOrbs recorded telemetry, but its sample screen only replayed it.
- Batch 1 contains 126,289 sensor event rows, including 10,085 accelerometer
  rows. The step detector and step counter are present in the device inventory
  but were not registered in that recording, so there are no hardware step
  events to treat as ground truth.
- Batch-1 location fixes are weak indoors: accurate (`<=10 m`) coordinates
  exist mainly in the first few annotated spans; several later spans have no
  fixes under 10 m. Adjacent early label centers differed by only roughly
  0.1–0.4 m while reported accuracy was about 7–9 m. Do not use those readings
  to distinguish neighboring corridor nodes or derive precise indoor step
  counts.
- The 100-sample Settings replay includes each sample's nearby sensor events,
  location, camera metadata, GNSS measurements/status and NMEA, plus the full
  session sensor catalog. Accelerometer peak-pair estimates are retained as
  sensor diagnostics. Route edge steps use the supplied sketch's relative
  geometry scaled so `koridor_a` → `depan_lab_b508` equals the user-provided
  eight-step reference. This is a one-anchor estimate, not surveyed distance;
  the sketch has no map-to-GNSS coordinate transform.
- The MobileNetV4 itself is still a vision classifier. Runtime telemetry is
  used for step progress/context and shown alongside the prediction; it is not
  fused into a learned multimodal classifier. True GPS-to-floorplan fusion
  requires a georeferenced floor plan and good indoor positioning, neither of
  which is present in these datasets.

The direct sampler stretches the full oriented/cropped camera image to the
model's input size, matching the training preprocessing contract. It supports
all `YUV_420_888` row/pixel strides and `ImageInfo.rotationDegrees`.

**Benchmark caveat:** `ModelBench/app/.../TfliteRunner.kt` currently center-crops
the source to square before resize, while the CampusNav training/export
contract stretches to square. Its model-only CPU/GPU timings are still useful,
but do not use its current image predictions as an accuracy-equivalent
comparison for the CampusNav model until the geometry is made selectable.

## Required A36 verification

When the phone is connected, compare the previous and optimized app/model with
identical camera size, model, lighting and thermal starting state:

- warm up at least 20 runs, then collect at least 200 inference samples;
- measure model-only and end-to-end p50/p95/p99, plus inference cadence;
- compare output top-1 and scores against the old RGB/CPU reference on saved
  camera frames before accepting preprocessing changes;
- run 10 minutes camera-only, vision at 1.25 Hz, and vision + ASR; record
  temperature, CPU, memory and dropped/late frames;
- in ModelBench compare CPU threads 1/2/3/4 and GPU separately; only test QNN
  if the exact backend is available on the phone;
- re-check detection accuracy and false location transitions on a held-out
  recording. Do not infer A36 latency from the MobileNetV4 paper.

No claim of NPU execution or A36 latency is made by the code change itself.
