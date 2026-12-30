package com.roadcount.linear;

import android.Manifest;
import android.app.AlertDialog;
import android.content.ContentValues;
import android.content.res.Configuration;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Matrix;
import android.graphics.ImageFormat;
import android.graphics.Rect;
import android.graphics.YuvImage;
import android.media.Image;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.os.Bundle;
import android.os.SystemClock;
import android.provider.MediaStore;
import android.view.Gravity;
import android.view.Surface;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.HorizontalScrollView;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import androidx.activity.ComponentActivity;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.camera.core.CameraSelector;
import androidx.camera.core.ImageAnalysis;
import androidx.camera.core.ImageProxy;
import androidx.camera.core.Preview;
import androidx.camera.video.MediaStoreOutputOptions;
import androidx.camera.video.Quality;
import androidx.camera.video.QualitySelector;
import androidx.camera.video.Recorder;
import androidx.camera.video.Recording;
import androidx.camera.video.VideoCapture;
import androidx.camera.video.VideoRecordEvent;
import androidx.camera.view.PreviewView;
import androidx.core.content.ContextCompat;
import com.google.mediapipe.framework.image.BitmapImageBuilder;
import com.google.mediapipe.framework.image.MPImage;
import com.google.mediapipe.tasks.core.BaseOptions;
import com.google.mediapipe.tasks.vision.core.RunningMode;
import com.google.mediapipe.tasks.vision.objectdetector.ObjectDetector;
import com.google.mediapipe.tasks.vision.objectdetector.ObjectDetectorResult;
import java.io.ByteArrayOutputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends ComponentActivity {
    private PreviewView previewView;
    private android.widget.ImageView videoFrameView;
    private TrafficOverlayView overlay;
    private TextView status,totalText,classText,speedText,trackText,recordText;
    private ObjectDetector detector;
    private ImageAnalysis imageAnalysis;
    private Preview previewUseCase;
    private int lastDisplayRotation = Surface.ROTATION_0;
    private volatile int analysisFrameWidth = 640, analysisFrameHeight = 360;
    private volatile Bitmap lastVideoFrame;
    private VideoCapture<Recorder> videoCapture;
    private Recording recording;
    private final ExecutorService inferenceExecutor=Executors.newSingleThreadExecutor();
    private final ExecutorService videoExecutor=Executors.newSingleThreadExecutor();
    private final LinearTrackingEngine tracker=new LinearTrackingEngine();
    private final SpeedCalibration calibration=new SpeedCalibration();
    private final LaneConfiguration laneConfiguration=new LaneConfiguration();
    private volatile float[] countLine=new float[]{0f,.58f,1f,.58f};
    private long liveStartMs=0;
    private volatile boolean analysingVideo=false;
    private volatile boolean livePaused=false;

    private final ActivityResultLauncher<String> videoPicker=registerForActivityResult(new ActivityResultContracts.GetContent(),uri->{if(uri!=null) analyseVideo(uri);});
    private final ActivityResultLauncher<String> csvCreator=registerForActivityResult(new ActivityResultContracts.CreateDocument("text/csv"),uri->{if(uri!=null)writeCsv(uri);});
    private final ActivityResultLauncher<String[]> permissions=registerForActivityResult(new ActivityResultContracts.RequestMultiplePermissions(),result->{if(Boolean.TRUE.equals(result.get(Manifest.permission.CAMERA)))startCamera();else setStatus("Camera permission is required.");});

    @Override protected void onCreate(Bundle b){super.onCreate(b);calibration.load(this);laneConfiguration.load(this);tracker.setLaneConfiguration(laneConfiguration);countLine=loadCountLine();lastDisplayRotation=getDisplayRotation();
        int savedRotation=getSharedPreferences("roadcount_ui_state",MODE_PRIVATE).getInt("display_rotation",lastDisplayRotation);
        int startupDelta=(lastDisplayRotation-savedRotation+4)%4;
        if(startupDelta!=0){laneConfiguration.rotate(startupDelta);laneConfiguration.save(this);rotateCountLine(startupDelta);saveCountLine();if(calibration.isReady())calibration.clear(this);}
        saveDisplayRotation();buildUi();
        try{BaseOptions base=BaseOptions.builder().setModelAssetPath("efficientdet_lite0.tflite").build();
            ObjectDetector.ObjectDetectorOptions opts=ObjectDetector.ObjectDetectorOptions.builder().setBaseOptions(base).setRunningMode(RunningMode.IMAGE).setScoreThreshold(.35f).setMaxResults(60).build();
            detector=ObjectDetector.createFromOptions(this,opts);setStatus("AI detector ready • Linear survey only");
        }catch(Exception e){setStatus("Detector unavailable: "+e.getMessage());}
        if(ContextCompat.checkSelfPermission(this,Manifest.permission.CAMERA)==PackageManager.PERMISSION_GRANTED)startCamera();else permissions.launch(new String[]{Manifest.permission.CAMERA});
    }

    private void buildUi(){
        boolean landscape=getResources().getConfiguration().orientation==Configuration.ORIENTATION_LANDSCAPE;
        LinearLayout root=new LinearLayout(this);root.setOrientation(landscape?LinearLayout.HORIZONTAL:LinearLayout.VERTICAL);
        root.setBackgroundColor(0xFF101B29);root.setPadding(dp(6),dp(5),dp(6),dp(5));

        LinearLayout mainPane=new LinearLayout(this);mainPane.setOrientation(LinearLayout.VERTICAL);
        if(landscape)root.addView(mainPane,new LinearLayout.LayoutParams(0,-1,1f));
        else root.addView(mainPane,new LinearLayout.LayoutParams(-1,0,1f));

        LinearLayout header=new LinearLayout(this);header.setGravity(Gravity.CENTER_VERTICAL);header.setPadding(dp(8),0,dp(8),0);
        TextView title=new TextView(this);title.setText("ROADCOUNT  /  LINEAR SURVEY");title.setTextColor(-1);title.setTextSize(landscape?18:17);title.setTypeface(null,1);
        header.addView(title,new LinearLayout.LayoutParams(0,dp(38),1));
        recordText=small(recording==null?"● READY":"● RECORDING",0xFF32D6A3,13);header.addView(recordText);mainPane.addView(header);
        status=small("Rotate phone for a wider road view • full camera frame retained",0xFFB9C7D8,11);
        status.setPadding(dp(8),dp(2),dp(8),dp(5));mainPane.addView(status);

        previewView=new PreviewView(this);previewView.setScaleType(PreviewView.ScaleType.FIT_CENTER);
        overlay=new TrafficOverlayView(this);overlay.setCountLine(countLine);overlay.setSourceFrameSize(analysisFrameWidth,analysisFrameHeight);overlay.setLaneConfiguration(laneConfiguration);
        LinearLayout previewBox=new LinearLayout(this);previewBox.setOrientation(LinearLayout.VERTICAL);previewBox.setBackgroundColor(0xFF080D14);
        android.widget.FrameLayout frame=new android.widget.FrameLayout(this);
        frame.addView(previewView,new android.widget.FrameLayout.LayoutParams(-1,-1));
        videoFrameView=new android.widget.ImageView(this);videoFrameView.setScaleType(android.widget.ImageView.ScaleType.FIT_CENTER);videoFrameView.setVisibility(View.GONE);
        frame.addView(videoFrameView,new android.widget.FrameLayout.LayoutParams(-1,-1));
        frame.addView(overlay,new android.widget.FrameLayout.LayoutParams(-1,-1));
        previewBox.addView(frame,new LinearLayout.LayoutParams(-1,0,1f));
        mainPane.addView(previewBox,new LinearLayout.LayoutParams(-1,0,1f));
        if(livePaused){previewView.setVisibility(View.GONE);videoFrameView.setVisibility(View.VISIBLE);if(lastVideoFrame!=null)videoFrameView.setImageBitmap(lastVideoFrame);}
        overlay.setListener(new TrafficOverlayView.Listener(){
            public void onCalibrationPoints(float[][]p){finishCalibration(p);}
            public void onLineMoved(float[] line){countLine=line.clone();tracker.setCountLine(countLine);}
            public void onTrackSelected(int id){showTrackClassification(id);}
            public void onLineFinalized(float[] line){countLine=line.clone();saveCountLine();tracker.setCountLine(countLine);setStatus("Count line updated • existing paths retained • new crossings use this line");}
            public void onCountLinePoints(float[] line){
                if(Math.hypot(line[2]-line[0],line[3]-line[1])<0.05){Toast.makeText(MainActivity.this,"Choose two distinct points across the road.",Toast.LENGTH_LONG).show();return;}
                countLine=line.clone();saveCountLine();tracker.setCountLine(countLine);overlay.setCountLine(countLine);setStatus("Angled count line saved across configured road lanes");
            }
            public void onLaneBoundaries(float[][][] boundaries,double[] widths){
                try{laneConfiguration.setGeometry(widths.length,widths,boundaries);laneConfiguration.save(MainActivity.this);tracker.setLaneConfiguration(laneConfiguration);overlay.setLaneConfiguration(laneConfiguration);overlay.setTracks(tracker.allTracks());updateStats(tracker.snapshot());setStatus("Lane layout saved • "+widths.length+" lanes configured");}
                catch(Exception ex){Toast.makeText(MainActivity.this,ex.getMessage(),Toast.LENGTH_LONG).show();}
            }
        });

        LinearLayout stats=new LinearLayout(this);stats.setGravity(Gravity.CENTER_VERTICAL);stats.setPadding(0,dp(4),0,dp(4));
        LinearLayout c1=statCard("TOTAL","0"),c2=statCard("CLASS / DIRECTION","2W 0 • CAR 0 • BUS 0"),c3=statCard("AVG SPEED","—"),c4=statCard("AVG TRACK TIME","—");
        totalText=(TextView)c1.getTag();classText=(TextView)c2.getTag();speedText=(TextView)c3.getTag();trackText=(TextView)c4.getTag();
        if(landscape){
            stats.addView(c1,new LinearLayout.LayoutParams(0,dp(56),1));stats.addView(c2,new LinearLayout.LayoutParams(0,dp(56),2));
            stats.addView(c3,new LinearLayout.LayoutParams(0,dp(56),1));stats.addView(c4,new LinearLayout.LayoutParams(0,dp(56),1));
            mainPane.addView(stats,new LinearLayout.LayoutParams(-1,dp(64)));
        }else{
            HorizontalScrollView statsScroll=new HorizontalScrollView(this);statsScroll.setHorizontalScrollBarEnabled(false);
            stats.addView(c1,new LinearLayout.LayoutParams(dp(116),dp(56)));stats.addView(c2,new LinearLayout.LayoutParams(dp(220),dp(56)));
            stats.addView(c3,new LinearLayout.LayoutParams(dp(116),dp(56)));stats.addView(c4,new LinearLayout.LayoutParams(dp(140),dp(56)));
            statsScroll.addView(stats);mainPane.addView(statsScroll,new LinearLayout.LayoutParams(-1,dp(64)));
        }

        LinearLayout actions=new LinearLayout(this);actions.setGravity(Gravity.CENTER_VERTICAL);
        if(landscape){
            actions.setOrientation(LinearLayout.VERTICAL);ScrollView actionScroll=new ScrollView(this);actionScroll.setFillViewport(false);actionScroll.addView(actions);
            root.addView(actionScroll,new LinearLayout.LayoutParams(dp(220),-1));
            addButton(actions,"● RECORD",0xFFB82C41,v->startRecording(),true);
            addButton(actions,"■ STOP",0xFF45566C,v->stopRecording(),true);
            addButton(actions,"ANALYSE VIDEO",0xFF206D65,v->videoPicker.launch("video/*"),true);
            addButton(actions,"SPEED CAL",0xFF315C8C,v->showCalibrationMenu(),true);
            addButton(actions,"LANES",0xFF247A69,v->showLaneSetupDialog(),true);
            addButton(actions,"SET LINE",0xFF80642E,v->overlay.beginCountLineSetup(),true);
            addButton(actions,"HEATMAP",0xFF7A4E38,v->{overlay.toggleTrajectoryHeatmap();setStatus(overlay.isTrajectoryHeatmapEnabled()?"Trajectory density heatmap ON":"Trajectory density heatmap OFF");},true);
            addButton(actions,"ANALYTICS",0xFF455E79,v->showAnalytics(),true);
            addButton(actions,"CLASS CATALOG",0xFF315C8C,v->showClassCatalog(),true);
            addButton(actions,"MANUAL COUNT",0xFF6B5A2C,v->showManualCountDialog(),true);
            addButton(actions,"EXPORT CSV",0xFF6B5A2C,v->csvCreator.launch("ROADCOUNT_linear_"+new SimpleDateFormat("yyyyMMdd_HHmm",Locale.US).format(new Date())+".csv"),true);
            addButton(actions,"RESET",0xFF566270,v->{tracker.reset();livePaused=false;if(lastVideoFrame!=null){lastVideoFrame.recycle();lastVideoFrame=null;}overlay.clearCalibration();videoFrameView.setVisibility(View.GONE);videoFrameView.setImageDrawable(null);previewView.setVisibility(View.VISIBLE);overlay.setTracks(new ArrayList<>());updateStats(tracker.snapshot());setStatus("Survey trails and counters cleared");},true);
        }else{
            actions.setOrientation(LinearLayout.HORIZONTAL);HorizontalScrollView actionScroller=new HorizontalScrollView(this);actionScroller.setHorizontalScrollBarEnabled(true);actionScroller.addView(actions);
            mainPane.addView(actionScroller,new LinearLayout.LayoutParams(-1,dp(54)));
            addButton(actions,"● RECORD",0xFFB82C41,v->startRecording(),false);
            addButton(actions,"■ STOP",0xFF45566C,v->stopRecording(),false);
            addButton(actions,"ANALYSE VIDEO",0xFF206D65,v->videoPicker.launch("video/*"),false);
            addButton(actions,"SPEED CAL",0xFF315C8C,v->showCalibrationMenu(),false);
            addButton(actions,"LANES",0xFF247A69,v->showLaneSetupDialog(),false);
            addButton(actions,"SET LINE",0xFF80642E,v->overlay.beginCountLineSetup(),false);
            addButton(actions,"HEATMAP",0xFF7A4E38,v->{overlay.toggleTrajectoryHeatmap();setStatus(overlay.isTrajectoryHeatmapEnabled()?"Trajectory density heatmap ON":"Trajectory density heatmap OFF");},false);
            addButton(actions,"ANALYTICS",0xFF455E79,v->showAnalytics(),false);
            addButton(actions,"CLASS CATALOG",0xFF315C8C,v->showClassCatalog(),false);
            addButton(actions,"MANUAL COUNT",0xFF6B5A2C,v->showManualCountDialog(),false);
            addButton(actions,"EXPORT CSV",0xFF6B5A2C,v->csvCreator.launch("ROADCOUNT_linear_"+new SimpleDateFormat("yyyyMMdd_HHmm",Locale.US).format(new Date())+".csv"),false);
            addButton(actions,"RESET",0xFF566270,v->{tracker.reset();livePaused=false;if(lastVideoFrame!=null){lastVideoFrame.recycle();lastVideoFrame=null;}overlay.clearCalibration();videoFrameView.setVisibility(View.GONE);videoFrameView.setImageDrawable(null);previewView.setVisibility(View.VISIBLE);overlay.setTracks(new ArrayList<>());updateStats(tracker.snapshot());setStatus("Survey trails and counters cleared");},false);
        }
        setContentView(root);
        overlay.setTracks(tracker.allTracks());
        updateStats(tracker.snapshot());
    }

    private int getDisplayRotation(){
        android.view.Display display=getWindowManager().getDefaultDisplay();
        return display.getRotation();
    }
    private float[] loadCountLine(){
        String raw=getSharedPreferences("roadcount_count_line",MODE_PRIVATE).getString("points",null);
        if(raw!=null){try{String[] p=raw.split(",");if(p.length==4)return new float[]{Float.parseFloat(p[0]),Float.parseFloat(p[1]),Float.parseFloat(p[2]),Float.parseFloat(p[3])};}catch(Exception ignored){}}
        return new float[]{0f,.58f,1f,.58f};
    }
    private void saveCountLine(){
        getSharedPreferences("roadcount_count_line",MODE_PRIVATE).edit().putString("points",countLine[0]+","+countLine[1]+","+countLine[2]+","+countLine[3]).apply();
    }
    private void saveDisplayRotation(){
        getSharedPreferences("roadcount_ui_state",MODE_PRIVATE).edit().putInt("display_rotation",lastDisplayRotation).apply();
    }
    private void rotateCountLine(int quarterTurns){
        int turns=((quarterTurns%4)+4)%4;float[] rotated=countLine.clone();
        for(int i=0;i<4;i+=2){float x=countLine[i],y=countLine[i+1];
            if(turns==1){rotated[i]=1f-y;rotated[i+1]=x;}
            else if(turns==2){rotated[i]=1f-x;rotated[i+1]=1f-y;}
            else if(turns==3){rotated[i]=y;rotated[i+1]=1f-x;}
        }
        countLine=rotated;
    }

    @Override public void onConfigurationChanged(Configuration newConfig){
        super.onConfigurationChanged(newConfig);
        int newRotation=getDisplayRotation();int delta=(newRotation-lastDisplayRotation+4)%4;
        if(overlay!=null)countLine=overlay.getCountLine();
        if(!livePaused && delta!=0){
            tracker.endActiveTracksForOrientationChange();
            tracker.rotateRetainedTrajectories(delta);
            rotateCountLine(delta);
            laneConfiguration.rotate(delta);laneConfiguration.save(this);
            if(calibration.isReady())calibration.clear(this);
            saveCountLine();
        }
        buildUi();overlay.setCountLine(countLine);tracker.setCountLine(countLine);overlay.setSourceFrameSize(analysisFrameWidth,analysisFrameHeight);overlay.setTracks(tracker.allTracks());
        if(previewUseCase!=null){
            previewUseCase.setTargetRotation(newRotation);
            previewUseCase.setSurfaceProvider(previewView.getSurfaceProvider());
        }
        if(imageAnalysis!=null)imageAnalysis.setTargetRotation(newRotation);
        if(videoCapture!=null)videoCapture.setTargetRotation(newRotation);
        lastDisplayRotation=newRotation;saveDisplayRotation();
        if(delta!=0&&!livePaused)setStatus("Orientation changed • vehicle trails retained • recalibrate speed for this camera view");
        else setStatus(newConfig.orientation==Configuration.ORIENTATION_LANDSCAPE?"Landscape view • wide road coverage":"Portrait view • full camera frame visible");
    }
    private TextView small(String s,int color,int size){TextView t=new TextView(this);t.setText(s);t.setTextColor(color);t.setTextSize(size);return t;}
    private LinearLayout statCard(String label,String value){LinearLayout box=new LinearLayout(this);box.setOrientation(LinearLayout.VERTICAL);box.setBackgroundColor(0xFF1C2B3D);box.setPadding(dp(8),dp(5),dp(6),dp(5));TextView a=small(label,0xFFAFC1D5,10),b=small(value,-1,label.startsWith("CLASS")?11:15);b.setTypeface(null,1);box.addView(a);box.addView(b);box.setTag(b);return box;}
    private void addButton(LinearLayout parent,String label,int color,View.OnClickListener click,boolean vertical){Button b=new Button(this);b.setText(label);b.setTextSize(10);b.setTextColor(-1);b.setAllCaps(false);b.setBackgroundTintList(android.content.res.ColorStateList.valueOf(color));b.setOnClickListener(click);parent.addView(b,vertical?new LinearLayout.LayoutParams(-1,dp(46)):new LinearLayout.LayoutParams(dp(116),dp(48)));}
    private int dp(int x){return (int)(x*getResources().getDisplayMetrics().density+.5f);}
    private void setStatus(String s){runOnUiThread(()->status.setText(s));}

    private void startCamera(){
        final com.google.common.util.concurrent.ListenableFuture<androidx.camera.lifecycle.ProcessCameraProvider> f=androidx.camera.lifecycle.ProcessCameraProvider.getInstance(this);
        f.addListener(()->{try{androidx.camera.lifecycle.ProcessCameraProvider provider=f.get();
            int rotation=getDisplayRotation();
            previewUseCase=new Preview.Builder().setTargetRotation(rotation).build();previewUseCase.setSurfaceProvider(previewView.getSurfaceProvider());
            Recorder recorder=new Recorder.Builder().setQualitySelector(QualitySelector.from(Quality.HD)).build();videoCapture=VideoCapture.withOutput(recorder);videoCapture.setTargetRotation(rotation);
            imageAnalysis=new ImageAnalysis.Builder().setTargetRotation(rotation).setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST).setTargetResolution(new android.util.Size(640,360)).build();
            imageAnalysis.setAnalyzer(inferenceExecutor,proxy->{try{if(detector!=null&&!analysingVideo&&!livePaused){Bitmap bmp=toBitmap(proxy);if(bmp!=null){runDetection(bmp,SystemClock.elapsedRealtime());bmp.recycle();}}}catch(Exception ex){setStatus("Frame analysis: "+ex.getMessage());}finally{proxy.close();}});
            provider.unbindAll();provider.bindToLifecycle(this,CameraSelector.DEFAULT_BACK_CAMERA,previewUseCase,imageAnalysis,videoCapture);
            liveStartMs=SystemClock.elapsedRealtime();setStatus(detector==null?"Camera active • model unavailable":"Camera active • AI vehicle detection running");
        }catch(Exception e){setStatus("Camera start failed: "+e.getMessage());}},ContextCompat.getMainExecutor(this));
    }
    private void runDetection(Bitmap bmp,long timeMs){
        if(detector==null)return;MPImage image=new BitmapImageBuilder(bmp).build();ObjectDetectorResult result; synchronized(detector){result=detector.detect(image);}
        analysisFrameWidth=bmp.getWidth();analysisFrameHeight=bmp.getHeight();
        overlay.setSourceFrameSize(analysisFrameWidth,analysisFrameHeight);
        calibration.setViewSize(analysisFrameWidth,analysisFrameHeight);
        LinearTrackingEngine.Snapshot s=tracker.update(result.detections(),timeMs,bmp.getWidth(),bmp.getHeight(),countLine.clone(),calibration);
        overlay.setTracks(tracker.allTracks());updateStats(s);
    }
    private void updateStats(LinearTrackingEngine.Snapshot s){runOnUiThread(()->{
        totalText.setText(String.valueOf(s.total));
        StringBuilder classSummary=new StringBuilder();int shown=0;for(java.util.Map.Entry<String,Integer> e:s.classes.entrySet()){if(shown++>0)classSummary.append(" • ");String key=e.getKey();classSummary.append(key.length()>18?key.substring(0,18):key).append(" ").append(e.getValue());if(shown>=3)break;}if(classSummary.length()==0)classSummary.append("No classified crossings");classText.setText(classSummary+"\nA→B "+s.directions.getOrDefault("A→B",0)+" • B→A "+s.directions.getOrDefault("B→A",0));
        speedText.setText(calibration.isReady()&&s.averageSpeed>0?String.format(Locale.US,"%.1f km/h",s.averageSpeed):"—");
        trackText.setText(s.averageSeenSeconds>0?String.format(Locale.US,"%.1f s",s.averageSeenSeconds):"—");
    });}

    private void startRecording(){if(livePaused){Toast.makeText(this,"Press RESET to return to the live camera before recording.",Toast.LENGTH_LONG).show();return;}if(videoCapture==null){Toast.makeText(this,"Camera is not ready yet.",Toast.LENGTH_SHORT).show();return;}if(recording!=null){Toast.makeText(this,"Recording is already running.",Toast.LENGTH_SHORT).show();return;}
        String stamp=new SimpleDateFormat("yyyyMMdd_HHmmss",Locale.US).format(new Date());ContentValues cv=new ContentValues();cv.put(MediaStore.MediaColumns.DISPLAY_NAME,"ROADCOUNT_LINEAR_"+stamp+".mp4");cv.put(MediaStore.MediaColumns.MIME_TYPE,"video/mp4");cv.put(MediaStore.MediaColumns.RELATIVE_PATH,"Movies/ROADCOUNT");
        MediaStoreOutputOptions out=new MediaStoreOutputOptions.Builder(getContentResolver(),MediaStore.Video.Media.EXTERNAL_CONTENT_URI).setContentValues(cv).build();
        recording=videoCapture.getOutput().prepareRecording(this,out).start(ContextCompat.getMainExecutor(this),event->{if(event instanceof VideoRecordEvent.Start){recordText.setText("● RECORDING");setStatus("Recording video • live AI analysis active");}else if(event instanceof VideoRecordEvent.Finalize){recording=null;recordText.setText("● READY");if(!((VideoRecordEvent.Finalize)event).hasError())setStatus("Video saved to Movies/ROADCOUNT");else setStatus("Recording error: "+((VideoRecordEvent.Finalize)event).getError());}});
    }
    private void stopRecording(){if(recording!=null){recording.stop();recording=null;recordText.setText("● SAVING");}else Toast.makeText(this,"No active recording.",Toast.LENGTH_SHORT).show();}

    private Bitmap toBitmap(ImageProxy proxy){Image img=proxy.getImage();if(img==null)return null;int w=img.getWidth(),h=img.getHeight();Image.Plane[] p=img.getPlanes();byte[] nv21=new byte[w*h*3/2];int pos=0;
        ByteBuffer y=p[0].getBuffer(),u=p[1].getBuffer(),v=p[2].getBuffer();int yr=p[0].getRowStride(),yp=p[0].getPixelStride();
        for(int row=0;row<h;row++)for(int col=0;col<w;col++)nv21[pos++]=y.get(row*yr+col*yp);
        int uvH=h/2,uvW=w/2,ur=p[1].getRowStride(),up=p[1].getPixelStride(),vr=p[2].getRowStride(),vp=p[2].getPixelStride();
        for(int row=0;row<uvH;row++)for(int col=0;col<uvW;col++){nv21[pos++]=v.get(row*vr+col*vp);nv21[pos++]=u.get(row*ur+col*up);}
        ByteArrayOutputStream os=new ByteArrayOutputStream();new YuvImage(nv21,ImageFormat.NV21,w,h,null).compressToJpeg(new Rect(0,0,w,h),78,os);byte[] bytes=os.toByteArray();Bitmap b=BitmapFactory.decodeByteArray(bytes,0,bytes.length);if(b==null)return null;
        int rotation=proxy.getImageInfo().getRotationDegrees();if(rotation!=0){Matrix m=new Matrix();m.postRotate(rotation);Bitmap r=Bitmap.createBitmap(b,0,0,b.getWidth(),b.getHeight(),m,true);b.recycle();b=r;}return b;
    }

    private void showTrackClassification(int trackId){
        LinearTrackingEngine.Track track=null;for(LinearTrackingEngine.Track t:tracker.allTracks())if(t.id==trackId){track=t;break;}
        if(track==null)return;
        final LinearTrackingEngine.Track selected=track;
        new AlertDialog.Builder(this).setTitle("Classify Track #"+trackId)
            .setMessage("AI suggestion: "+selected.detectorClass+"\nCurrent survey class: "+selected.vehicleClass+"\nLane: "+(selected.laneNumber>0?selected.laneNumber:"Unassigned")+"\nChoose the detailed Indian traffic class for this vehicle.")
            .setPositiveButton("Choose class",(d,w)->chooseDetailedClass(trackId))
            .setNegativeButton("Close",null).show();
    }

    private void chooseDetailedClass(int trackId){
        new AlertDialog.Builder(this).setTitle("Primary vehicle class (IRC-based)")
            .setItems(VehicleTaxonomy.CLASSES,(d,index)->chooseVehicleSubtype(trackId,index)).setNegativeButton("Cancel",null).show();
    }

    private void chooseVehicleSubtype(int trackId,int classIndex){
        String primary=VehicleTaxonomy.CLASSES[classIndex];String[] subs=VehicleTaxonomy.subtypes(classIndex);
        new AlertDialog.Builder(this).setTitle(primary+" — subtype")
            .setItems(subs,(d,subIndex)->chooseVehicleAttributes(trackId,primary,subs[subIndex]))
            .setNegativeButton("Cancel",null).show();
    }

    private void chooseVehicleAttributes(int trackId,String primary,String subtype){
        String[] attributes=VehicleTaxonomy.attributeChoices();boolean[] selected=new boolean[attributes.length];
        new AlertDialog.Builder(this).setTitle("Optional visual attributes (select all that apply)")
            .setMultiChoiceItems(attributes,selected,(dialog,which,isChecked)->selected[which]=isChecked)
            .setPositiveButton("Save attributes",(d,w)->{
                StringBuilder tags=new StringBuilder();for(int i=0;i<attributes.length;i++)if(selected[i]){if(tags.length()>0)tags.append("; ");tags.append(attributes[i]);}
                tracker.classifyTrack(trackId,primary,subtype,tags.length()==0?"EV/use unknown":tags.toString());
                overlay.setTracks(tracker.allTracks());updateStats(tracker.snapshot());
                setStatus("Track #"+trackId+" classified: "+primary+" / "+subtype);
            }).setNegativeButton("Skip",(d,w)->{
                tracker.classifyTrack(trackId,primary,subtype,"EV/use unknown");
                overlay.setTracks(tracker.allTracks());updateStats(tracker.snapshot());
                setStatus("Track #"+trackId+" classification saved");
            }).show();
    }

    private void showManualCountDialog(){
        new AlertDialog.Builder(this).setTitle("Manual classified count")
            .setMessage("Use this for vehicle types the generic detector does not recognise reliably, or for a reviewed correction.")
            .setPositiveButton("Select vehicle class",(d,w)->chooseManualClass())
            .setNegativeButton("Cancel",null).show();
    }
    private void chooseManualClass(){
        new AlertDialog.Builder(this).setTitle("Manual vehicle class")
            .setItems(VehicleTaxonomy.CLASSES,(d,index)->{
                String primary=VehicleTaxonomy.CLASSES[index];String[] subs=VehicleTaxonomy.subtypes(index);
                new AlertDialog.Builder(this).setTitle(primary+" — subtype").setItems(subs,(d2,sub)->{
                    String[] dirs={"A → B","B → A"};new AlertDialog.Builder(this).setTitle("Direction").setItems(dirs,(d3,dir)->{
                        String[] attrs=VehicleTaxonomy.attributeChoices();boolean[] selected=new boolean[attrs.length];new AlertDialog.Builder(this).setTitle("Optional visual attributes (select all that apply)")
                            .setMultiChoiceItems(attrs,selected,(dialog2,which,isChecked)->selected[which]=isChecked)
                            .setPositiveButton("Save count",(d4,w4)->{StringBuilder tags=new StringBuilder();for(int i=0;i<attrs.length;i++)if(selected[i]){if(tags.length()>0)tags.append("; ");tags.append(attrs[i]);}addManualRecord(primary,subs[sub],tags.length()==0?"EV/use unknown":tags.toString(),dirs[dir]);})
                            .setNegativeButton("Skip attributes",(d4,w4)->addManualRecord(primary,subs[sub],"EV/use unknown",dirs[dir])).show();
                    }).show();
                }).show();
            }).show();
    }
    private void addManualRecord(String primary,String subtype,String attributes,String direction){
        tracker.addManualCount(primary,subtype,attributes,direction,SystemClock.elapsedRealtime());
        updateStats(tracker.snapshot());setStatus("Manual classified count added: "+primary+" / "+subtype);
    }

    private void showClassCatalog(){
        ScrollView scroll=new ScrollView(this);TextView text=small("",0xFF14202C,14);StringBuilder b=new StringBuilder();
        for(int i=0;i<VehicleTaxonomy.CLASSES.length;i++){b.append(VehicleTaxonomy.CLASSES[i]).append("\n");for(String sub:VehicleTaxonomy.subtypes(i))b.append("   • ").append(sub).append("\n");b.append("\n");}
        b.append("\nAI LIMITATION: The bundled COCO model automatically proposes broad vehicle classes only (car, motorcycle, bus, truck, bicycle). The detailed Indian classes above are operator-confirmed until an Indian-specific classifier is trained and validated.");
        text.setText(b.toString());text.setPadding(dp(14),dp(12),dp(14),dp(12));scroll.addView(text);
        new AlertDialog.Builder(this).setTitle("Detailed vehicle classification catalogue").setView(scroll).setPositiveButton("Close",null).show();
    }

    private void showLaneSetupDialog(){
        LinearLayout form=new LinearLayout(this);form.setPadding(dp(18),dp(8),dp(18),dp(8));form.setOrientation(LinearLayout.VERTICAL);
        android.widget.EditText count=new android.widget.EditText(this),widths=new android.widget.EditText(this);
        count.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);count.setHint("Number of lanes (1–12)");count.setText(laneConfiguration.isConfigured()?String.valueOf(laneConfiguration.getLaneCount()):"3");
        StringBuilder defaultWidths=new StringBuilder();double[] current=laneConfiguration.getWidthsMetres();
        if(current.length>0){for(double v:current){if(defaultWidths.length()>0)defaultWidths.append(',');defaultWidths.append(String.format(Locale.US,"%.1f",v));}}
        else defaultWidths.append("3.5,3.5,3.5");
        widths.setInputType(android.text.InputType.TYPE_CLASS_TEXT);widths.setHint("Lane widths in metres, comma-separated");widths.setText(defaultWidths.toString());
        form.addView(count);form.addView(widths);
        String instructions="Set lane count and individual widths. Next, tap both ends of every longitudinal lane boundary, starting with the left-most outer edge and proceeding left-to-right in the camera image. For each boundary: tap the far/up-road end first, then the near/down-road end. A 3-lane road needs 4 boundaries (8 taps). Use the same fixed tripod view for the survey.";
        new AlertDialog.Builder(this).setTitle("Configure road lanes").setMessage(instructions).setView(form).setPositiveButton("Mark boundaries",(d,w)->{
            try{
                int n=Integer.parseInt(count.getText().toString().trim());if(n<1||n>12)throw new IllegalArgumentException("Lane count must be from 1 to 12.");
                String[] parts=widths.getText().toString().trim().split(",");if(parts.length!=n)throw new IllegalArgumentException("Enter exactly "+n+" lane widths, separated by commas.");
                double[] metres=new double[n];for(int i=0;i<n;i++){metres[i]=Double.parseDouble(parts[i].trim());if(metres[i]<=0.5||metres[i]>8)throw new IllegalArgumentException("Each lane width must be between 0.5 m and 8 m.");}
                overlay.beginLaneSetup(n,metres);setStatus("Lane setup started • tap far and near endpoints for each boundary");
            }catch(Exception ex){Toast.makeText(this,ex.getMessage(),Toast.LENGTH_LONG).show();}
        }).setNegativeButton("Cancel",null).show();
    }

    private void showCalibrationMenu(){new AlertDialog.Builder(this).setTitle("Speed calibration").setItems(new String[]{"Two-point known distance","Full road-plane calibration","Clear calibration"},(d,which)->{
        if(which==0){new AlertDialog.Builder(this).setTitle("Two-point calibration").setMessage("Tap two points on the road in the camera view, in the direction of travel. Then enter the real distance between them in metres.").setPositiveButton("Start",(x,y)->overlay.beginCalibration(2)).setNegativeButton("Cancel",null).show();}
        else if(which==1){new AlertDialog.Builder(this).setTitle("Road-plane calibration").setMessage("Tap four road-plane corners in order: near-left, near-right, far-right, far-left. Then enter the real width and length in metres.").setPositiveButton("Start",(x,y)->overlay.beginCalibration(4)).setNegativeButton("Cancel",null).show();}
        else {calibration.clear(this);overlay.clearCalibration();tracker.reset();overlay.setTracks(new ArrayList<>());updateStats(tracker.snapshot());setStatus("Speed calibration cleared");}
    }).show();}
    private void finishCalibration(float[][] points){
        if(points.length==2){final android.widget.EditText input=new android.widget.EditText(this);input.setInputType( android.text.InputType.TYPE_CLASS_NUMBER|android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL);input.setHint("Distance in metres");new AlertDialog.Builder(this).setTitle("Known distance").setView(input).setPositiveButton("Save",(d,w)->{try{calibration.setViewSize(analysisFrameWidth,analysisFrameHeight);calibration.setTwoPoint(points[0],points[1],Double.parseDouble(input.getText().toString()));calibration.save(this);tracker.resetActiveSpeedAnchors();overlay.setTracks(tracker.allTracks());updateStats(tracker.snapshot());setStatus("Two-point calibration saved • prior counts and trajectory tails retained");}catch(Exception e){Toast.makeText(this,e.getMessage(),Toast.LENGTH_LONG).show();}}).setNegativeButton("Cancel",null).show();}
        else {LinearLayout form=new LinearLayout(this);form.setPadding(dp(18),dp(8),dp(18),dp(8));form.setOrientation(LinearLayout.VERTICAL);android.widget.EditText width=new android.widget.EditText(this),length=new android.widget.EditText(this);width.setHint("Road width (metres)");length.setHint("Road length (metres)");width.setInputType(8194);length.setInputType(8194);form.addView(width);form.addView(length);new AlertDialog.Builder(this).setTitle("Road-plane dimensions").setView(form).setPositiveButton("Save",(d,w)->{try{calibration.setViewSize(analysisFrameWidth,analysisFrameHeight);calibration.setRoadPlane(points,Double.parseDouble(width.getText().toString()),Double.parseDouble(length.getText().toString()));calibration.save(this);tracker.resetActiveSpeedAnchors();overlay.setTracks(tracker.allTracks());updateStats(tracker.snapshot());setStatus("Road-plane homography saved • prior counts and trajectory tails retained");}catch(Exception e){Toast.makeText(this,e.getMessage(),Toast.LENGTH_LONG).show();}}).setNegativeButton("Cancel",null).show();}
    }

    private void analyseVideo(Uri uri){
        if(analysingVideo){Toast.makeText(this,"A video analysis is already running.",Toast.LENGTH_SHORT).show();return;}
        if(detector==null){Toast.makeText(this,"Vehicle model is not available.",Toast.LENGTH_LONG).show();return;}if(recording!=null)stopRecording();if(lastVideoFrame!=null){lastVideoFrame.recycle();lastVideoFrame=null;}analysingVideo=true;livePaused=true;tracker.reset();overlay.setTracks(new ArrayList<>());previewView.setVisibility(View.GONE);videoFrameView.setVisibility(View.VISIBLE);setStatus("Analysing recorded video…");
        videoExecutor.execute(()->{MediaMetadataRetriever r=new MediaMetadataRetriever();try{r.setDataSource(this,uri);String dur=r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION);long duration=dur==null?0:Long.parseLong(dur);long step=100;int processed=0;
            for(long t=0;t<duration;t+=step){Bitmap b=r.getFrameAtTime(t*1000,MediaMetadataRetriever.OPTION_CLOSEST);if(b==null)continue;MPImage mp=new BitmapImageBuilder(b).build();ObjectDetectorResult res; synchronized(detector){res=detector.detect(mp);}analysisFrameWidth=b.getWidth();analysisFrameHeight=b.getHeight();overlay.setSourceFrameSize(analysisFrameWidth,analysisFrameHeight);calibration.setViewSize(analysisFrameWidth,analysisFrameHeight);LinearTrackingEngine.Snapshot s=tracker.update(res.detections(),t,b.getWidth(),b.getHeight(),countLine.clone(),calibration);processed++;if(processed%5==0){Bitmap frameCopy=b.copy(Bitmap.Config.ARGB_8888,false);lastVideoFrame=frameCopy;runOnUiThread(()->{if(videoFrameView!=null)videoFrameView.setImageBitmap(frameCopy);if(overlay!=null){overlay.setSourceFrameSize(frameCopy.getWidth(),frameCopy.getHeight());overlay.setTracks(tracker.allTracks());}});}b.recycle();if(processed%25==0){int pct=(int)(100.0*t/Math.max(1,duration));setStatus("Analysing video… "+pct+"% • "+processed+" sampled frames");updateStats(s);}}
            LinearTrackingEngine.Snapshot s=tracker.snapshot();overlay.setTracks(tracker.allTracks());updateStats(s);final int totalProcessed=processed;runOnUiThread(()->new AlertDialog.Builder(this).setTitle("Linear video analysis complete").setMessage("Frames sampled: "+totalProcessed+"\nCounted crossings: "+s.total+"\nTracked objects: "+tracker.allTracks().size()+"\nAverage calibrated speed: "+(s.averageSpeed>0?String.format(Locale.US,"%.1f km/h",s.averageSpeed):"Not available")+"\nAverage visible track time: "+String.format(Locale.US,"%.1f s",s.averageSeenSeconds)+"\n\nExport the track and count report as CSV.").setPositiveButton("OK",null).show());setStatus("Video analysis complete");
        }catch(Exception e){setStatus("Video analysis failed: "+e.getMessage());}finally{try{r.release();}catch(Exception ignored){}analysingVideo=false;}});
    }

    private void showAnalytics(){
        AnalysisDashboard dashboard=new AnalysisDashboard(this,tracker.allTracks(),laneConfiguration,calibration.getMode().name());
        int maxHeight=(int)(getResources().getDisplayMetrics().heightPixels*0.78f);
        new AlertDialog.Builder(this).setTitle("ROADCOUNT • Integrated analysis")
            .setView(dashboard).setPositiveButton("Close",null).show();
    }

    private static final String[] CSV_COLUMNS=new String[]{
        "record_type","track_id","detector_class","vehicle_class","vehicle_subtype",
        "vehicle_attributes","direction","first_seen_ms","last_seen_ms","visible_duration_s",
        "estimated_speed_kmh","counted","manual_entry","interval_15min","count","point_index",
        "x_normalized","y_normalized","point_timestamp_ms","lane_number","counted_lane_number",
        "lane_width_m","average_speed_kmh","min_speed_kmh","max_speed_kmh","speed_sample_count",
        "speed_quality","speed_sample_timestamp_ms","speed_calibration_mode","crossing_speed_kmh",
        "speed_world_x_m","speed_world_y_m","speed_interval_s","speed_distance_m"
    };

    private String[] blankCsvRow(){String[] row=new String[CSV_COLUMNS.length];java.util.Arrays.fill(row,"");return row;}

    private void appendCsvLine(StringBuilder csv,String[] row){
        for(int i=0;i<row.length;i++){
            if(i>0)csv.append(',');
            String value=row[i]==null?"":row[i];
            csv.append('"').append(value.replace("\"","\"\"")).append('"');
        }
        csv.append('\n');
    }

    private void writeCsv(Uri uri){
        try(OutputStream out=getContentResolver().openOutputStream(uri)){
            if(out==null)throw new IllegalStateException("Unable to open CSV destination.");
            StringBuilder csv=new StringBuilder();appendCsvLine(csv,CSV_COLUMNS);
            for(LinearTrackingEngine.Track t:tracker.allTracks()){
                String[] row=blankCsvRow();
                row[0]="TRACK";row[1]=String.valueOf(t.id);row[2]=t.detectorClass;
                row[3]=t.vehicleClass;row[4]=t.vehicleSubtype;row[5]=t.vehicleAttributes;
                row[6]=t.direction;row[7]=String.valueOf(t.firstMs);row[8]=String.valueOf(t.lastMs);
                row[9]=String.format(Locale.US,"%.3f",Math.max(0,t.lastMs-t.firstMs)/1000.0);
                row[10]=Double.isFinite(t.speedKmh)?String.format(Locale.US,"%.2f",t.speedKmh):"";
                row[11]=String.valueOf(t.counted);row[12]=String.valueOf(t.manualEntry);
                row[19]=String.valueOf(t.laneNumber);row[20]=String.valueOf(t.countedLaneNumber);
                row[21]=Double.isFinite(t.laneWidthMetres)?String.format(Locale.US,"%.2f",t.laneWidthMetres):"";
                row[22]=Double.isFinite(t.speedAverageKmh)?String.format(Locale.US,"%.2f",t.speedAverageKmh):"";
                row[23]=Double.isFinite(t.speedMinKmh)?String.format(Locale.US,"%.2f",t.speedMinKmh):"";
                row[24]=Double.isFinite(t.speedMaxKmh)?String.format(Locale.US,"%.2f",t.speedMaxKmh):"";
                row[25]=String.valueOf(t.speedSampleCount);row[26]=t.speedQuality;
                row[28]=t.speedCalibrationMode;
                row[29]=Double.isFinite(t.crossingSpeedKmh)?String.format(Locale.US,"%.2f",t.crossingSpeedKmh):"";
                appendCsvLine(csv,row);

                if(!t.manualEntry){
                    for(int i=0;i<t.trail.size();i++){
                        float[] pt=t.trail.get(i);String[] point=blankCsvRow();
                        point[0]="POINT";point[1]=String.valueOf(t.id);point[3]=t.vehicleClass;
                        point[4]=t.vehicleSubtype;point[15]=String.valueOf(i);
                        point[16]=String.format(Locale.US,"%.6f",pt[0]);
                        point[17]=String.format(Locale.US,"%.6f",pt[1]);
                        point[18]=String.valueOf(t.trailTimes.get(i));appendCsvLine(csv,point);
                    }
                }
                for(LinearTrackingEngine.SpeedSample sample:t.speedSamples){
                    String[] speed=blankCsvRow();speed[0]="SPEED_SAMPLE";speed[1]=String.valueOf(t.id);
                    speed[3]=t.vehicleClass;speed[4]=t.vehicleSubtype;
                    speed[10]=String.format(Locale.US,"%.2f",sample.speedKmh);
                    speed[27]=String.valueOf(sample.timestampMs);speed[28]=t.speedCalibrationMode;
                    speed[30]=String.format(Locale.US,"%.3f",sample.worldXMetres);
                    speed[31]=String.format(Locale.US,"%.3f",sample.worldYMetres);
                    speed[32]=String.format(Locale.US,"%.4f",sample.intervalSeconds);
                    speed[33]=String.format(Locale.US,"%.3f",sample.distanceMetres);appendCsvLine(csv,speed);
                }
            }
            for(java.util.Map.Entry<Long,Integer> e:tracker.timeBins().entrySet()){
                String[] interval=blankCsvRow();interval[0]="INTERVAL";
                interval[13]=String.valueOf(e.getKey());interval[14]=String.valueOf(e.getValue());appendCsvLine(csv,interval);
            }
            out.write(csv.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
            Toast.makeText(this,"CSV exported • speed summaries, timestamped speed samples and trajectories included.",Toast.LENGTH_LONG).show();
        }catch(Exception e){Toast.makeText(this,"Export failed: "+e.getMessage(),Toast.LENGTH_LONG).show();}
    }
    @Override protected void onDestroy(){super.onDestroy();if(recording!=null){recording.stop();recording=null;}inferenceExecutor.shutdown();videoExecutor.shutdown();if(detector!=null)detector.close();}
}
