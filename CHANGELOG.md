# Changelog

## v1.0.7 — speed, trajectory and tracking refinements
- Added per-track speed samples with timestamps, distances, calibration mode, average/minimum/maximum and crossing speed fields.
- CSV now writes TRACK, POINT, SPEED_SAMPLE and INTERVAL records with RFC-style quoted fields.
- Trajectory points use bottom-centre ground-contact anchors.
- Tracking now uses predictive global track/detection assignment combining motion, overlap and bounding-box scale, rather than detection-order nearest-centre matching.
- Crossing logic uses a finite line-segment intersection and requires a track observed across at least two frames.
- Active and completed trajectory trails are translucent.
- Added an in-view trajectory-density heatmap toggle and a more detailed speed/lane analytics summary.
- Imported-video analysis samples at 10 fps for a better speed/trajectory time base.

## v1.0.8 — Integrated analysis dashboard
- Added one in-app analysis dashboard with Overview, Speed, Lanes, Trajectories and Time-space sections.
- Added speed histogram, mean/median, V85/P95, lane-wise mean speed and track quality summaries.
- Retained trajectory-density heatmap and persistent translucent contrails in the live survey view.
- Kept all analyses in the same linear survey project and CSV export workflow.
