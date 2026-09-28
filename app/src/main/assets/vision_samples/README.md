# CampusNav 100-sample vision test bundle (two sessions)

`samples.json` and `images/` are generated from the read-only OpenOrbs sessions
by:

```bash
cd /home/aezersx/files/University/train
source .venv/bin/activate
python tools/export_mobile_test_samples.py
```

The default bundle combines `data_batch_1` and `data_batch_2`; pass `--datasets`
to change the inputs. It contains 100 frame copies and each frame's nearby raw accelerometer,
gyroscope, magnetometer, other sensor events, location, camera-frame metadata,
GNSS measurements/status, and NMEA callbacks. It does not edit the source
dataset. Annotation label aliases are display-only; the model output order is
unchanged.

The source session is a 30-fps video. Test images are therefore nearest video
frames selected at derived two-step accelerometer waypoints, not photos
originally captured every two steps. The minimap connects annotated location
transitions from both session routes. The `koridor_a` → `depan_lab_b508` map
edge is calibrated to the user-provided reference of about 8 steps; other
map-edge estimates are proportional to that sketch segment. Accelerometer
peak-pair counts are stored per edge for comparison. The sketch is not to scale
and is not a live pedometer, surveyed floor plan, or validated walking route.
