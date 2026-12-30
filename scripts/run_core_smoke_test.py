from pathlib import Path
import subprocess, tempfile, textwrap, sys

ROOT = Path(__file__).resolve().parents[1]
SRC = ROOT / "app/src/main/java/com/roadcount/linear"

stubs = {
"android/graphics/RectF.java": """
package android.graphics;
public class RectF {
 public float left, top, right, bottom;
 public RectF(float l,float t,float r,float b){left=l;top=t;right=r;bottom=b;}
 public RectF(RectF o){this(o.left,o.top,o.right,o.bottom);}
 public float centerX(){return (left+right)/2f;}
 public float centerY(){return (top+bottom)/2f;}
 public float width(){return right-left;}
 public float height(){return bottom-top;}
 public void set(float l,float t,float r,float b){left=l;top=t;right=r;bottom=b;}
}
""",
"android/content/SharedPreferences.java": """
package android.content;
public interface SharedPreferences {
 String getString(String k,String d); float getFloat(String k,float d); int getInt(String k,int d); Editor edit();
 interface Editor { Editor clear(); Editor putString(String k,String v); Editor putFloat(String k,float v); Editor putInt(String k,int v); void apply(); }
}
""",
"android/content/Context.java": """
package android.content;
public abstract class Context {\n public static final int MODE_PRIVATE=0;
 public abstract SharedPreferences getSharedPreferences(String name,int mode);
}
""",
"com/google/mediapipe/tasks/components/containers/Category.java": """
package com.google.mediapipe.tasks.components.containers;
public class Category {
 private final String name;
 public Category(String n){name=n;}
 public String categoryName(){return name;}
}
""",
"com/google/mediapipe/tasks/components/containers/Detection.java": """
package com.google.mediapipe.tasks.components.containers;
import java.util.List;
import android.graphics.RectF;
public class Detection {
 private final List<Category> categories; private final RectF box;
 public Detection(List<Category> c,RectF b){categories=c;box=b;}
 public List<Category> categories(){return categories;}
 public RectF boundingBox(){return box;}
}
""",
"com/roadcount/linear/CoreSmokeTest.java": """
package com.roadcount.linear;
import java.util.*;
import android.graphics.RectF;
import com.google.mediapipe.tasks.components.containers.Category;
import com.google.mediapipe.tasks.components.containers.Detection;

public class CoreSmokeTest {
 static Detection det(String label,float top,float bottom) {
   return new Detection(Arrays.asList(new Category(label)), new RectF(100,top,140,bottom));
 }
 static Detection detBox(String label,float left,float top,float right,float bottom) {
   return new Detection(Arrays.asList(new Category(label)), new RectF(left,top,right,bottom));
 }
 static void check(boolean ok,String message){if(!ok)throw new AssertionError(message);}
 public static void main(String[] args) {
   SpeedCalibration cal=new SpeedCalibration();
   cal.setViewSize(1000,1000);
   cal.setTwoPoint(new float[]{.1f,.5f},new float[]{.9f,.5f},40.0);
   double[] a=cal.toWorld(.1f,.5f), b=cal.toWorld(.9f,.5f);
   check(Math.abs(Math.hypot(b[0]-a[0],b[1]-a[1])-40.0)<1e-5,"two-point calibration distance");
   float[][] corners={{.1f,.7f},{.9f,.7f},{.9f,.3f},{.1f,.3f}};
   cal.setRoadPlane(corners,8.0,30.0);
   double[] nearLeft=cal.toWorld(.1f,.7f), farRight=cal.toWorld(.9f,.3f);
   check(Math.hypot(nearLeft[0],nearLeft[1])<1e-4,"homography origin");
   check(Math.abs(farRight[0]-8.0)<1e-3 && Math.abs(farRight[1]-30.0)<1e-3,"homography far corner");

   LinearTrackingEngine tracker=new LinearTrackingEngine();
   LaneConfiguration lanes=new LaneConfiguration();
   float[][][] geometry={
     {{.10f,.10f},{.10f,.90f}},
     {{.40f,.10f},{.40f,.90f}},
     {{.70f,.10f},{.70f,.90f}},
     {{.90f,.10f},{.90f,.90f}}
   };
   lanes.setGeometry(3,new double[]{3.5,3.25,3.5},geometry);
   check(lanes.laneForPoint(.25f,.45f)==1,"lane 1 polygon assignment");
   check(lanes.laneForPoint(.55f,.45f)==2,"lane 2 polygon assignment");
   check(lanes.laneForPoint(.80f,.45f)==3,"lane 3 polygon assignment");
   check(lanes.laneForPoint(.95f,.45f)==0,"outside lane geometry remains unassigned");
   LaneConfiguration rotatedLanes=new LaneConfiguration();
   rotatedLanes.setGeometry(3,new double[]{3.5,3.25,3.5},geometry);
   rotatedLanes.rotate(1);
   check(Math.abs(rotatedLanes.getBoundaries()[0][0][0]-.90f)<1e-5 && Math.abs(rotatedLanes.getBoundaries()[0][0][1]-.10f)<1e-5,"lane geometry quarter-turn rotation");
   check(rotatedLanes.laneForPoint(.55f,.25f)==1,"lane polygon assignment after orientation rotation");

   tracker.setLaneConfiguration(lanes);
   tracker.update(Arrays.asList(det("car",80,130)),1000,640,360,.45f,new SpeedCalibration());
   LinearTrackingEngine.Snapshot s=tracker.update(Arrays.asList(det("car",125,175)),1100,640,360,.45f,new SpeedCalibration());
   check(s.total==1,"one line crossing counted");
   check(s.tracks.size()==1 && s.tracks.get(0).id==1,"persistent track id across adjacent frames");
   check(tracker.allTracks().get(0).laneNumber==1 && tracker.allTracks().get(0).countedLaneNumber==1,"lane assigned to crossing track");
   check(tracker.laneCounts().getOrDefault(1,0)==1,"lane-specific count tally");
   LinearTrackingEngine verticalGateTracker=new LinearTrackingEngine();
   float[] verticalGate={.23f,.10f,.23f,.90f};
   verticalGateTracker.update(Arrays.asList(detBox("car",100,80,140,120)),1000,640,360,verticalGate,new SpeedCalibration());
   LinearTrackingEngine.Snapshot verticalResult=verticalGateTracker.update(Arrays.asList(detBox("car",150,80,190,120)),1100,640,360,verticalGate,new SpeedCalibration());
   check(verticalResult.total==1,"angled/vertical count line crossing");
   LinearTrackingEngine outsideGateTracker=new LinearTrackingEngine();
   outsideGateTracker.update(Arrays.asList(detBox("car",100,330,140,350)),1000,640,360,verticalGate,new SpeedCalibration());
   LinearTrackingEngine.Snapshot outsideResult=outsideGateTracker.update(Arrays.asList(detBox("car",150,330,190,350)),1100,640,360,verticalGate,new SpeedCalibration());
   check(outsideResult.total==0,"crossing outside finite gate segment is ignored");
   s=tracker.update(Arrays.asList(det("car",130,180)),1200,640,360,.45f,new SpeedCalibration());
   check(s.total==1,"same tracked vehicle is not counted twice");
   tracker.classifyTrack(1,"03 Car / van / jeep","Sedan","EV status: unknown");
   check("Sedan".equals(tracker.allTracks().get(0).vehicleSubtype),"manual subtype classification");
   check(VehicleTaxonomy.CLASSES.length >= 28,"detailed vehicle catalogue present");
   // A long survey retains a simplified full trajectory rather than dropping the tail at 240 points.
   for(int i=1;i<=260;i++) tracker.update(Arrays.asList(det("car",130,180)),1200+i*1000L,640,360,.45f,new SpeedCalibration());
   int pointsBefore=tracker.allTracks().get(0).trail.size();
   check(pointsBefore>240,"long trajectory tail remains retained");
   float oldX=tracker.allTracks().get(0).trail.get(0)[0];
   float oldY=tracker.allTracks().get(0).trail.get(0)[1];
   tracker.endActiveTracksForOrientationChange();
   check(tracker.allTracks().size()==1 && !tracker.allTracks().get(0).active,"orientation change ends live ID but preserves history");
   tracker.rotateRetainedTrajectories(1);
   float newX=tracker.allTracks().get(0).trail.get(0)[0];
   float newY=tracker.allTracks().get(0).trail.get(0)[1];
   check(Math.abs(newX-(1f-oldY))<1e-5 && Math.abs(newY-oldX)<1e-5,"retained path rotates with device orientation");

   // Global predictive assignment must preserve IDs when same-class detections reorder.
   LinearTrackingEngine reordered = new LinearTrackingEngine();
   reordered.update(Arrays.asList(
       detBox("car",100,100,140,150), detBox("car",220,100,260,150)),
       1000,640,360,.90f,new SpeedCalibration());
   reordered.update(Arrays.asList(
       detBox("car",235,100,275,150), detBox("car",115,100,155,150)),
       1100,640,360,.90f,new SpeedCalibration());
   check(reordered.allTracks().size()==2,"two nearby cars remain two track identities");
   check(Math.abs(reordered.allTracks().get(0).cx-(135f/640f))<.01f,
       "global association preserves first ID with reordered detections");
   check(Math.abs(reordered.allTracks().get(1).cx-(255f/640f))<.01f,
       "global association preserves second ID with reordered detections");

   // Speed observations are time-based and retain exportable per-sample values.
   SpeedCalibration speedCal = new SpeedCalibration();
   speedCal.setViewSize(1000,1000);
   speedCal.setTwoPoint(new float[]{.1f,.5f},new float[]{.9f,.5f},40.0);
   LinearTrackingEngine speedTracker = new LinearTrackingEngine();
   speedTracker.update(Arrays.asList(detBox("car",280,500,320,600)),1000,1000,1000,.90f,speedCal);
   speedTracker.update(Arrays.asList(detBox("car",310,500,350,600)),1500,1000,1000,.90f,speedCal);
   speedTracker.update(Arrays.asList(detBox("car",340,500,380,600)),2000,1000,1000,.90f,speedCal);
   speedTracker.update(Arrays.asList(detBox("car",370,500,410,600)),2500,1000,1000,.90f,speedCal);
   LinearTrackingEngine.Track speedTrack=speedTracker.allTracks().get(0);
   check(speedTrack.speedSampleCount>=3,"multiple calibrated speed samples retained");
   check(Math.abs(speedTrack.speedAverageKmh-10.8)<1.0,"calibrated mean speed is plausible and correct");
   check(speedTrack.speedSamples.get(0).timestampMs==1500,"speed sample preserves source timestamp");
   check(Math.abs(speedTrack.speedSamples.get(0).distanceMetres-1.5)<.05,"speed sample preserves measured distance");

   // A one-frame detection must not create a confirmed trajectory count.
   LinearTrackingEngine transientTracker = new LinearTrackingEngine();
   transientTracker.update(Arrays.asList(detBox("car",100,100,140,150)),1000,640,360,.45f,new SpeedCalibration());
   check(transientTracker.snapshot().total==0,"single-frame detection is not counted");

   System.out.println("PASS core smoke tests: two-point calibration, road-plane homography, one crossing per track, persistent IDs, detailed subtype, long-tail retention, orientation-history transform, lane polygon assignment, lane counts, lane geometry orientation rotation, vertical count-line crossing and finite-gate boundary guard, reordered-ID association, calibrated speed samples and transient-detection filtering");
 }
}
"""
}

with tempfile.TemporaryDirectory(prefix="roadcount-core-test-") as td:
    tmp=Path(td); files=[]
    for rel, content in stubs.items():
        p=tmp/rel; p.parent.mkdir(parents=True,exist_ok=True); p.write_text(textwrap.dedent(content).strip()+"\n")
        files.append(str(p))
    sources=[
        SRC/"SpeedCalibration.java",
        SRC/"LinearTrackingEngine.java",
        SRC/"VehicleTaxonomy.java",
        SRC/"LaneConfiguration.java",
    ]
    cmd=["javac","--release","17","-d",str(tmp/"classes")] + files + [str(x) for x in sources]
    (tmp/"classes").mkdir()
    r=subprocess.run(cmd,capture_output=True,text=True)
    if r.returncode:
        print(r.stdout); print(r.stderr); raise SystemExit(r.returncode)
    run=subprocess.run(["java","-cp",str(tmp/"classes"),"com.roadcount.linear.CoreSmokeTest"],capture_output=True,text=True)
    print(run.stdout); print(run.stderr)
    if run.returncode: raise SystemExit(run.returncode)
