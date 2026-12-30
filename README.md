# ROADCOUNT Linear v1.0.7 — speed + trajectory analysis

A **linear-road-only** Android traffic recording and analysis application. It contains no junction survey, intersection arms, turning movements, entry/exit zones or OD workflow.

## What this build adds

- Portrait and landscape layouts with automatic CameraX target-rotation updates.
- Full camera/video frame shown with FIT_CENTER (no crop at image edges).
- CameraX live video recording saved under `Movies/ROADCOUNT`.
- Import and analyse recorded video.
- MediaPipe EfficientDet-Lite0 on-device broad vehicle detection.
- Persistent vehicle IDs, coloured bounding boxes and per-vehicle trajectory tails.
- Trajectories remain drawn after a vehicle leaves the frame and remain visible through device rotation; they clear only on Reset (the session has a bounded history limit for memory safety).
- Configure 1–12 road lanes and enter an individual width in metres for each lane.
- Draw each longitudinal lane boundary over the fixed camera view by tapping its far/up-road endpoint followed by its near/down-road endpoint. Mark boundaries from the left-most edge to the right-most edge in the displayed image. A road with N lanes requires N+1 boundaries (2 taps per boundary).
- Each vehicle is assigned to the lane polygon containing its bounding-box bottom-centre point. Lane ID and declared width are shown on the overlay and exported to CSV. Lane counts appear in analytics.
- Place an arbitrary angled/vertical/horizontal count gate by tapping two endpoints across the road. The finite gate segment counts crossings only where the vehicle crosses the drawn segment. The gate can also be dragged to reposition it.
- Direction counts A→B and B→A are defined relative to the order of the two gate endpoints.
- 15-minute count bins and per-lane totals retained as supporting traffic survey metrics.
- Two-point known-distance speed calibration and four-point road-plane homography calibration.
- Timestamped per-track speed observations, median/mean/minimum/maximum speed, sample count, calibration mode and speed quality.
- Transparent coloured trajectory contrails retained after a vehicle leaves the frame.
- Toggleable trajectory-density heatmap on the video view.
- CSV export with separate TRACK, SPEED_SAMPLE, POINT and INTERVAL rows, including timestamped speed samples and real-world positions when calibrated.
- Detailed Indian vehicle class review and manual count support.

## Fixed tripod and lane setup — recommended workflow

1. Mount the phone firmly on a tripod. Avoid panning, shaking, autofocus hunting and zoom changes during a survey.
2. Select the final phone orientation **before** configuring lanes and speed calibration. Landscape usually gives a wider horizontal road view and is useful for covering more side-by-side lanes; portrait is useful when the road extends deeper through the frame. FIT_CENTER preserves the full source frame rather than cropping it.
3. Tap **LANES**. Enter the number of lanes (1–12) and widths as comma-separated metres (for example `3.5,3.5,3.25`).
4. Mark all N+1 longitudinal lane boundaries in the preview. For each boundary tap the far/up-road end first, then the near/down-road end. Progress from the left-most road edge across to the right-most edge. The app forms lane quadrilaterals between adjacent boundaries.
5. Tap **SET LINE**, then tap two points that form a transverse count gate across the lanes. You may draw a horizontal, vertical or angled line. Drag the finished gate to shift it without erasing existing trajectory history or counts.
6. Start **RECORD**. Live detection boxes, IDs, lane labels, and coloured trajectories are drawn over the camera feed. Each tracked vehicle is counted once when its ground-contact estimate crosses the configured gate segment.
7. Tap **STOP** to finish saving the original MP4. Use **ANALYSE VIDEO** to process an existing recording.
8. Configure **SPEED CAL** using either two-point known-distance calibration or full road-plane calibration. Recalibrate after a camera viewpoint, zoom, or orientation change.
9. Use **ANALYTICS** for speed summaries, V85, lane-wise mean speed, supporting per-lane and directional totals. Toggle **HEATMAP** to display accumulated trajectory density. Use **EXPORT CSV** for track summaries, every retained speed sample, lane metadata and trajectory points.
10. **RESET** clears the survey tracks, counts and visible tails. Lane layout and count-gate geometry are saved locally for the next session.

## How lane geometry works

Lane boundaries are manually marked on the image and stored in normalized source-frame coordinates. Each adjacent pair of boundaries defines a quadrilateral lane polygon. The tracker assigns a vehicle to a lane using the bottom-centre of its detection box, which approximates the tyre/road contact location. The width entered for each lane is stored as a survey attribute; it does not automatically move the drawn boundaries or geometrically scale the image. If the tripod is moved, zoom changes, the road view changes, or a different camera is used, reconfigure lane geometry and calibration.

The current lane boundary is a straight segment between its two marked endpoints. This works for relatively straight road sections; strongly curved/diverging lanes may need a future multi-point boundary editor.

## Vehicle detection and classification scope

The bundled EfficientDet-Lite0 COCO model proposes broad classes such as car, motorcycle, bus, truck and bicycle. It does not automatically distinguish Indian auto-rickshaws, LCV subtypes, axle groups, or all detailed IRC classes. Detailed subclasses are operator-confirmed through the class review workflow or manual counts until an Indian-road-trained model is developed and validated.

## Speed calibration

- **Two-point:** tap two known road points and enter the real distance. This is a local scale approximation and can be inaccurate across large perspective/depth changes.
- **Road-plane:** tap four road-plane corners in order (near-left, near-right, far-right, far-left), then enter real road width and length. The homography is valid for the calibrated planar surface.
- Speed uses the bottom-centre of vehicle detections and frame timestamps. A fixed camera and stable IDs are essential. These values are not enforcement-grade and must be compared with reference measurements before use in formal studies.

## Build

- JDK 17, Gradle 8.9, Android Gradle Plugin 8.7.3.
- compileSdk 35, minSdk 26, MediaPipe Tasks Vision 0.10.35.
- The 4.6 MB EfficientDet-Lite0 INT8 model is downloaded from the model bucket during Gradle preBuild and SHA-256 checked. Internet access is needed for the first build.
- GitHub Actions workflow: `.github/workflows/android.yml`. Push to `main` and download artifact `ROADCOUNT-Linear-v1.0.5-multilane-debug`.

## Accuracy and limitations

- Tracking uses a lightweight greedy centroid association tracker, not production-grade ByteTrack/DeepSORT. Dense traffic, similar adjacent vehicles, occlusion and dropped frames can cause ID switches or missed/double counts.
- Live analysis uses CameraX keep-latest backpressure and may skip frames under load. Imported video is sampled at 5 fps in this prototype; fast crossings may be missed.
- COCO EfficientDet-Lite0 is generic, not trained specifically for Indian roads. Small distant vehicles, night, rain, blur and occlusion reduce detection quality.
- Lane assignment depends on correctly marked polygons and the bottom-centre anchor. Vehicles crossing lane markings or partially occluded at the configured gate can be assigned incorrectly.
- The per-track trail is retained after the vehicle leaves the field of view, but the session retains a bounded number of tracks and compacts long point histories to protect memory.
- Average track visibility is not full road-section travel time unless the full section is visible and continuous tracking is maintained.
- MP4 recording is the original camera video; the app does not yet render an annotated MP4 export.

## Model provenance

MediaPipe EfficientDet-Lite0 INT8, COCO-trained, Apache License 2.0. SHA-256: `0720bf247bd76e6594ea28fa9c6f7c5242be774818997dbbeffc4da460c723bb`.


## v1.0.6 repair note
This release fixes the duplicate `labelY` local variable in `TrafficOverlayView.onDraw()`.
It retains the linear-only rotatable multi-lane camera and trajectory workflow.


## v1.0.6 compile repair
This is a repair release for the v1.0.5 source. It fixes the duplicate local variable in `TrafficOverlayView.onDraw()` by renaming the per-track label coordinate to `trackLabelY`. All linear-only, rotatable, multilane survey features are retained.


## v1.0.7 speed + trajectory update
- Speed is recorded on each track as timestamped calibrated samples, with mean/median estimate, min/max, sample count and quality flag.
- CSV export contains separate `TRACK`, `SPEED_SAMPLE`, `POINT` and `INTERVAL` rows. Each field is quoted/escaped to keep subtypes and attributes with commas valid.
- Trajectory tails are drawn with transparency; active trails use a brighter alpha than completed tracks. Trails use the bottom-centre ground-contact approximation.
- Predictive global association sorts track/detection pairs by motion-predicted distance, IoU and size consistency. This reduces order-dependent matching but is not a full appearance/ReID tracker. Severe overlaps and long occlusions can still cause ID switches.
- Crossing counts now require a confirmed two-frame track and a finite line-segment intersection. Counts are secondary to speed/trajectory analysis and still need evaluation on representative field video.
- `HEATMAP` toggles a trajectory-density overlay built from retained path points. It is a spatial path-density view, not a calibrated speed heatmap.
- Imported video is sampled every 100 ms (nominally 10 fps); higher frame-rate processing may be needed for fast vehicles and close camera viewpoints.


## v1.0.7 speed, trajectory and tracking notes

- Track association is now predictive and globally sorted across plausible track/detection pairs, using motion prediction, bounding-box overlap and box-size consistency. This reduces detection-order errors compared with a simple nearest-centre loop. It is not an appearance-based re-identification model; close overlapping vehicles and long occlusions may still cause ID switches.
- A vehicle is counted only after it has been observed in at least two frames and its ground-contact path intersects the finite configured count gate. This reduces isolated one-frame false counts but can miss vehicles that are visible for only one frame.
- Paths use the bottom-centre of the detection box as an approximate ground-contact point. The trail is retained after the vehicle leaves view and rendered with translucent alpha.
- Imported video is sampled at 100 ms intervals (nominal 10 fps). This improves temporal resolution over the previous 200 ms step, but it is not native-frame-rate processing and may be inadequate for fast, close-range traffic.
- Speed samples are calculated from calibrated road-plane coordinates and actual source timestamps passed by the processing loop. Values are suppressed when calibration is unavailable or the time/distance interval fails the quality gates. A rolling median is shown per track; mean/min/max and all retained samples are exported.
- The headline mean and V85 use tracks with at least three valid speed samples. These are estimates and must be checked against an independent radar/GNSS reference before official use.
- The HEATMAP is a spatial path-point density overlay. It is not a calibrated speed heatmap or a kernel-density estimate.

## Validation scope

The included scripts compile and exercise the Java tracking/calibration core against API-compatible stubs and run static checks for UI, CameraX, MediaPipe, CSV, orientation and workflow structure. This does not replace a full Android Gradle build, device test, or field accuracy validation. GitHub Actions still needs to produce the APK, and speed accuracy must be tested against an independent reference.


## Integrated analysis in v1.0.8
The ANALYTICS action opens a single in-app dashboard with Overview, Speed distribution, Lane analysis, Trajectory summary and Time-space sections. The HEATMAP action toggles the trajectory-density overlay on the same camera/video survey view. All sections read the same retained track records and calibration profile.
