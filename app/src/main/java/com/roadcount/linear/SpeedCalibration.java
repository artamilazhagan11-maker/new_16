package com.roadcount.linear;

import android.content.Context;
import android.content.SharedPreferences;

/** Two-point local scale or four-point planar homography calibration. */
public class SpeedCalibration {
    public enum Mode { NONE, TWO_POINT, ROAD_PLANE }
    private Mode mode = Mode.NONE;
    private double metresPerPixel = 0;
    private double[] homography;
    private int viewWidth = 1, viewHeight = 1;

    public void setViewSize(int w, int h) { viewWidth = Math.max(1,w); viewHeight = Math.max(1,h); }
    public Mode getMode() { return mode; }
    public boolean isReady() { return mode != Mode.NONE; }

    public void setTwoPoint(float[] a, float[] b, double distanceMetres) {
        double dx = (b[0]-a[0]) * viewWidth;
        double dy = (b[1]-a[1]) * viewHeight;
        double px = Math.hypot(dx,dy);
        if (!(distanceMetres > 0) || px < 5) throw new IllegalArgumentException("Choose two points at least 5 pixels apart and enter a positive distance.");
        metresPerPixel = distanceMetres / px;
        homography = null;
        mode = Mode.TWO_POINT;
    }

    /** Points must be tapped in order: near-left, near-right, far-right, far-left. */
    public void setRoadPlane(float[][] imagePoints, double widthMetres, double lengthMetres) {
        if (imagePoints == null || imagePoints.length != 4 || widthMetres <= 0 || lengthMetres <= 0)
            throw new IllegalArgumentException("Four points, road width and road length are required.");
        double[][] world = {{0,0},{widthMetres,0},{widthMetres,lengthMetres},{0,lengthMetres}};
        double[][] a = new double[8][9];
        for (int i=0;i<4;i++) {
            double u=imagePoints[i][0]*viewWidth, v=imagePoints[i][1]*viewHeight;
            double x=world[i][0], y=world[i][1];
            int r=2*i;
            a[r][0]=u; a[r][1]=v; a[r][2]=1; a[r][6]=-x*u; a[r][7]=-x*v; a[r][8]=x;
            a[r+1][3]=u; a[r+1][4]=v; a[r+1][5]=1; a[r+1][6]=-y*u; a[r+1][7]=-y*v; a[r+1][8]=y;
        }
        double[] h=solve(a);
        homography=new double[]{h[0],h[1],h[2],h[3],h[4],h[5],h[6],h[7],1};
        mode=Mode.ROAD_PLANE;
    }

    public double[] toWorld(float nx, float ny) {
        if (mode == Mode.ROAD_PLANE && homography != null) {
            double u=nx*viewWidth, v=ny*viewHeight;
            double den=homography[6]*u+homography[7]*v+1;
            if (Math.abs(den)<1e-8) return null;
            return new double[]{(homography[0]*u+homography[1]*v+homography[2])/den,
                    (homography[3]*u+homography[4]*v+homography[5])/den};
        }
        if (mode == Mode.TWO_POINT) return new double[]{nx*viewWidth*metresPerPixel, ny*viewHeight*metresPerPixel};
        return null;
    }

    public void clear(Context c) { mode=Mode.NONE; metresPerPixel=0; homography=null; c.getSharedPreferences("roadcount_calibration",Context.MODE_PRIVATE).edit().clear().apply(); }

    public void save(Context c) {
        SharedPreferences.Editor e=c.getSharedPreferences("roadcount_calibration",Context.MODE_PRIVATE).edit();
        e.putString("mode",mode.name()).putFloat("mpp",(float)metresPerPixel);
        if (homography!=null) { StringBuilder s=new StringBuilder(); for(double x:homography){if(s.length()>0)s.append(',');s.append(x);} e.putString("h",s.toString()); }
        e.apply();
    }
    public void load(Context c) {
        SharedPreferences p=c.getSharedPreferences("roadcount_calibration",Context.MODE_PRIVATE);
        try {
            mode=Mode.valueOf(p.getString("mode","NONE")); metresPerPixel=p.getFloat("mpp",0);
            String s=p.getString("h",null);
            if(s!=null){String[] v=s.split(","); if(v.length==9){homography=new double[9];for(int i=0;i<9;i++)homography[i]=Double.parseDouble(v[i]);}}
            if(mode==Mode.ROAD_PLANE && homography==null)mode=Mode.NONE;
        } catch(Exception ex){mode=Mode.NONE;homography=null;}
    }
    private static double[] solve(double[][] a) {
        int n=8;
        for(int col=0;col<n;col++) {
            int pivot=col; for(int r=col+1;r<n;r++)if(Math.abs(a[r][col])>Math.abs(a[pivot][col]))pivot=r;
            if(Math.abs(a[pivot][col])<1e-10)throw new IllegalArgumentException("Calibration points are collinear or invalid.");
            double[] t=a[col];a[col]=a[pivot];a[pivot]=t;
            double d=a[col][col];for(int j=col;j<=n;j++)a[col][j]/=d;
            for(int r=0;r<n;r++)if(r!=col){double f=a[r][col];for(int j=col;j<=n;j++)a[r][j]-=f*a[col][j];}
        }
        double[] x=new double[n];for(int i=0;i<n;i++)x[i]=a[i][n];return x;
    }
}
