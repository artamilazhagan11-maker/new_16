# Validation — ROADCOUNT Linear v1.0.8

## Executed locally in this build environment
- Core Java source compiled with Java 17 against small API-compatible Android/MediaPipe stubs.
- Two-point calibration and four-point road-plane homography smoke tests.
- Lane geometry, lane assignment and orientation rotation smoke tests.
- Predictive global association with detections supplied in reverse order.
- Finite count-gate intersection and single-count-per-track smoke tests.
- Confirmed-track filter to avoid counting isolated one-frame detections.
- Multi-sample speed aggregation from source timestamps and calibrated displacement.
- Retained trajectory length and orientation transformation smoke tests.
- Project structure and source-feature validation; XML and workflow YAML parsing; ZIP integrity.

## Not executed
A full Android Gradle APK build and physical-device camera/video validation were not run in this environment. GitHub Actions must still verify the complete Android app compile, and real fixed-tripod footage with an independent speed reference is required to measure field accuracy.

## Accuracy notes
- The tracker uses predictive geometric association, not appearance embeddings or a full ReID model. Occlusions, close parallel vehicles, abrupt direction changes and dropped frames can still cause ID switches.
- Vehicle speed is emitted only when calibration and sufficient timestamped movement samples are available. It is a camera-derived estimate, not a certified speed measurement.
- Two-point calibration is a local scale approximation; use a well-surveyed road-plane homography for perspective-varying views.
- The trajectory heatmap expresses accumulated path-point density. It is not a speed surface or a kernel-density estimate in calibrated road coordinates.
- Ten-fps imported-video sampling improves over coarse 5-fps sampling but may still be insufficient for fast close-range traffic; frame sampling interval should be tested against the source frame rate and vehicle speeds.

## v1.0.8 additional validation
- 64 project static checks passed, including CSV speed fields, trajectory opacity, heatmap toggle and source structure.
- Core smoke tests passed for reordered same-class detections, multi-sample speed aggregation with measured time/distance, and one-frame false-positive filtering.
- The smoke test compiles the core Java classes against small API-compatible stubs; it is not a full Android SDK build.


## v1.0.8 analysis validation notes
- Confirmed the integrated dashboard is wired to the existing ANALYTICS action.
- Dashboard sections share the same in-memory track dataset and lane/calibration configuration.
- Speed histogram and V85/P95 are computed only from tracks with at least 3 valid speed samples.
- Time-space plot uses timestamped calibrated speed samples and omits tracks without calibrated world coordinates.
- Trajectory-density heatmap remains an overlay in the same survey view.
- Full Android Gradle compilation and on-device UI validation remain to be confirmed by GitHub Actions and device testing.


## v1.0.8 integrated analysis dashboard
- Added a single dashboard inside the existing Android app with five sections: Overview, Speed, Lanes, Trajectories and Time-space.
- Speed dashboard uses only tracks with at least three valid speed samples for main distribution statistics; reports mean, median, V85, P95 and histogram.
- Lane analysis summarises calibrated speed by configured lane.
- Trajectory analysis reports retained track paths, completed tracks, lane assignments and trajectory point count.
- Time-space chart uses calibrated world-coordinate speed observations against timestamps; uncalibrated tracks are omitted.
- The live survey view retains the translucent trajectory trails and spatial trajectory-density heatmap toggle.
- Full Gradle APK build and field validation are not claimed until GitHub Actions and device tests pass.
