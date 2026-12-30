package com.roadcount.linear;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Color;
import android.graphics.Path;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** One integrated dashboard backed by the same survey tracks; no separate analysis projects. */
public class AnalysisDashboard extends ScrollView {
    private final Context context;
    private final List<LinearTrackingEngine.Track> tracks;
    private final LaneConfiguration lanes;
    private final String calibrationMode;
    private final LinearLayout content;
    private TextView sectionTitle;
    private int currentTab=0;
    private final String[] tabs={"Overview","Speed","Lanes","Trajectories","Time-space"};

    public AnalysisDashboard(Context c,List<LinearTrackingEngine.Track> tracks,LaneConfiguration lanes,String calibrationMode){
        super(c);this.context=c;this.tracks=tracks;this.lanes=lanes;this.calibrationMode=calibrationMode;
        setFillViewport(true);setBackgroundColor(Color.rgb(16,27,41));
        content=new LinearLayout(c);content.setOrientation(LinearLayout.VERTICAL);content.setPadding(dp(14),dp(10),dp(14),dp(18));addView(content);
        HorizontalScrollView tabsScroll=new HorizontalScrollView(c);tabsScroll.setHorizontalScrollBarEnabled(false);
        LinearLayout tabRow=new LinearLayout(c);tabRow.setOrientation(LinearLayout.HORIZONTAL);
        for(int i=0;i<tabs.length;i++){final int tab=i;Button b=new Button(c);b.setText(tabs[i]);b.setTextSize(11);b.setOnClickListener(v->{currentTab=tab;render();});tabRow.addView(b,new LinearLayout.LayoutParams(-2,dp(46)));}
        tabsScroll.addView(tabRow);content.addView(tabsScroll);
        sectionTitle=text("OVERVIEW",0xFF6FE3C1,18,true);sectionTitle.setPadding(0,dp(12),0,dp(8));content.addView(sectionTitle);
        render();
    }

    private void render(){
        while(content.getChildCount()>2)content.removeViewAt(2);
        sectionTitle.setText(tabs[currentTab].toUpperCase(Locale.US));
        switch(currentTab){case 0: overview();break;case 1:speed();break;case 2:laneAnalysis();break;case 3:trajectory();break;default:timeSpace();}
    }
    private void overview(){
        List<Double> values=qualifiedTrackSpeeds();
        addMetric("TRACKED VEHICLES",String.valueOf(tracks.size()),"Vehicle tracks retained in this survey");
        addMetric("SPEED-QUALIFIED TRACKS",String.valueOf(values.size()),"Tracks with at least 3 valid calibrated speed samples");
        addMetric("MEAN TRACK SPEED",values.isEmpty()?"—":fmt(mean(values))+" km/h","Mean of each qualified track's median speed");
        addMetric("V85",values.isEmpty()?"—":fmt(percentile(values,.85))+" km/h","85th percentile of qualified per-track median speeds");
        addMetric("CALIBRATION",calibrationMode,"Current camera/road calibration profile");
        addMetric("TRAJECTORY POINTS",String.valueOf(totalPoints()),"Persistent ground-contact path points");
        addNote("Accuracy note: these are computer-vision estimates. Verify them against an independent speed reference before using them as field-measurement results.");
    }
    private void speed(){
        List<Double> values=qualifiedTrackSpeeds();
        addNote("Only tracks with 3 or more valid speed samples are included in the main speed distribution. Preliminary, uncalibrated and track-gap observations are excluded.");
        addMetric("QUALIFIED TRACKS",String.valueOf(values.size()),"Three or more valid speed intervals");
        addMetric("MEAN",values.isEmpty()?"—":fmt(mean(values))+" km/h","Per-track median speed values");
        addMetric("MEDIAN",values.isEmpty()?"—":fmt(percentile(values,.50))+" km/h","Median across qualified tracks");
        addMetric("V85",values.isEmpty()?"—":fmt(percentile(values,.85))+" km/h","85th percentile");
        addMetric("P95",values.isEmpty()?"—":fmt(percentile(values,.95))+" km/h","95th percentile");
        addMetric("RANGE",values.isEmpty()?"—":fmt(values.get(0))+" – "+fmt(values.get(values.size()-1))+" km/h","Minimum to maximum per-track median speed");
        content.addView(new HistogramView(context,values),new LinearLayout.LayoutParams(-1,dp(190)));
        addNote("Histogram uses 10 km/h bands. Vehicle speeds are computed from calibrated road-plane positions and real frame timestamps.");
    }
    private void laneAnalysis(){
        Map<Integer,List<Double>> byLane=new LinkedHashMap<>();
        for(LinearTrackingEngine.Track t:tracks){if(t.laneNumber>0&&t.speedSampleCount>=3&&Double.isFinite(t.speedKmh))byLane.computeIfAbsent(t.laneNumber,k->new ArrayList<>()).add(t.speedKmh);}
        if(byLane.isEmpty())addNote("No qualified lane-wise speed results yet. Configure lane boundaries, calibrate the road plane and collect enough tracked observations.");
        for(Map.Entry<Integer,List<Double>> e:byLane.entrySet()){
            List<Double> v=e.getValue();addMetric("LANE "+e.getKey(),fmt(mean(v))+" km/h",v.size()+" qualified tracks • lane width "+fmt(lanes.widthForLane(e.getKey()))+" m");
        }
        addNote("Lane association uses each track's ground-contact point against the configured lane polygons. If the camera moves or zoom changes, reconfigure the geometry and recalibrate.");
    }
    private void trajectory(){
        int total=0,complete=0;double totalDuration=0;int durationN=0;Map<Integer,Integer> byLane=new LinkedHashMap<>();
        for(LinearTrackingEngine.Track t:tracks){total+=t.trail.size();if(!t.active)complete++;if(t.lastMs>t.firstMs){totalDuration+=(t.lastMs-t.firstMs)/1000.0;durationN++;}if(t.laneNumber>0)byLane.put(t.laneNumber,byLane.getOrDefault(t.laneNumber,0)+1);}
        addMetric("PATH POINTS",String.valueOf(total),"Saved trajectory vertices");
        addMetric("COMPLETED TRACKS",String.valueOf(complete),"Track identity no longer active; path is retained");
        addMetric("MEAN OBSERVATION TIME",durationN==0?"—":fmt(totalDuration/durationN)+" s","Average visible duration per observed track");
        for(Map.Entry<Integer,Integer> e:byLane.entrySet())addMetric("LANE "+e.getKey()+" TRACKS",String.valueOf(e.getValue()),"Tracks currently assigned to this lane");
        addNote("Use the HEATMAP control on the survey screen for spatial trajectory density. Contrails remain drawn over the camera/video frame and can be exported as timestamped POINT rows in CSV.");
    }
    private void timeSpace(){
        int samples=0;long first=Long.MAX_VALUE,last=Long.MIN_VALUE;double maxDistance=0;
        for(LinearTrackingEngine.Track t:tracks){
            for(Long tm:t.trailTimes){first=Math.min(first,tm);last=Math.max(last,tm);}
            samples+=t.speedSamples.size();
            for(int i=1;i<t.trail.size();i++){float[] a=t.trail.get(i-1),b=t.trail.get(i);maxDistance=Math.max(maxDistance,Math.hypot(b[0]-a[0],b[1]-a[1]));}
        }
        addMetric("OBSERVATION SAMPLES",String.valueOf(samples),"Timestamped calibrated speed samples");
        addMetric("VIDEO TIME SPAN",first==Long.MAX_VALUE?"—":fmt((last-first)/1000.0)+" s","From first to last retained trajectory point");
        addMetric("LARGEST PIXEL-SPACE STEP",fmt(maxDistance),"Normalized-frame displacement; not a distance in metres");
        content.addView(new TimeSpaceView(context,tracks),new LinearLayout.LayoutParams(-1,dp(220)));
        addNote("This time-space plot uses calibrated longitudinal position when available. Tracks without valid calibration are omitted from the plotted metre coordinates.");
    }
    private List<Double> qualifiedTrackSpeeds(){List<Double> v=new ArrayList<>();for(LinearTrackingEngine.Track t:tracks)if(t.speedSampleCount>=3&&Double.isFinite(t.speedKmh)&&t.speedQuality.equals("MULTI_SAMPLE"))v.add(t.speedKmh);Collections.sort(v);return v;}
    private int totalPoints(){int n=0;for(LinearTrackingEngine.Track t:tracks)n+=t.trail.size();return n;}
    private static double mean(List<Double> v){double s=0;for(double x:v)s+=x;return v.isEmpty()?Double.NaN:s/v.size();}
    private static double percentile(List<Double> v,double p){if(v.isEmpty())return Double.NaN;return v.get(Math.max(0,Math.min(v.size()-1,(int)Math.ceil(p*v.size())-1)));}
    private static String fmt(double v){return Double.isFinite(v)?String.format(Locale.US,"%.1f",v):"—";}
    private void addMetric(String title,String value,String detail){LinearLayout card=new LinearLayout(context);card.setOrientation(LinearLayout.VERTICAL);card.setPadding(dp(12),dp(8),dp(12),dp(8));card.setBackgroundColor(0xFF1D3044);LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.bottomMargin=dp(7);content.addView(card,lp);card.addView(text(title,0xFFAFC4D8,11,true));card.addView(text(value,Color.WHITE,21,true));card.addView(text(detail,0xFFB9C7D8,11,false));}
    private void addNote(String note){TextView t=text(note,0xFFB9C7D8,12,false);t.setPadding(dp(5),dp(10),dp(5),dp(12));content.addView(t);}
    private TextView text(String s,int color,int size,boolean bold){TextView t=new TextView(context);t.setText(s);t.setTextColor(color);t.setTextSize(size);if(bold)t.setTypeface(null,1);return t;}
    private int dp(float v){return (int)(v*getResources().getDisplayMetrics().density+.5f);}

    private class HistogramView extends View {
        private final List<Double> values;private final Paint p=new Paint(3);
        HistogramView(Context c,List<Double> values){super(c);this.values=values;}
        @Override protected void onDraw(Canvas c){super.onDraw(c);float left=dp(24),bottom=getHeight()-dp(35),top=dp(20),width=getWidth()-dp(40),height=bottom-top;c.drawText("SPEED DISTRIBUTION (km/h)",left,dp(14),p);if(values.isEmpty()){c.drawText("No qualified speed observations",left,bottom-dp(20),p);return;}int bins=10;int[] counts=new int[bins];for(double v:values){int i=Math.max(0,Math.min(bins-1,(int)(v/10)));counts[i]++;}int max=1;for(int n:counts)max=Math.max(max,n);float bw=width/bins;for(int i=0;i<bins;i++){float h=height*counts[i]/max;p.setColor(0xFF36C6A3);c.drawRect(left+i*bw+dp(3),bottom-h,left+(i+1)*bw-dp(3),bottom,p);p.setColor(Color.WHITE);p.setTextSize(dp(9));c.drawText(String.valueOf(i*10),left+i*bw+dp(2),bottom+dp(15),p);}}
    }
    private class TimeSpaceView extends View {
        private final List<LinearTrackingEngine.Track> data;private final Paint p=new Paint(3);
        TimeSpaceView(Context c,List<LinearTrackingEngine.Track> data){super(c);this.data=data;}
        @Override protected void onDraw(Canvas c){super.onDraw(c);float l=dp(34),r=getWidth()-dp(10),t=dp(24),b=getHeight()-dp(30);p.setColor(0xFF9DB1C6);p.setStrokeWidth(dp(1));c.drawLine(l,b,r,b,p);c.drawLine(l,t,l,b,p);p.setTextSize(dp(10));c.drawText("time →",r-dp(45),b+dp(20),p);c.save();c.rotate(-90,dp(12),(t+b)/2);c.drawText("road distance (m)",dp(12),(t+b)/2,p);c.restore();long min=Long.MAX_VALUE,max=Long.MIN_VALUE;double maxY=0;for(LinearTrackingEngine.Track tr:data)for(LinearTrackingEngine.SpeedSample s:tr.speedSamples){min=Math.min(min,s.timestampMs);max=Math.max(max,s.timestampMs);maxY=Math.max(maxY,s.worldYMetres);}if(min==Long.MAX_VALUE||max<=min||maxY<=0){c.drawText("Waiting for calibrated trajectory samples",l+dp(10),t+dp(25),p);return;}for(LinearTrackingEngine.Track tr:data){Path path=new Path();boolean started=false;for(LinearTrackingEngine.SpeedSample s:tr.speedSamples){float x=l+(float)(s.timestampMs-min)/(max-min)*(r-l);float y=b-(float)(s.worldYMetres/maxY)*(b-t);if(!started){path.moveTo(x,y);started=true;}else path.lineTo(x,y);}if(started){p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(dp(2));p.setColor(Color.HSVToColor(new float[]{(tr.id*47)%360,.8f,1f}));c.drawPath(path,p);}}p.setStyle(Paint.Style.FILL);}
    }
}
