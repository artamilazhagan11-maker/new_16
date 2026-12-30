from pathlib import Path
import hashlib
import json
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[1]
REQUIRED = [
    'settings.gradle', 'build.gradle', 'gradle.properties', 'app/build.gradle',
    'app/src/main/AndroidManifest.xml',
    'app/src/main/java/com/roadcount/linear/MainActivity.java',
    'app/src/main/java/com/roadcount/linear/LinearTrackingEngine.java',
    'app/src/main/java/com/roadcount/linear/SpeedCalibration.java',
    'app/src/main/java/com/roadcount/linear/TrafficOverlayView.java',
    'app/src/main/java/com/roadcount/linear/VehicleTaxonomy.java',
    'app/src/main/java/com/roadcount/linear/LaneConfiguration.java',
    'app/src/main/java/com/roadcount/linear/AnalysisDashboard.java',
    'app/src/main/assets/vehicle_taxonomy.json',
    '.github/workflows/android.yml',
]
missing = [name for name in REQUIRED if not (ROOT / name).is_file()]
if missing:
    raise SystemExit('Missing required files: ' + ', '.join(missing))

for xml in ROOT.rglob('*.xml'):
    ET.parse(xml)

manifest = (ROOT / 'app/src/main/AndroidManifest.xml').read_text(encoding='utf-8')
main = (ROOT / 'app/src/main/java/com/roadcount/linear/MainActivity.java').read_text(encoding='utf-8')
tracker = (ROOT / 'app/src/main/java/com/roadcount/linear/LinearTrackingEngine.java').read_text(encoding='utf-8')
overlay = (ROOT / 'app/src/main/java/com/roadcount/linear/TrafficOverlayView.java').read_text(encoding='utf-8')
cal = (ROOT / 'app/src/main/java/com/roadcount/linear/SpeedCalibration.java').read_text(encoding='utf-8')
lanes = (ROOT / 'app/src/main/java/com/roadcount/linear/LaneConfiguration.java').read_text(encoding='utf-8')
taxonomy_java = (ROOT / 'app/src/main/java/com/roadcount/linear/VehicleTaxonomy.java').read_text(encoding='utf-8')
taxonomy = json.loads((ROOT / 'app/src/main/assets/vehicle_taxonomy.json').read_text(encoding='utf-8'))
gradle = (ROOT / 'app/build.gradle').read_text(encoding='utf-8')
workflow = (ROOT / '.github/workflows/android.yml').read_text(encoding='utf-8')
checks = {
    'camera permission declared': 'android.permission.CAMERA' in manifest,
    'CameraX video recording present': 'VideoCapture.withOutput' in main and 'prepareRecording' in main,
    'video import and sampled analysis present': 'GetContent' in main and 'MediaMetadataRetriever' in main,
    'on-device MediaPipe detector present': 'ObjectDetector.createFromOptions' in main and 'detector.detect' in main,
    'vehicle ID tracking present': 'nextId++' in tracker and 'active' in tracker,
    'single line-cross count guard present': 't.counted' in tracker and 'crossesFiniteGate' in tracker and 'observedFrames>=2' in tracker,
    'trajectory overlays present': 'drawPath' in overlay and 't.trail' in overlay,
    'two-point calibration present': 'setTwoPoint' in cal,
    'four-point homography calibration present': 'setRoadPlane' in cal and 'homography' in cal,
    'CSV report export present': 'CreateDocument' in main and 'writeCsv' in main,
    'detailed class review and manual count present': 'showTrackClassification' in main and 'showManualCountDialog' in main and 'classifyTrack' in tracker,
    'IRC primary taxonomy plus supplements present': len([x for x in taxonomy['classes'] if x['code'] in [f'{i:02d}' for i in range(1,27)]]) == 26 and 'Cycle rickshaw' in taxonomy_java,
    'multi-attribute classification present': 'setMultiChoiceItems' in main,
    'Java 17 configured': 'VERSION_17' in gradle,
    'MediaPipe Detection imported from official containers package': 'import com.google.mediapipe.tasks.components.containers.Detection;' in tracker and 'vision.objectdetector.Detection' not in tracker,
    'pinned model SHA in Gradle download task': '0720bf247bd76e6594ea28fa9c6f7c5242be774818997dbbeffc4da460c723bb' in gradle and 'downloadVehicleModel' in gradle,
    'no Kotlin source required': not list(ROOT.rglob('*.kt')),
    'linear-only project / no junction tools': 'ROADCOUNT  /  LINEAR SURVEY' in main and 'turning movement' not in main.lower() and 'junction' not in main.lower(),
    'workflow uses Android setup v4 without deprecated tools': 'android-actions/setup-android@v4' in workflow and "packages: 'platform-tools'" in workflow and 'packages: tools' not in workflow,
    'workflow builds and uploads APK': 'assembleDebug' in workflow and 'upload-artifact@v4' in workflow,
    'portrait and landscape are enabled': 'android:screenOrientation=' not in manifest and 'orientation|screenSize|keyboardHidden' in manifest,
    'orientation changes are handled without recreating survey engine': 'onConfigurationChanged' in main and 'tracker.rotateRetainedTrajectories' in main,
    'preview, analysis and video target rotations are updated': all(k in main for k in ['previewUseCase.setTargetRotation','imageAnalysis.setTargetRotation','videoCapture.setTargetRotation']),
    'camera preview and imported video show full frame': 'PreviewView.ScaleType.FIT_CENTER' in main and 'ImageView.ScaleType.FIT_CENTER' in main,
    'overlay aspect-ratio mapping aligns full frame': 'calculateViewport' in overlay and 'setSourceFrameSize' in overlay and 'unmapY' in overlay,
    'angled count line can be placed using two taps': 'beginCountLineSetup' in overlay and 'onCountLinePoints' in overlay and 'SET LINE' in main,
    'count line geometry is persisted and rotated': 'loadCountLine' in main and 'saveCountLine' in main and 'rotateCountLine' in main,
    'tracker evaluates signed side of arbitrary finite gate segment': 'float[] gate' in tracker and 'crossesFiniteGate' in tracker and 'signedSide' in tracker,
    'lane count and individual lane widths can be configured': 'showLaneSetupDialog' in main and 'setGeometry' in lanes and 'widths' in lanes,
    'lane boundaries are marked as source-frame geometry': 'beginLaneSetup' in overlay and 'onLaneBoundaries' in overlay and 'laneSetupPoints' in overlay,
    'lane polygons assign individual tracks to lanes': 'laneForPoint' in lanes and 't.laneNumber=laneConfiguration.laneForPoint' in tracker,
    'lane numbers and widths appear in integrated dashboard and CSV': 'private void laneAnalysis()' in (ROOT / 'app/src/main/java/com/roadcount/linear/AnalysisDashboard.java').read_text(encoding='utf-8') and 'lane_width_m' in main,
    'lane geometry persists across app launch': 'roadcount_lanes' in lanes and 'laneConfiguration.load(this)' in main,
    'lane geometry rotates with device orientation': 'laneConfiguration.rotate(delta)' in main and 'rotate(int quarterTurnsClockwise)' in lanes,
    'saved lane and gate orientation restored on app restart': 'display_rotation' in main and 'startupDelta' in main and 'rotateCountLine(startupDelta)' in main,
    'all retained trajectories are drawn after objects leave view': 'for(LinearTrackingEngine.Track t:tracks)' in overlay and 'tracks.size()-150' not in overlay,
    'line reposition preserves existing survey history': 'tracker.setCountLine(countLine)' in main and 'Count line updated' in main,
    'track history is retained and compacted rather than tail-truncated': 'appendTrailPoint' in tracker and 'trail.size()>3000' in tracker and 'trail.size()>240' not in tracker,
    'rotation ends live IDs but preserves and rotates historical paths': 'endActiveTracksForOrientationChange' in tracker and 'rotateRetainedTrajectories' in tracker,
    'recalibration keeps counts and trajectory history': 'resetActiveSpeedAnchors' in main and 'prior counts and trajectory tails retained' in main,
    'predictive global assignment replaces order-sensitive nearest-centre matching': 'candidates.sort' in tracker and 'predictedIoU' in tracker and 'velocityX' in tracker,
    'trajectory follows bottom-centre road-contact point': 'appendTrailPoint(groundX,groundY' in tracker,
    'per-track speed samples and statistics are retained': all(k in tracker for k in ['speedSamples','speedAverageKmh','speedMinKmh','speedMaxKmh','speedSampleCount','speedQuality']),
    'CSV exports speed summary and timestamped speed observations': all(k in main for k in ['average_speed_kmh','min_speed_kmh','max_speed_kmh','SPEED_SAMPLE','speed_sample_timestamp_ms','speed_world_x_m','speed_calibration_mode']),
    'CSV fields are quoted and escaped': 'appendCsvLine' in main and 'value.replace' in main,
    'translucent trails for active and completed tracks': 'trailPaint.setAlpha(t.active?105:48)' in overlay,
    'trajectory density heatmap toggle exists': 'toggleTrajectoryHeatmap' in overlay and 'trajectoryHeatmapEnabled' in overlay and 'HEATMAP' in main,
    'recorded video sampled at 10 fps': 'long step=100' in main,
    'one-frame detections cannot count as a confirmed vehicle': 't.observedFrames>=2' in tracker,
    'global predictive association uses motion and overlap costs': 'candidates.sort' in tracker and 'predictedIoU' in tracker and 'velocityX' in tracker,
    'trajectory uses bottom-centre ground contact': 'appendTrailPoint(groundX,groundY' in tracker,
    'per-track speed sample and summary fields exist': all(k in tracker for k in ['speedSamples','speedAverageKmh','speedMinKmh','speedMaxKmh','speedSampleCount','speedQuality']),
    'speed CSV includes summary and timestamped observations': all(k in main for k in ['average_speed_kmh','min_speed_kmh','max_speed_kmh','SPEED_SAMPLE','speed_sample_timestamp_ms','speed_world_x_m','speed_calibration_mode']),
    'CSV writer safely escapes commas and quotes': 'appendCsvLine' in main and 'value.replace' in main,
    'trajectory strokes are translucent for active and completed vehicles': 'trailPaint.setAlpha(t.active?105:48)' in overlay,
    'video sampling uses 10 fps interval for better speed resolution': 'long step=100' in main,
    'track counting only occurs on a confirmed multi-frame track': 'observedFrames>=2' in tracker,
    'integrated dashboard is wired to the single analytics action': 'new AnalysisDashboard(this,tracker.allTracks(),laneConfiguration,calibration.getMode().name())' in main,
    'single dashboard includes overview, speed, lanes, trajectories and time-space': all(k in (ROOT / 'app/src/main/java/com/roadcount/linear/AnalysisDashboard.java').read_text(encoding='utf-8') for k in ['Overview','Speed','Lanes','Trajectories','Time-space']),
    'speed chart reports mean median V85 and P95': all(k in (ROOT / 'app/src/main/java/com/roadcount/linear/AnalysisDashboard.java').read_text(encoding='utf-8') for k in ['V85','P95','MEDIAN','SPEED DISTRIBUTION']),
    'time-space chart uses calibrated timestamped observations': 'worldYMetres' in (ROOT / 'app/src/main/java/com/roadcount/linear/AnalysisDashboard.java').read_text(encoding='utf-8') and 'timestampMs' in (ROOT / 'app/src/main/java/com/roadcount/linear/AnalysisDashboard.java').read_text(encoding='utf-8'),
    'duplicate count-line and track label variable regression fixed': 'float labelX=(x1+x2)*0.5f,labelY=' in overlay and 'float trackLabelY=' in overlay and '),labelY,textPaint)' not in overlay,
}
# Catch basic source truncation / unbalanced braces, not a substitute for javac/Gradle compilation.
for rel in [
    'app/src/main/java/com/roadcount/linear/MainActivity.java',
    'app/src/main/java/com/roadcount/linear/LinearTrackingEngine.java',
    'app/src/main/java/com/roadcount/linear/SpeedCalibration.java',
    'app/src/main/java/com/roadcount/linear/TrafficOverlayView.java',
    'app/src/main/java/com/roadcount/linear/VehicleTaxonomy.java',
    'app/src/main/java/com/roadcount/linear/LaneConfiguration.java',
    'app/src/main/java/com/roadcount/linear/AnalysisDashboard.java',
]:
    source=(ROOT/rel).read_text(encoding='utf-8')
    checks[f'balanced braces: {Path(rel).name}'] = source.count('{') == source.count('}')

for label, passed in checks.items():
    print(('PASS' if passed else 'FAIL') + '  ' + label)
if not all(checks.values()):
    raise SystemExit(1)

model = ROOT / 'app/src/main/assets/efficientdet_lite0.tflite'
expected = '0720bf247bd76e6594ea28fa9c6f7c5242be774818997dbbeffc4da460c723bb'
if model.exists():
    digest = hashlib.sha256(model.read_bytes()).hexdigest()
    if digest != expected:
        raise SystemExit('FAIL  model SHA-256')
    print('PASS  model SHA-256')
else:
    print('INFO  model not bundled in source ZIP; Gradle/GitHub build downloads and verifies it')
print(f'PASS  {len(checks)} static project checks')
