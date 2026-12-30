package com.roadcount.linear;

import android.graphics.RectF;
import com.google.mediapipe.tasks.components.containers.Category;
import com.google.mediapipe.tasks.components.containers.Detection;
import java.util.*;

/**
 * Linear-road multi-object tracking core. Uses prediction + globally sorted association,
 * bottom-centre ground-contact anchors, finite-gate crossing checks and sampled speed estimates.
 * This is a lightweight tracker, not a full appearance/ReID tracker; prolonged occlusions can
 * still cause identity switches and are marked by track age / missed-frame fields.
 */
public class LinearTrackingEngine {
    private static final long MAX_LOST_MS = 1800L;
    private static final int MAX_MISSED_FRAMES = 12;

    public static class SpeedSample {
        public final long timestampMs;
        public final double speedKmh;
        public final double worldXMetres;
        public final double worldYMetres;
        public final double intervalSeconds;
        public final double distanceMetres;
        SpeedSample(long timestampMs, double speedKmh, double worldXMetres,
                    double worldYMetres, double intervalSeconds, double distanceMetres) {
            this.timestampMs=timestampMs; this.speedKmh=speedKmh;
            this.worldXMetres=worldXMetres; this.worldYMetres=worldYMetres;
            this.intervalSeconds=intervalSeconds; this.distanceMetres=distanceMetres;
        }
    }

    private static class Candidate {
        final int trackIndex, detectionIndex;
        final float cost;
        Candidate(int trackIndex,int detectionIndex,float cost){
            this.trackIndex=trackIndex; this.detectionIndex=detectionIndex; this.cost=cost;
        }
    }

    public static class Track {
        public final int id;
        public String vehicleClass;
        public String vehicleSubtype="Unspecified";
        public String vehicleAttributes="EV status: unknown; use: unknown";
        public String detectorClass;
        public boolean manualEntry=false;
        public float cx,cy;
        public RectF box;
        /** Normalized ground-contact (bottom-centre) path, in source-frame coordinates. */
        public final ArrayList<float[]> trail=new ArrayList<>();
        public final ArrayList<Long> trailTimes=new ArrayList<>();
        public final ArrayList<SpeedSample> speedSamples=new ArrayList<>();
        public long firstMs,lastMs;
        public int missed=0, observedFrames=1;
        public boolean active=true,counted=false;
        public String direction="—";
        public int laneNumber=0,countedLaneNumber=0;
        public double laneWidthMetres=Double.NaN;
        public double speedKmh=Double.NaN;
        public double speedAverageKmh=Double.NaN;
        public double speedMinKmh=Double.NaN;
        public double speedMaxKmh=Double.NaN;
        public double crossingSpeedKmh=Double.NaN;
        public int speedSampleCount=0;
        public String speedQuality="NOT_CALIBRATED";
        public String speedCalibrationMode="NONE";

        private float velocityX=0f,velocityY=0f;
        private float previousAnchorX,previousAnchorY;
        private int previousSide=0;
        private boolean skipCrossOnce=false;
        private long lastTrailPointMs;
        private double[] previousWorld;
        private long previousWorldMs;
        private double speedSum=0;
        private final ArrayList<Double> recentSpeeds=new ArrayList<>();

        Track(int id,String cls,RectF b,long timestampMs,float[] gate,SpeedCalibration calibration){
            this.id=id; detectorClass=cls; vehicleClass=VehicleTaxonomy.coarseSuggestion(cls);
            box=new RectF(b); cx=b.centerX(); cy=b.centerY();
            firstMs=lastMs=timestampMs;
            previousAnchorX=cx; previousAnchorY=b.bottom;
            previousSide=signedSide(previousAnchorX,previousAnchorY,gate);
            trail.add(new float[]{previousAnchorX,previousAnchorY}); trailTimes.add(timestampMs);
            lastTrailPointMs=timestampMs;
            previousWorld=calibration.toWorld(previousAnchorX,previousAnchorY); previousWorldMs=timestampMs;
            if(previousWorld!=null){speedCalibrationMode=calibration.getMode().name();speedQuality="WAITING_FOR_BASELINE";}
        }

        private void appendTrailPoint(float x,float y,long timeMs){
            float[] last=trail.get(trail.size()-1);
            double displacement=Math.hypot(x-last[0],y-last[1]);
            if(displacement>=0.00065 || timeMs-lastTrailPointMs>=250L){
                trail.add(new float[]{x,y}); trailTimes.add(timeMs); lastTrailPointMs=timeMs;
                // Keep a long survey history; compact by decimation only after 3000 points.
                if(trail.size()>3000){
                    ArrayList<float[]> compact=new ArrayList<>(); ArrayList<Long> times=new ArrayList<>();
                    compact.add(trail.get(0)); times.add(trailTimes.get(0));
                    for(int i=2;i<trail.size()-1;i+=2){compact.add(trail.get(i));times.add(trailTimes.get(i));}
                    compact.add(trail.get(trail.size()-1));times.add(trailTimes.get(trailTimes.size()-1));
                    trail.clear();trail.addAll(compact);trailTimes.clear();trailTimes.addAll(times);
                }
            }
        }

        private static int signedSide(float x,float y,float[] gate){
            if(gate==null||gate.length<4)return y<0.5f?-1:1;
            float dx=gate[2]-gate[0],dy=gate[3]-gate[1];
            float cross=dx*(y-gate[1])-dy*(x-gate[0]);
            if(Math.abs(cross)<1e-6f)return 0;
            return cross<0?-1:1;
        }

        private static boolean crossesFiniteGate(float x1,float y1,float x2,float y2,float[] gate){
            if(gate==null||gate.length<4)return false;
            float rx=x2-x1,ry=y2-y1,sx=gate[2]-gate[0],sy=gate[3]-gate[1];
            float denominator=rx*sy-ry*sx;
            if(Math.abs(denominator)<1e-8f)return false;
            float qpx=gate[0]-x1,qpy=gate[1]-y1;
            float t=(qpx*sy-qpy*sx)/denominator;
            float u=(qpx*ry-qpy*rx)/denominator;
            return t>=-0.015f && t<=1.015f && u>=-0.015f && u<=1.015f;
        }
    }

    public static class Snapshot {
        public final ArrayList<Track> tracks;
        public final int total;
        public final Map<String,Integer> classes,directions;
        public final double averageSpeed,averageSeenSeconds;
        Snapshot(ArrayList<Track> t,int n,Map<String,Integer> c,Map<String,Integer>d,double s,double occupancy){
            tracks=t;total=n;classes=c;directions=d;averageSpeed=s;averageSeenSeconds=occupancy;
        }
    }

    private final ArrayList<Track> active=new ArrayList<>();
    private final LinkedHashMap<Integer,Track> allTracks=new LinkedHashMap<>();
    private int nextId=1,total=0;
    private long sessionStartMs=-1;
    private final Map<Long,Integer> timeBins=new LinkedHashMap<>();
    private LaneConfiguration laneConfiguration;

    public static String normaliseClass(String name){
        if(name==null)return "OTHER";
        switch(name.toLowerCase(Locale.US)){
            case "car":return "CAR";
            case "motorcycle":case "motorbike":return "2W";
            case "bus":return "BUS";
            case "truck":return "TRUCK";
            case "bicycle":return "CYCLE";
            case "van":return "VAN";
            default:return "OTHER";
        }
    }

    public synchronized Snapshot update(List<Detection> detections,long timestampMs,int width,int height,
                                        float lineY,SpeedCalibration calibration){
        return update(detections,timestampMs,width,height,new float[]{0f,lineY,1f,lineY},calibration);
    }

    public synchronized Snapshot update(List<Detection> detections,long timestampMs,int width,int height,
                                        float[] gate,SpeedCalibration calibration){
        if(timestampMs<0)timestampMs=0;
        if(sessionStartMs<0)sessionStartMs=timestampMs;
        ArrayList<RectF> boxes=new ArrayList<>(); ArrayList<String> labels=new ArrayList<>();
        for(Detection detection:detections){
            if(detection.categories().isEmpty())continue;
            Category category=detection.categories().get(0);
            String cls=normaliseClass(category.categoryName());
            if(cls.equals("OTHER"))continue;
            RectF r=new RectF(detection.boundingBox());
            r.left/=Math.max(1,width);r.right/=Math.max(1,width);
            r.top/=Math.max(1,height);r.bottom/=Math.max(1,height);
            boxes.add(r);labels.add(cls);
        }

        // Predict positions and globally sort all plausible track/detection assignments.
        int priorActiveCount=active.size();
        ArrayList<Candidate> candidates=new ArrayList<>();
        for(int ti=0;ti<priorActiveCount;ti++){
            Track t=active.get(ti);
            double dt=Math.max(0,(timestampMs-t.lastMs)/1000.0);
            if(dt>2.5)continue;
            float pdx=t.velocityX*(float)dt,pdy=t.velocityY*(float)dt;
            if(dt>0.35){
                float magnitude=(float)Math.hypot(pdx,pdy);
                float cap=Math.min(0.22f,0.10f+0.10f*(float)dt);
                if(magnitude>cap){float factor=cap/magnitude;pdx*=factor;pdy*=factor;}
            }
            float predictedX=t.cx+pdx,predictedY=t.cy+pdy;
            float maxDistance=Math.min(0.32f,0.12f+0.22f*(float)dt);
            for(int di=0;di<boxes.size();di++){
                if(!t.detectorClass.equals(labels.get(di)))continue;
                RectF b=boxes.get(di);
                float distance=(float)Math.hypot(b.centerX()-predictedX,b.centerY()-predictedY);
                if(distance>maxDistance)continue;
                float iou=predictedIoU(t.box,b,pdx,pdy);
                float areaA=Math.max(1e-7f,t.box.width()*t.box.height());
                float areaB=Math.max(1e-7f,b.width()*b.height());
                float scalePenalty=Math.min(1f,Math.abs((float)Math.log(areaB/areaA))/1.8f);
                float cost=0.58f*(distance/maxDistance)+0.32f*(1f-iou)+0.10f*scalePenalty;
                candidates.add(new Candidate(ti,di,cost));
            }
        }
        candidates.sort(Comparator.comparingDouble(c->c.cost));
        boolean[] usedTracks=new boolean[active.size()];
        boolean[] usedDetections=new boolean[boxes.size()];
        for(Candidate c:candidates){
            if(usedTracks[c.trackIndex]||usedDetections[c.detectionIndex])continue;
            usedTracks[c.trackIndex]=true;usedDetections[c.detectionIndex]=true;
            updateMatched(active.get(c.trackIndex),boxes.get(c.detectionIndex),timestampMs,gate,calibration);
        }
        for(int di=0;di<boxes.size();di++)if(!usedDetections[di]){
            Track t=new Track(nextId++,labels.get(di),boxes.get(di),timestampMs,gate,calibration);
            if(laneConfiguration!=null){t.laneNumber=laneConfiguration.laneForPoint(t.cx,t.box.bottom);t.laneWidthMetres=laneConfiguration.widthForLane(t.laneNumber);}
            active.add(t);allTracks.put(t.id,t);
            if(allTracks.size()>2500){Integer oldest=allTracks.keySet().iterator().next();allTracks.remove(oldest);}
        }
        for(int i=priorActiveCount-1;i>=0;i--){
            Track t=active.get(i);
            boolean matched=usedTracks[i];
            if(!matched){t.missed++;if(timestampMs-t.lastMs>MAX_LOST_MS||t.missed>MAX_MISSED_FRAMES){t.active=false;active.remove(i);}}
        }
        return snapshot();
    }

    private void updateMatched(Track t,RectF b,long timestampMs,float[] gate,SpeedCalibration calibration){
        float oldX=t.cx,oldY=t.cy,oldAnchorX=t.previousAnchorX,oldAnchorY=t.previousAnchorY;
        long elapsedMs=Math.max(1,timestampMs-t.lastMs);
        float dt=elapsedMs/1000f;
        float measuredX=(b.centerX()-oldX)/dt,measuredY=(b.centerY()-t.cy)/dt;
        float magnitude=(float)Math.hypot(measuredX,measuredY);
        if(magnitude>1.8f){float f=1.8f/magnitude;measuredX*=f;measuredY*=f;}
        t.velocityX=0.60f*t.velocityX+0.40f*measuredX;
        t.velocityY=0.60f*t.velocityY+0.40f*measuredY;
        t.observedFrames++;t.cx=b.centerX();t.cy=b.centerY();t.box=new RectF(b);
        t.lastMs=timestampMs;t.missed=0;
        // Bottom-centre is a better proxy for road-plane position than the box centre.
        float groundX=t.cx,groundY=b.bottom;
        t.appendTrailPoint(groundX,groundY,timestampMs);
        if(laneConfiguration!=null){t.laneNumber=laneConfiguration.laneForPoint(groundX,groundY);t.laneWidthMetres=laneConfiguration.widthForLane(t.laneNumber);}

        updateSpeed(t,groundX,groundY,timestampMs,calibration);
        if(t.observedFrames>=2&&!t.skipCrossOnce&&!t.counted
                && Track.crossesFiniteGate(oldAnchorX,oldAnchorY,groundX,groundY,gate)){
            int prior=Track.signedSide(oldAnchorX,oldAnchorY,gate);
            int next=Track.signedSide(groundX,groundY,gate);
            if(prior!=0&&next!=0&&prior!=next){
                t.counted=true;t.countedLaneNumber=t.laneNumber;t.direction=prior<next?"A→B":"B→A";
                t.crossingSpeedKmh=t.speedKmh;total++;
                long bin=Math.max(0,(timestampMs-sessionStartMs)/900000L);
                timeBins.put(bin,timeBins.getOrDefault(bin,0)+1);
            }
        }
        t.skipCrossOnce=false;
        t.previousAnchorX=groundX;t.previousAnchorY=groundY;
    }

    private void updateSpeed(Track t,float x,float y,long timestampMs,SpeedCalibration calibration){
        double[] world=calibration.toWorld(x,y);
        if(world==null){t.speedQuality="NOT_CALIBRATED";t.previousWorld=null;t.previousWorldMs=timestampMs;return;}
        t.speedCalibrationMode=calibration.getMode().name();
        if(t.previousWorld==null){t.previousWorld=world;t.previousWorldMs=timestampMs;t.speedQuality="WAITING_FOR_BASELINE";return;}
        double dt=(timestampMs-t.previousWorldMs)/1000.0;
        if(dt<0.28)return; // Accumulate several frames to reduce frame-to-frame detector jitter.
        if(dt>2.0){t.previousWorld=world;t.previousWorldMs=timestampMs;t.speedQuality="TRACK_GAP";return;}
        double dx=world[0]-t.previousWorld[0],dy=world[1]-t.previousWorld[1];
        double distance=Math.hypot(dx,dy);
        if(distance>=0.12){
            double speed=distance/dt*3.6;
            if(Double.isFinite(speed)&&speed>=1.0&&speed<=160.0){
                SpeedSample sample=new SpeedSample(timestampMs,speed,world[0],world[1],dt,distance);
                t.speedSamples.add(sample);if(t.speedSamples.size()>2000)t.speedSamples.remove(0);
                t.speedSampleCount++;t.speedSum+=speed;t.speedAverageKmh=t.speedSum/t.speedSampleCount;
                t.speedMinKmh=Double.isFinite(t.speedMinKmh)?Math.min(t.speedMinKmh,speed):speed;
                t.speedMaxKmh=Double.isFinite(t.speedMaxKmh)?Math.max(t.speedMaxKmh,speed):speed;
                t.recentSpeeds.add(speed);if(t.recentSpeeds.size()>7)t.recentSpeeds.remove(0);
                ArrayList<Double> sorted=new ArrayList<>(t.recentSpeeds);Collections.sort(sorted);
                t.speedKmh=sorted.get(sorted.size()/2);
                t.speedQuality=t.speedSampleCount>=3?"MULTI_SAMPLE":"PRELIMINARY";
            }
        }
        t.previousWorld=world;t.previousWorldMs=timestampMs;
    }

    private static float predictedIoU(RectF a,RectF b,float dx,float dy){
        RectF p=new RectF(a.left+dx,a.top+dy,a.right+dx,a.bottom+dy);
        float l=Math.max(p.left,b.left),top=Math.max(p.top,b.top),r=Math.min(p.right,b.right),bottom=Math.min(p.bottom,b.bottom);
        float inter=Math.max(0,r-l)*Math.max(0,bottom-top);
        float union=p.width()*p.height()+b.width()*b.height()-inter;
        return union<=0?0:inter/union;
    }

    public synchronized Snapshot snapshot(){
        double avg=0;int speedN=0,observed=0;double occupancy=0;
        Map<String,Integer> classCounts=new LinkedHashMap<>(),directionCounts=new LinkedHashMap<>();
        for(Track t:allTracks.values()){
            occupancy+=Math.max(0,t.lastMs-t.firstMs)/1000.0;observed++;
            // Only tracks with three or more valid intervals contribute to the headline average.
            if(Double.isFinite(t.speedKmh)&&t.speedSampleCount>=3){avg+=t.speedKmh;speedN++;}
            if(t.counted){String label=t.vehicleClass+(t.vehicleSubtype!=null&&!t.vehicleSubtype.equals("Unspecified")?" / "+t.vehicleSubtype:"");
                classCounts.put(label,classCounts.getOrDefault(label,0)+1);directionCounts.put(t.direction,directionCounts.getOrDefault(t.direction,0)+1);}
        }
        if(speedN>0)avg/=speedN;if(observed>0)occupancy/=observed;
        return new Snapshot(new ArrayList<>(active),total,classCounts,directionCounts,avg,occupancy);
    }

    public synchronized void classifyTrack(int id,String vehicleClass,String subtype,String attributes){
        Track t=allTracks.get(id);if(t==null)return;t.vehicleClass=vehicleClass;
        t.vehicleSubtype=subtype==null?"Unspecified":subtype;t.vehicleAttributes=attributes==null?"Unknown":attributes;
    }

    public synchronized void addManualCount(String vehicleClass,String subtype,String attributes,String direction,long timestampMs){
        RectF empty=new RectF(0,0,0,0);if(sessionStartMs<0)sessionStartMs=timestampMs;
        Track t=new Track(nextId++,"MANUAL",empty,timestampMs,new float[]{0f,.5f,1f,.5f},new SpeedCalibration());
        t.vehicleClass=vehicleClass;t.vehicleSubtype=subtype;t.vehicleAttributes=attributes;t.manualEntry=true;t.counted=true;t.direction=direction;t.active=false;t.lastMs=timestampMs;
        allTracks.put(t.id,t);total++;long bin=Math.max(0,(timestampMs-sessionStartMs)/900000L);timeBins.put(bin,timeBins.getOrDefault(bin,0)+1);
        if(allTracks.size()>2500){Integer oldest=allTracks.keySet().iterator().next();allTracks.remove(oldest);}
    }

    public synchronized void setLaneConfiguration(LaneConfiguration config){laneConfiguration=config;refreshLaneAssignments();}
    public synchronized void refreshLaneAssignments(){if(laneConfiguration==null)return;for(Track t:allTracks.values()){
        t.laneNumber=laneConfiguration.laneForPoint(t.cx,t.box.bottom);t.laneWidthMetres=laneConfiguration.widthForLane(t.laneNumber);
        if(t.counted&&t.countedLaneNumber==0)t.countedLaneNumber=t.laneNumber;}}
    public synchronized Map<Integer,Integer> laneCounts(){Map<Integer,Integer> result=new LinkedHashMap<>();
        for(Track t:allTracks.values())if(t.counted&&t.countedLaneNumber>0)result.put(t.countedLaneNumber,result.getOrDefault(t.countedLaneNumber,0)+1);return result;}

    public synchronized void endActiveTracksForOrientationChange(){for(Track t:active)t.active=false;active.clear();}
    public synchronized void rotateRetainedTrajectories(int turnsClockwise){
        int turns=((turnsClockwise%4)+4)%4;if(turns==0)return;
        for(Track t:allTracks.values()){
            for(float[] p:t.trail){float x=p[0],y=p[1];if(turns==1){p[0]=1-y;p[1]=x;}else if(turns==2){p[0]=1-x;p[1]=1-y;}else{p[0]=y;p[1]=1-x;}}
            float[] xs={t.box.left,t.box.right,t.box.left,t.box.right},ys={t.box.top,t.box.top,t.box.bottom,t.box.bottom};
            float minX=Float.MAX_VALUE,minY=Float.MAX_VALUE,maxX=-Float.MAX_VALUE,maxY=-Float.MAX_VALUE;
            for(int i=0;i<4;i++){float x=xs[i],y=ys[i],rx=x,ry=y;if(turns==1){rx=1-y;ry=x;}else if(turns==2){rx=1-x;ry=1-y;}else{rx=y;ry=1-x;}
                minX=Math.min(minX,rx);maxX=Math.max(maxX,rx);minY=Math.min(minY,ry);maxY=Math.max(maxY,ry);}
            t.box.set(minX,minY,maxX,maxY);t.cx=t.box.centerX();t.cy=t.box.centerY();t.previousSide=0;
        }
    }
    public synchronized void setCountLine(float y){setCountLine(new float[]{0f,y,1f,y});}
    public synchronized void setCountLine(float[] gate){for(Track t:active){t.previousAnchorX=t.cx;t.previousAnchorY=t.box.bottom;t.previousSide=Track.signedSide(t.previousAnchorX,t.previousAnchorY,gate);t.skipCrossOnce=true;}}
    public synchronized void resetActiveSpeedAnchors(){for(Track t:active){t.previousWorld=null;t.previousWorldMs=0;t.recentSpeeds.clear();t.speedSamples.clear();t.speedSampleCount=0;t.speedSum=0;t.speedKmh=Double.NaN;t.speedAverageKmh=Double.NaN;t.speedMinKmh=Double.NaN;t.speedMaxKmh=Double.NaN;t.crossingSpeedKmh=Double.NaN;t.speedQuality="WAITING_FOR_BASELINE";t.speedCalibrationMode="NONE";}}
    public synchronized List<Track> allTracks(){return new ArrayList<>(allTracks.values());}
    public synchronized Map<Long,Integer> timeBins(){return new LinkedHashMap<>(timeBins);}
    public synchronized void reset(){active.clear();allTracks.clear();nextId=1;total=0;sessionStartMs=-1;timeBins.clear();}
}
