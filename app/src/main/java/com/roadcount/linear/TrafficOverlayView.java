package com.roadcount.linear;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.View;
import java.util.ArrayList;
import java.util.List;

/**
 * Screen overlay for the linear survey. All tracking geometry is stored in normalized
 * source-frame coordinates and mapped into the same FIT_CENTER viewport as the camera/video.
 * Completed track trajectories remain visible until the survey is reset.
 */
public class TrafficOverlayView extends View {
    public interface Listener {
        void onCalibrationPoints(float[][] points);
        void onLineMoved(float[] line);
        void onLineFinalized(float[] line);
        void onCountLinePoints(float[] line);
        void onTrackSelected(int trackId);
        void onLaneBoundaries(float[][][] boundaries, double[] widthsMetres);
    }

    private final Paint boxPaint=new Paint(3), trailPaint=new Paint(3), linePaint=new Paint(3),
            textPaint=new Paint(3), pointPaint=new Paint(3), heatPaint=new Paint(3), labelBgPaint=new Paint(3);
    private List<LinearTrackingEngine.Track> tracks=new ArrayList<>();
    private final float[] countLine=new float[]{0f,.58f,1f,.58f};
    private boolean movingLine=false;
    private float lastTouchX,lastTouchY;
    private boolean countLineSetup=false;
    private final ArrayList<float[]> countLinePoints=new ArrayList<>();
    private int calibrationCount=0;
    private final ArrayList<float[]> calibrationPoints=new ArrayList<>();
    private Listener listener;
    private float sourceAspect=16f/9f;
    private final RectF viewport=new RectF();
    private LaneConfiguration laneConfiguration;
    private int laneSetupCount=0;
    private double[] laneSetupWidths=new double[0];
    private final ArrayList<float[]> laneSetupPoints=new ArrayList<>();
    private boolean trajectoryHeatmapEnabled=false;

    public TrafficOverlayView(Context c) {
        super(c);
        boxPaint.setColor(0xFF18E2A6);boxPaint.setStyle(Paint.Style.STROKE);boxPaint.setStrokeWidth(3);
        trailPaint.setStyle(Paint.Style.STROKE);trailPaint.setStrokeWidth(3);trailPaint.setStrokeCap(Paint.Cap.ROUND);trailPaint.setStrokeJoin(Paint.Join.ROUND);
        linePaint.setColor(0xFF17E0A2);linePaint.setStrokeWidth(5);
        textPaint.setColor(Color.WHITE);textPaint.setTextSize(28);textPaint.setFakeBoldText(true);
        pointPaint.setColor(0xFFFFD24A);pointPaint.setStyle(Paint.Style.FILL);
        heatPaint.setColor(0x55FF5A36);heatPaint.setStyle(Paint.Style.FILL);
        labelBgPaint.setColor(0xBB101B29);labelBgPaint.setStyle(Paint.Style.FILL);
        setWillNotDraw(false);
    }

    public void setListener(Listener l){listener=l;}
    public void setTracks(List<LinearTrackingEngine.Track> value){tracks=value==null?new ArrayList<>():value;postInvalidate();}
    public void toggleTrajectoryHeatmap(){trajectoryHeatmapEnabled=!trajectoryHeatmapEnabled;postInvalidate();}
    public boolean isTrajectoryHeatmapEnabled(){return trajectoryHeatmapEnabled;}
    public float getLineY(){return (countLine[1]+countLine[3])*0.5f;}
    public float[] getCountLine(){return countLine.clone();}
    public void setLineY(float normalizedY){setCountLine(new float[]{0f,Math.max(.08f,Math.min(.92f,normalizedY)),1f,Math.max(.08f,Math.min(.92f,normalizedY))});}
    public void setCountLine(float[] line){if(line!=null&&line.length==4){System.arraycopy(line,0,countLine,0,4);postInvalidate();}}
    public void beginCountLineSetup(){countLineSetup=true;countLinePoints.clear();postInvalidate();}
    public void cancelCountLineSetup(){countLineSetup=false;countLinePoints.clear();postInvalidate();}
    public void setSourceFrameSize(int width,int height){if(width>0&&height>0){sourceAspect=(float)width/(float)height;postInvalidate();}}
    public void setLaneConfiguration(LaneConfiguration config){laneConfiguration=config;postInvalidate();}
    public void beginLaneSetup(int count,double[] widths){laneSetupCount=count;laneSetupWidths=widths.clone();laneSetupPoints.clear();postInvalidate();}
    public void cancelLaneSetup(){laneSetupCount=0;laneSetupPoints.clear();postInvalidate();}
    public void beginCalibration(int points){calibrationCount=points;calibrationPoints.clear();invalidate();}
    public void clearCalibration(){calibrationCount=0;calibrationPoints.clear();invalidate();}
    public int getWidthPx(){return getWidth();}
    public int getHeightPx(){return getHeight();}

    private RectF calculateViewport(){
        float vw=Math.max(1,getWidth()),vh=Math.max(1,getHeight()),viewAspect=vw/vh;
        float w,h,left,top;
        if(viewAspect>sourceAspect){h=vh;w=h*sourceAspect;left=(vw-w)/2f;top=0;}
        else {w=vw;h=w/sourceAspect;left=0;top=(vh-h)/2f;}
        viewport.set(left,top,left+w,top+h);
        return viewport;
    }
    private float mapX(float nx){return viewport.left+nx*viewport.width();}
    private float mapY(float ny){return viewport.top+ny*viewport.height();}
    private float unmapX(float x){return (x-viewport.left)/Math.max(1,viewport.width());}
    private float unmapY(float y){return (y-viewport.top)/Math.max(1,viewport.height());}
    private float dp(float v){return v*getResources().getDisplayMetrics().density;}

    @Override protected void onDraw(Canvas c){
        super.onDraw(c);calculateViewport();
        c.save();c.clipRect(viewport);
        float x1=mapX(countLine[0]),y1=mapY(countLine[1]),x2=mapX(countLine[2]),y2=mapY(countLine[3]);
        c.drawLine(x1,y1,x2,y2,linePaint);
        c.drawCircle(x1,y1,dp(5),pointPaint);c.drawCircle(x2,y2,dp(5),pointPaint);
        float labelX=(x1+x2)*0.5f,labelY=(y1+y2)*0.5f;
        c.drawRoundRect(labelX-dp(112),Math.max(viewport.top+dp(5),labelY-dp(34)),labelX+dp(112),Math.max(viewport.top+dp(31),labelY-dp(6)),dp(6),dp(6),labelBgPaint);
        c.drawText("COUNT LINE  •  drag to move",labelX-dp(102),Math.max(viewport.top+dp(25),labelY-dp(13)),textPaint);
        if(countLineSetup){
            textPaint.setColor(0xFFFFD24A);
            c.drawText("COUNT LINE SETUP • tap two endpoints across all lanes",viewport.left+dp(12),viewport.top+dp(24),textPaint);
            for(int i=0;i<countLinePoints.size();i++){float[] p=countLinePoints.get(i);float px=mapX(p[0]),py=mapY(p[1]);c.drawCircle(px,py,dp(9),pointPaint);c.drawText(String.valueOf(i+1),px+dp(10),py-dp(8),textPaint);}
            textPaint.setColor(Color.WHITE);
        }

        // User-configured longitudinal lane boundaries and lane labels.
        if(laneConfiguration!=null && laneConfiguration.isConfigured()){
            float[][][] boundaries=laneConfiguration.getBoundaries();
            double[] widths=laneConfiguration.getWidthsMetres();
            Paint lanePaint=new Paint(3);lanePaint.setColor(0xFFFFD34D);lanePaint.setStrokeWidth(dp(2));lanePaint.setStyle(Paint.Style.STROKE);
            for(int i=0;i<boundaries.length;i++){
                float[][] b=boundaries[i];
                c.drawLine(mapX(b[0][0]),mapY(b[0][1]),mapX(b[1][0]),mapY(b[1][1]),lanePaint);
                if(i<laneConfiguration.getLaneCount()){
                    float[][] next=boundaries[i+1];
                    float cx=(b[0][0]+next[0][0]+next[1][0]+b[1][0])/4f;
                    float cy=(b[0][1]+next[0][1]+next[1][1]+b[1][1])/4f;
                    String label="L"+(i+1)+"  "+String.format(java.util.Locale.US,"%.1fm",widths[i]);
                    float px=mapX(cx),py=mapY(cy);
                    c.drawRoundRect(px-dp(34),py-dp(18),px+dp(34),py+dp(12),dp(5),dp(5),labelBgPaint);
                    c.drawText(label,px-dp(28),py+dp(3),textPaint);
                }
            }
        }
        // Lane setup tap markers and instructions.
        if(laneSetupCount>0){
            pointPaint.setColor(0xFFFFA64D);
            for(int i=0;i<laneSetupPoints.size();i++){
                float[] p=laneSetupPoints.get(i);float px=mapX(p[0]),py=mapY(p[1]);
                c.drawCircle(px,py,dp(8),pointPaint);c.drawText(String.valueOf(i+1),px+dp(10),py-dp(8),textPaint);
            }
            textPaint.setColor(0xFFFFD24A);
            c.drawText("LANE SETUP • boundary "+(laneSetupPoints.size()/2+1)+" of "+(laneSetupCount+1)+" • tap far then near",viewport.left+dp(12),viewport.top+dp(24),textPaint);
            textPaint.setColor(Color.WHITE);pointPaint.setColor(0xFFFFD24A);
        }

        // Optional trajectory-density heatmap. This is a spatial concentration overlay
        // generated from the retained track paths, not a calibrated speed heatmap.
        if(trajectoryHeatmapEnabled){
            final int cols=36,rows=22;
            int[][] density=new int[cols][rows];int max=0;
            for(LinearTrackingEngine.Track t:tracks){
                for(float[] pt:t.trail){
                    int gx=Math.max(0,Math.min(cols-1,(int)(pt[0]*cols)));
                    int gy=Math.max(0,Math.min(rows-1,(int)(pt[1]*rows)));
                    density[gx][gy]++;
                    if(density[gx][gy]>max)max=density[gx][gy];
                }
            }
            if(max>0){
                heatPaint.setStyle(Paint.Style.FILL);
                float cellW=viewport.width()/cols,cellH=viewport.height()/rows;
                for(int gx=0;gx<cols;gx++)for(int gy=0;gy<rows;gy++){
                    int value=density[gx][gy];if(value==0)continue;
                    int alpha=28+(int)(112.0*Math.sqrt(value/(double)max));
                    heatPaint.setColor(Color.argb(Math.min(150,alpha),255,82,38));
                    float cx=viewport.left+(gx+.5f)*cellW,cy=viewport.top+(gy+.5f)*cellH;
                    c.drawCircle(cx,cy,Math.max(cellW,cellH)*1.25f,heatPaint);
                }
            }
        }

        // Draw ALL retained trajectories, including vehicles that have already left the view.
        for(LinearTrackingEngine.Track t:tracks){
            if(t.trail.size()>1){
                Path path=new Path();float[] first=t.trail.get(0);path.moveTo(mapX(first[0]),mapY(first[1]));
                for(int i=1;i<t.trail.size();i++){float[] pt=t.trail.get(i);path.lineTo(mapX(pt[0]),mapY(pt[1]));}
                trailPaint.setColor(trackColor(t.id));
                trailPaint.setAlpha(t.active?105:48);
                c.drawPath(path,trailPaint);
                // A few small points make movement direction/history easier to inspect.
                int trailAlpha=t.active?105:48;
                for(int i=0;i<t.trail.size();i+=Math.max(1,t.trail.size()/16)){
                    float[] pt=t.trail.get(i);
                    trailPaint.setAlpha(Math.max(22,trailAlpha-18));
                    c.drawCircle(mapX(pt[0]),mapY(pt[1]),dp(1.8f),trailPaint);
                }
                trailPaint.setAlpha(trailAlpha);
            }
            if(t.active){
                RectF r=new RectF(mapX(t.box.left),mapY(t.box.top),mapX(t.box.right),mapY(t.box.bottom));
                c.drawRoundRect(r,dp(5),dp(5),boxPaint);
                String label="#"+t.id+" "+t.vehicleClass+(t.laneNumber>0?" • L"+t.laneNumber:"")+(Double.isFinite(t.speedKmh)?String.format(java.util.Locale.US," %.0f km/h",t.speedKmh):"");
                float trackLabelY=Math.max(viewport.top+dp(30),r.top-dp(8));
                c.drawText(label,Math.max(viewport.left+dp(4),r.left),trackLabelY,textPaint);
                c.drawCircle(mapX(t.cx),mapY(t.box.bottom),dp(4),pointPaint);
            }
        }
        for(int i=0;i<calibrationPoints.size();i++){
            float[] p=calibrationPoints.get(i);float x=mapX(p[0]),yy=mapY(p[1]);
            c.drawCircle(x,yy,dp(10),pointPaint);c.drawText(String.valueOf(i+1),x+dp(12),yy-dp(10),textPaint);
        }
        if(calibrationCount>0){
            textPaint.setColor(0xFFFFD24A);
            c.drawRoundRect(viewport.left+dp(8),viewport.top+dp(8),viewport.left+dp(310),viewport.top+dp(42),dp(5),dp(5),labelBgPaint);
            c.drawText("CALIBRATION: tap "+(calibrationCount-calibrationPoints.size())+" more point(s)",viewport.left+dp(14),viewport.top+dp(31),textPaint);
            textPaint.setColor(Color.WHITE);
        }
        c.restore();
    }

    private int trackColor(int id){
        float hue=(id*47f)%360f;
        return Color.HSVToColor(new float[]{hue,.88f,1f});
    }

    @Override public boolean onTouchEvent(MotionEvent e){
        calculateViewport();float x=e.getX(),y=e.getY();
        boolean inside=viewport.contains(x,y);
        switch(e.getActionMasked()){
            case MotionEvent.ACTION_DOWN:
                if(!inside)return false;
                if(countLineSetup){
                    countLinePoints.add(new float[]{clamp01(unmapX(x)),clamp01(unmapY(y))});invalidate();
                    if(countLinePoints.size()==2){float[] line={countLinePoints.get(0)[0],countLinePoints.get(0)[1],countLinePoints.get(1)[0],countLinePoints.get(1)[1]};countLineSetup=false;countLinePoints.clear();if(listener!=null)listener.onCountLinePoints(line);}
                    return true;
                }
                if(laneSetupCount>0){
                    laneSetupPoints.add(new float[]{clamp01(unmapX(x)),clamp01(unmapY(y))});
                    invalidate();
                    if(laneSetupPoints.size()==(laneSetupCount+1)*2){
                        float[][][] boundaries=new float[laneSetupCount+1][2][2];int k=0;
                        for(int i=0;i<laneSetupCount+1;i++)for(int j=0;j<2;j++)boundaries[i][j]=laneSetupPoints.get(k++).clone();
                        int completedCount=laneSetupCount;double[] completedWidths=laneSetupWidths.clone();
                        laneSetupCount=0;laneSetupPoints.clear();
                        if(listener!=null)listener.onLaneBoundaries(boundaries,completedWidths);
                    }
                    return true;
                }
                if(calibrationCount>0){
                    calibrationPoints.add(new float[]{clamp01(unmapX(x)),clamp01(unmapY(y))});invalidate();
                    if(calibrationPoints.size()==calibrationCount){float[][]p=calibrationPoints.toArray(new float[0][]);calibrationCount=0;if(listener!=null)listener.onCalibrationPoints(p);}return true;
                }
                float distanceToLine=distanceToSegment(x,y,mapX(countLine[0]),mapY(countLine[1]),mapX(countLine[2]),mapY(countLine[3]));
                movingLine=distanceToLine<Math.max(dp(28),getHeight()*.03f);
                lastTouchX=x;lastTouchY=y;
                if(!movingLine){
                    for(int i=tracks.size()-1;i>=0;i--){LinearTrackingEngine.Track t=tracks.get(i);if(!t.active)continue;
                        RectF hit=new RectF(mapX(t.box.left),mapY(t.box.top),mapX(t.box.right),mapY(t.box.bottom));hit.inset(-dp(14),-dp(14));
                        if(hit.contains(x,y)){if(listener!=null)listener.onTrackSelected(t.id);return true;}
                    }
                }
                return true;
            case MotionEvent.ACTION_MOVE:
                if(movingLine){
                    float dx=(x-lastTouchX)/Math.max(1f,viewport.width()),dy=(y-lastTouchY)/Math.max(1f,viewport.height());
                    for(int i=0;i<4;i+=2){countLine[i]=clamp01(countLine[i]+dx);countLine[i+1]=clamp01(countLine[i+1]+dy);}
                    lastTouchX=x;lastTouchY=y;invalidate();if(listener!=null)listener.onLineMoved(countLine.clone());
                }return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                if(movingLine&&listener!=null)listener.onLineFinalized(countLine.clone());movingLine=false;return true;
        }
        return true;
    }
    private float clamp01(float v){return Math.max(0f,Math.min(1f,v));}
    private float distanceToSegment(float px,float py,float x1,float y1,float x2,float y2){
        float dx=x2-x1,dy=y2-y1;float len=dx*dx+dy*dy;
        if(len<1f)return (float)Math.hypot(px-x1,py-y1);
        float t=((px-x1)*dx+(py-y1)*dy)/len;t=Math.max(0f,Math.min(1f,t));
        return (float)Math.hypot(px-(x1+t*dx),py-(y1+t*dy));
    }
}
