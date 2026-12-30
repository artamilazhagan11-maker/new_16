package com.roadcount.linear;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * Linear-road lane layout in normalized source-frame coordinates.
 * Each longitudinal boundary is represented by two taps: far/up-road point, then near/down-road point.
 * Adjacent boundaries form one lane quadrilateral. Lane numbering follows the user's left-to-right
 * boundary order as seen in the configured image.
 */
public final class LaneConfiguration {
    private int laneCount;
    private double[] widthsMetres = new double[0];
    private float[][][] boundaries = new float[0][][];

    public synchronized int getLaneCount() { return laneCount; }
    public synchronized double[] getWidthsMetres() { return widthsMetres.clone(); }
    public synchronized float[][][] getBoundaries() { return deepCopy(boundaries); }
    public synchronized boolean isConfigured() { return laneCount > 0 && boundaries.length == laneCount + 1; }

    public synchronized void setGeometry(int count, double[] widths, float[][][] points) {
        if (count < 1 || count > 12) throw new IllegalArgumentException("Lane count must be between 1 and 12.");
        if (widths == null || widths.length != count) throw new IllegalArgumentException("Enter one width for each lane.");
        if (points == null || points.length != count + 1) throw new IllegalArgumentException("Lane layout needs " + (count + 1) + " boundaries.");
        for (int i=0;i<count;i++) {
            if (!(widths[i] > 0.5 && widths[i] <= 8.0)) throw new IllegalArgumentException("Lane widths must be between 0.5 m and 8 m.");
            if (points[i] == null || points[i].length != 2 || points[i+1] == null || points[i+1].length != 2)
                throw new IllegalArgumentException("Each lane boundary needs two endpoint taps.");
        }
        for (float[][] boundary : points) {
            if (boundary == null || boundary.length != 2 || boundary[0].length != 2 || boundary[1].length != 2)
                throw new IllegalArgumentException("Each boundary requires far and near points.");
            for (float[] p : boundary) if (p[0] < 0 || p[0] > 1 || p[1] < 0 || p[1] > 1)
                throw new IllegalArgumentException("Lane boundary point is outside the camera frame.");
        }
        for(int i=0;i<count;i++) {
            float[][] a=points[i], b=points[i+1];
            float area=polygonArea(new float[]{a[0][0],b[0][0],b[1][0],a[1][0]},
                                   new float[]{a[0][1],b[0][1],b[1][1],a[1][1]});
            if(area < 0.0005f) throw new IllegalArgumentException("Lane "+(i+1)+" has an invalid or crossed boundary. Re-mark its two adjacent lane lines.");
        }
        this.laneCount = count;
        this.widthsMetres = widths.clone();
        this.boundaries = deepCopy(points);
    }

    public synchronized double widthForLane(int oneBasedLane) {
        return oneBasedLane >= 1 && oneBasedLane <= widthsMetres.length ? widthsMetres[oneBasedLane - 1] : Double.NaN;
    }

    /** Returns one-based lane number; 0 means outside configured lane polygons. */
    public synchronized int laneForPoint(float x, float y) {
        if (!isConfigured()) return 0;
        for (int i=0;i<laneCount;i++) {
            float[][] a = boundaries[i], b = boundaries[i+1];
            // polygon order: far on boundary i, far on boundary i+1, near on i+1, near on i
            float[] px = {a[0][0], b[0][0], b[1][0], a[1][0]};
            float[] py = {a[0][1], b[0][1], b[1][1], a[1][1]};
            if (pointInPolygon(x,y,px,py)) return i+1;
        }
        return 0;
    }

    private static float polygonArea(float[] x,float[] y) {
        float area=0f;for(int i=0,j=x.length-1;i<x.length;j=i++)area+=x[j]*y[i]-x[i]*y[j];
        return Math.abs(area)*0.5f;
    }

    private static boolean pointInPolygon(float x,float y,float[] px,float[] py) {
        boolean inside=false;
        for(int i=0,j=px.length-1;i<px.length;j=i++) {
            boolean crosses=((py[i]>y)!=(py[j]>y)) &&
                (x < (px[j]-px[i])*(y-py[i])/(py[j]-py[i]+1e-12f)+px[i]);
            if(crosses) inside=!inside;
        }
        return inside;
    }

    public synchronized void rotate(int quarterTurnsClockwise) {
        int turns=((quarterTurnsClockwise%4)+4)%4;
        if(turns==0 || !isConfigured()) return;
        for(float[][] boundary:boundaries) for(float[] point:boundary) {
            float x=point[0], y=point[1];
            if(turns==1){point[0]=1f-y;point[1]=x;}
            else if(turns==2){point[0]=1f-x;point[1]=1f-y;}
            else {point[0]=y;point[1]=1f-x;}
        }
    }

    public synchronized void save(Context context) {
        SharedPreferences.Editor e=context.getSharedPreferences("roadcount_lanes",Context.MODE_PRIVATE).edit();
        e.putInt("count",laneCount);
        StringBuilder w=new StringBuilder(); for(double v:widthsMetres){if(w.length()>0)w.append(',');w.append(v);} e.putString("widths",w.toString());
        StringBuilder p=new StringBuilder();
        for(float[][] boundary:boundaries) for(float[] point:boundary) for(float v:point){if(p.length()>0)p.append(',');p.append(v);}
        e.putString("points",p.toString()).apply();
    }

    public synchronized void load(Context context) {
        SharedPreferences p=context.getSharedPreferences("roadcount_lanes",Context.MODE_PRIVATE);
        try {
            int count=p.getInt("count",0); if(count<1 || count>12)return;
            String[] ws=p.getString("widths","").split(",");
            String[] ps=p.getString("points","").split(",");
            if(ws.length!=count || ps.length!=(count+1)*4)return;
            double[] w=new double[count]; for(int i=0;i<count;i++)w[i]=Double.parseDouble(ws[i]);
            float[][][] b=new float[count+1][2][2]; int k=0;
            for(int i=0;i<count+1;i++)for(int j=0;j<2;j++)for(int c=0;c<2;c++)b[i][j][c]=Float.parseFloat(ps[k++]);
            setGeometry(count,w,b);
        } catch(Exception ignored) { laneCount=0;widthsMetres=new double[0];boundaries=new float[0][][]; }
    }

    private static float[][][] deepCopy(float[][][] source) {
        float[][][] copy=new float[source.length][][];
        for(int i=0;i<source.length;i++){copy[i]=new float[source[i].length][];for(int j=0;j<source[i].length;j++)copy[i][j]=source[i][j].clone();}
        return copy;
    }
}
