package research.spatial.polaroid;

import android.Manifest;
import static research.spatial.polaroid.PolaroidDesign.*;
import android.app.AlertDialog;
import android.content.*;
import android.content.pm.PackageManager;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.hardware.*;
import android.media.MediaActionSound;
import android.net.Uri;
import android.os.*;
import android.provider.MediaStore;
import android.util.Log;
import android.view.*;
import android.widget.*;

import androidx.activity.ComponentActivity;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.PickVisualMediaRequest;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.camera.core.CameraSelector;
import androidx.camera.core.ImageCapture;
import androidx.camera.core.ImageCaptureException;
import androidx.camera.core.Preview;
import androidx.camera.lifecycle.ProcessCameraProvider;
import androidx.camera.view.PreviewView;
import androidx.exifinterface.media.ExifInterface;

import research.spatial.sdk.ModelStore;
import research.spatial.sdk.SharpPipeline;
import research.spatial.sdk.SpatialScene;
import research.spatial.sdk.SpatialVideo;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

public final class MainActivity extends ComponentActivity implements SensorEventListener {
    private static final String TAG="SpatialPolaroid";

    private final ExecutorService work=Executors.newSingleThreadExecutor();
    private final MediaActionSound shutterSound=new MediaActionSound();
    private final List<String> measurements=new ArrayList<>();
    private final ActivityResultLauncher<String> cameraPermission=registerForActivityResult(
        new ActivityResultContracts.RequestPermission(),result->{
            if (this.preview==null) return;
            if (result) bindCamera(); else cameraUnavailable(true);
        });
    private final ActivityResultLauncher<PickVisualMediaRequest> picker=registerForActivityResult(
        new ActivityResultContracts.PickVisualMedia(),uri->{ if (uri!=null) withModel(()->begin(uri)); });
    private final ActivityResultLauncher<Uri> modelPicker=registerForActivityResult(
        new ActivityResultContracts.OpenDocumentTree(),uri->{ if (uri!=null) installSelected(uri); });
    private final ActivityResultLauncher<String> csvPicker=registerForActivityResult(
        new ActivityResultContracts.CreateDocument("text/csv"),uri->{ if (uri!=null) writeCsv(uri); });

    private final PolaroidDesign design=new PolaroidDesign(this);
    private FrameLayout stage, finder, paperCrop;
    private LinearLayout print;
    private TextView paperStatus,modelButton;
    private View[] phaseMarks;
    private ProgressBar shutterProgress;
    private final Handler uiTimer=new Handler(Looper.getMainLooper());
    private String generationPhase;
    private long generationStarted;
    private Uri currentPhoto,savedVideo;
    private File capturedOriginal;
    private ModelPanel modelPanel;
    private LinearLayout actions;
    private TextView status,timingText;
    private PreviewView preview,bindingPreview;
    private ImageCapture capture;
    private TextView flipCamera;
    private CameraSelector cameraSelector=CameraSelector.DEFAULT_BACK_CAMERA;
    private ProcessCameraProvider cameraProvider;
    private ModelStore models;
    private SharpPipeline pipeline;
    private PhotoCard card;
    private SpatialScene scene;
    private SensorManager sensors;
    private boolean gyroPrimed,busy,reducedMotion,timingVisible;
    private final float[] sensorMatrix=new float[9];
    private final float[] baselineMatrix=new float[9];
    private final float[] relativeMatrix=new float[9];
    private final float[] orientation=new float[3];
    private SharpPipeline.Timing timing;
    private long firstMs,firstFrameTime;
    private int fpsWindows;
    private float fpsSum;
    private boolean recorded;
    private int lastProgress=-1;
    private File debugFolder;
    private boolean debugCpu,debugExport;
    private float fixedView=Float.NaN;

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        models=new ModelStore(new File(getFilesDir(),"models"));
        sensors=getSystemService(SensorManager.class);
        reducedMotion=!android.animation.ValueAnimator.areAnimatorsEnabled();
        shutterSound.load(MediaActionSound.SHUTTER_CLICK);
        boolean benchmark=BuildConfig.DEBUG && getIntent().getBooleanExtra("benchmark",false);
        if (benchmark) {
            debugFolder=new File(getFilesDir(),"benchmark");
            setShowWhenLocked(true);
            setTurnScreenOn(true);
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        }
        buildUi();
        showCamera();
        if (benchmark) {
            debugCpu=getIntent().getBooleanExtra("cpu",false);
            debugExport=getIntent().getBooleanExtra("video",false);
            fixedView=getIntent().getFloatExtra("view",Float.NaN);
            status.setText("真机基准");
            if (accepted()) startBenchmark(); else license(this::startBenchmark);
        } else if (checkSelfPermission(Manifest.permission.CAMERA)!=PackageManager.PERMISSION_GRANTED) {
            cameraPermission.launch(Manifest.permission.CAMERA);
        }
    }

    private void buildUi() {
        Window window=getWindow();
        window.setStatusBarColor(SHELL);
        window.setNavigationBarColor(SHELL);
        LinearLayout layout=new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setBackgroundColor(SHELL);
        androidx.core.view.WindowCompat.setDecorFitsSystemWindows(window,false);
        androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(layout,(view,insets)->{
            var bars=insets.getInsets(androidx.core.view.WindowInsetsCompat.Type.systemBars()
                | androidx.core.view.WindowInsetsCompat.Type.displayCutout());
            view.setPadding(dp(20)+bars.left,dp(8)+bars.top,dp(20)+bars.right,dp(12)+bars.bottom);
            return insets;
        });
        LinearLayout header=new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.addView(design.title("空间拍立得",28),new LinearLayout.LayoutParams(0,-2,1));
        TextView wallButton=design.iconButton("相纸墙",Icon.WALL,true,this::showWall);
        modelButton=design.iconButton("空间模型",Icon.DOWNLOAD,true,()->{
            if (!busy) modelChoices(null);
        });
        header.addView(wallButton,new LinearLayout.LayoutParams(dp(48),dp(48)));
        LinearLayout.LayoutParams modelSize=new LinearLayout.LayoutParams(dp(48),dp(48));
        modelSize.setMarginStart(dp(8));
        header.addView(modelButton,modelSize);
        layout.addView(header);
        stage=new FrameLayout(this);
        stage.setClipChildren(false);
        LinearLayout.LayoutParams frame=new LinearLayout.LayoutParams(-1,0,1);
        frame.topMargin=dp(12);
        layout.addView(stage,frame);
        status=text("",15,MUTED);
        status.setGravity(Gravity.CENTER);
        status.setPadding(dp(7),dp(6),dp(7),dp(7));
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        layout.addView(status);
        timingText=text("",12,INK);
        timingText.setTypeface(android.graphics.Typeface.MONOSPACE);
        timingText.setVisibility(View.GONE);
        timingText.setOnClickListener(v->csvPicker.launch("spatial-timing.csv"));
        layout.addView(timingText);
        actions=new LinearLayout(this);
        actions.setGravity(Gravity.CENTER);
        layout.addView(actions,new LinearLayout.LayoutParams(-1,-2));
        setContentView(layout);
        layout.post(()->{
            var controller=androidx.core.view.WindowCompat.getInsetsController(window,layout);
            controller.setAppearanceLightStatusBars(true);
            controller.setAppearanceLightNavigationBars(true);
        });
    }

    private void showCamera() {
        clearPrint();
        timingText.setText("点此导出计时 CSV");
        stage.removeAllViews();
        finder=new FrameLayout(this);
        finder.setPadding(dp(12),dp(12),dp(12),dp(12));
        finder.setBackground(design.shape(INK,18,0));
        preview=new PreviewView(this);
        preview.setScaleType(PreviewView.ScaleType.FILL_CENTER);
        preview.setImplementationMode(PreviewView.ImplementationMode.COMPATIBLE);
        preview.setBackground(design.shape(0xff050505,6,0));
        preview.setClipToOutline(true);
        finder.addView(preview,new FrameLayout.LayoutParams(-1,-1));
        View slot=new View(this);
        slot.setBackground(design.shape(0xff0c0b09,2,0));
        FrameLayout.LayoutParams slotSize=new FrameLayout.LayoutParams(dp(180),dp(3),Gravity.BOTTOM|Gravity.CENTER_HORIZONTAL);
        slot.setTranslationY(dp(8));
        finder.addView(slot,slotSize);
        stage.addView(finder,new FrameLayout.LayoutParams(-1,-1,Gravity.CENTER));
        FrameLayout chamber=finder;
        chamber.post(()->{
            if (chamber!=finder || chamber.getParent()!=stage) return;
            int width=Math.max(1,stage.getWidth());
            chamber.setLayoutParams(new FrameLayout.LayoutParams(width,
                Math.max(1,Math.min(stage.getHeight()-dp(8),(width-dp(24))*4/3+dp(24))),Gravity.CENTER));
            var line=(FrameLayout.LayoutParams)slot.getLayoutParams();
            line.width=(int)(width*.74f);
            slot.setLayoutParams(line);
        });
        setStatus(models.installed()==null ? "拍摄前先安装空间模型" : "对准主体，按下快门");
        updateModelIcon();
        cameraControls();
        if (debugFolder==null) {
            if (checkSelfPermission(Manifest.permission.CAMERA)==PackageManager.PERMISSION_GRANTED) bindCamera();
            else cameraUnavailable(true);
        }
    }

    private void cameraControls() {
        buttons();
        TextView album=design.iconButton("相册",Icon.ALBUM,false,this::openAlbum);
        album.setContentDescription("从相册选照片");
        actions.addView(album,new LinearLayout.LayoutParams(0,-2,1));

        FrameLayout trigger=new FrameLayout(this);
        View ring=new View(this);
        GradientDrawable outline=design.shape(SHELL,40,0);
        outline.setStroke(dp(2),INK);
        ring.setBackground(outline);
        trigger.addView(ring,new FrameLayout.LayoutParams(dp(76),dp(76),Gravity.CENTER));
        Button shutter=new Button(this);
        shutter.setContentDescription(models.installed()==null ? "设置空间模型" : "快门");
        shutter.setStateListAnimator(null);
        shutter.setBackground(design.ripple(SHUTTER,32,0));
        shutter.setOnClickListener(v->withModel(this::takePhoto));
        if (!reducedMotion) shutter.setOnTouchListener((view,event)->{
            float scale=event.getActionMasked()==MotionEvent.ACTION_DOWN ? .94f : 1;
            if (event.getActionMasked()!=MotionEvent.ACTION_MOVE)
                trigger.animate().scaleX(scale).scaleY(scale).setDuration(120).start();
            return false;
        });
        trigger.addView(shutter,new FrameLayout.LayoutParams(dp(62),dp(62),Gravity.CENTER));
        shutterProgress=new ProgressBar(this);
        shutterProgress.setIndeterminateTintList(android.content.res.ColorStateList.valueOf(PAPER));
        shutterProgress.setVisibility(View.GONE);
        trigger.addView(shutterProgress,new FrameLayout.LayoutParams(dp(23),dp(23),Gravity.CENTER));
        actions.addView(trigger,new LinearLayout.LayoutParams(dp(76),dp(76)));

        flipCamera=design.iconButton("翻转",Icon.FLIP,false,this::switchCamera);
        flipCamera.setContentDescription("切换到前置摄像头");
        flipCamera.setEnabled(false);
        flipCamera.setAlpha(.45f);
        actions.addView(flipCamera,new LinearLayout.LayoutParams(0,-2,1));
    }

    private void updateModelIcon() {
        boolean installed=models.installed()!=null;
        modelButton.setCompoundDrawables(null,design.icon(installed ? Icon.CHECK : Icon.DOWNLOAD,
            installed ? SUCCESS : INK),null,null);
    }

    private void cameraUnavailable(boolean denied) {
        if (finder==null || preview==null) return;
        if (finder.getChildCount()>2) return;
        LinearLayout explanation=new LinearLayout(this);
        explanation.setOrientation(LinearLayout.VERTICAL);
        explanation.setGravity(Gravity.CENTER);
        explanation.setPadding(dp(12),dp(8),dp(12),dp(8));
        TextView copy=text(denied ? "需要相机权限才能取景。\n也可以从相册选一张照片。" : "当前设备没有可用的相机。", 15,PAPER);
        copy.setGravity(Gravity.CENTER);
        explanation.addView(copy);
        if (denied) {
            Button settings=design.pill("打开设置",false,()->startActivity(new Intent(
                android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.parse("package:"+getPackageName()))));
            LinearLayout.LayoutParams size=new LinearLayout.LayoutParams(-2,-2);
            size.topMargin=dp(12);
            explanation.addView(settings,size);
        }
        finder.addView(explanation,new FrameLayout.LayoutParams(-1,-2,Gravity.CENTER));
    }

    private void openAlbum() {
        if (busy) return;
        picker.launch(new PickVisualMediaRequest.Builder()
            .setMediaType(ActivityResultContracts.PickVisualMedia.ImageOnly.INSTANCE).build());
    }

    private void bindCamera() {
        PreviewView target=preview;
        if (target==null || target==bindingPreview) return;
        bindingPreview=target;
        if (finder!=null && finder.getChildCount()>2) finder.removeViewAt(2);
        try {
            var ready=ProcessCameraProvider.getInstance(this);
            ready.addListener(()->{
                if (bindingPreview==target) bindingPreview=null;
                if (target!=preview || !target.isAttachedToWindow() || isDestroyed()) return;
                try {
                    cameraProvider=ready.get();
                    CameraSelector selector=cameraProvider.hasCamera(cameraSelector) ? cameraSelector : oppositeCamera();
                    attachCamera(selector);
                } catch (Exception error) { cameraUnavailable(false); fail("相机启动失败",error); }
            },getMainExecutor());
        } catch (Exception error) { bindingPreview=null; fail("相机启动失败",error); }
    }

    private CameraSelector oppositeCamera() {
        return cameraSelector==CameraSelector.DEFAULT_BACK_CAMERA
            ? CameraSelector.DEFAULT_FRONT_CAMERA : CameraSelector.DEFAULT_BACK_CAMERA;
    }

    private void attachCamera(CameraSelector selector) throws Exception {
        capture=null;
        cameraProvider.unbindAll();
        Preview feed=new Preview.Builder().build();
        feed.setSurfaceProvider(preview.getSurfaceProvider());
        ImageCapture shot=new ImageCapture.Builder().setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY).build();
        cameraProvider.bindToLifecycle(this,selector,feed,shot);
        capture=shot;
        cameraSelector=selector;
        flipCamera.setEnabled(cameraProvider.hasCamera(oppositeCamera()));
        flipCamera.setAlpha(flipCamera.isEnabled()?1:.45f);
        flipCamera.setContentDescription(selector==CameraSelector.DEFAULT_FRONT_CAMERA
            ? "切换到后置摄像头" : "切换到前置摄像头");
    }

    private void switchCamera() {
        if (busy || capture==null || cameraProvider==null) return;
        CameraSelector previous=cameraSelector;
        try {
            attachCamera(oppositeCamera());
        } catch (Exception error) {
            try { attachCamera(previous); }
            catch (Exception restoreError) {
                flipCamera.setEnabled(false);
                error.addSuppressed(restoreError);
            }
            fail("无法切换摄像头",error);
        }
    }

    private boolean accepted() { return getPreferences(0).getBoolean(ModelStore.REVISION,false); }

    private void license(Runnable next) {
        new AlertDialog.Builder(this).setTitle("SHARP 模型许可")
            .setMessage("本权重是 SHARP 的修改版，仅限非商业学术研究。SpatialPolaroid 免费，与 Apple 无关联。")
            .setNegativeButton("取消",null)
            .setNeutralButton("查看完整许可",(d,w)->startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse(ModelStore.LICENSE_URL))))
            .setPositiveButton("同意并继续",(d,w)->{
                getPreferences(0).edit().putBoolean(ModelStore.REVISION,true).apply();
                next.run();
            }).show();
    }

    private void withModel(Runnable next) {
        if (busy) return;
        if (accepted() && models.installed()!=null) next.run();
        else modelChoices(next);
    }

    private Runnable afterInstall;

    private void modelChoices(Runnable next) {
        afterInstall=next;
        List<ModelPanel.Source> sources=new ArrayList<>();
        if (!BuildConfig.HUGGING_FACE_BASE.trim().isEmpty())
            sources.add(new ModelPanel.Source("Hugging Face",BuildConfig.HUGGING_FACE_BASE,true));
        if (!BuildConfig.MODELSCOPE_BASE.trim().isEmpty())
            sources.add(new ModelPanel.Source("ModelScope",BuildConfig.MODELSCOPE_BASE,false));
        modelPanel=new ModelPanel(this,design,sources,accepted(),models.installed()!=null,new ModelPanel.Actions() {
            @Override public void accept() {
                getPreferences(0).edit().putBoolean(ModelStore.REVISION,true).apply();
            }
            @Override public void useInstalled() {
                modelPanel.dismiss();
                if (next!=null) next.run();
            }
            @Override public void local() { modelPicker.launch(null); }
            @Override public void download(ModelPanel.Source selected,String hfToken,String msToken) {
                List<ModelPanel.Source> attempts=selected==null ? sources : List.of(selected);
                install(()->{
                    IOException errors=new IOException("可尝试切换下载来源，或从本地安装。");
                    for (ModelPanel.Source source:attempts) {
                        lastProgress=-1;
                        runOnUiThread(()->modelMessage("正在连接 "+source.name(),true,-1,false));
                        String token=source.name().equals("Hugging Face") ? hfToken : msToken;
                        try {
                            models.downloadFrom(accepted(),new ModelStore.Mirror(source.base(),token),
                                (bytes,total)->progress(source.name(),bytes,total));
                            return;
                        } catch (IOException failure) {
                            errors.addSuppressed(failure);
                            if (attempts.size()==1) throw new IOException(source.name()+" · "+failure.getMessage(),failure);
                        }
                    }
                    throw errors;
                },next);
            }
        });
        modelPanel.show();
    }

    private void installSelected(Uri tree) {
        install(()->models.install(accepted(),name->document(tree,name),
            (bytes,total)->progress("本地权重",bytes,total)),afterInstall);
    }

    private InputStream document(Uri tree,String name) throws IOException {
        var resolver=getContentResolver();
        String id=android.provider.DocumentsContract.getTreeDocumentId(tree);
        Uri children=android.provider.DocumentsContract.buildChildDocumentsUriUsingTree(tree,id);
        try (var cursor=resolver.query(children,new String[]{"document_id","_display_name"},null,null,null)) {
            while (cursor!=null && cursor.moveToNext()) if (name.equals(cursor.getString(1))) {
                Uri file=android.provider.DocumentsContract.buildDocumentUriUsingTree(tree,cursor.getString(0));
                InputStream input=resolver.openInputStream(file);
                if (input!=null) return input;
            }
        }
        throw new FileNotFoundException(name);
    }

    private interface Task { void run() throws Exception; }

    private void install(Task task,Runnable next) {
        if (busy) return;
        busy=true; lastProgress=-1;
        modelMessage("正在准备空间模型",true,-1,false);
        work.execute(()->{
            try {
                task.run();
                runOnUiThread(()->{
                    if (isDestroyed()) return;
                    busy=false;
                    updateModelIcon();
                    if (modelPanel!=null) { modelPanel.dismiss(); modelPanel=null; }
                    setStatus("模型已安装");
                    if (next!=null) next.run();
                });
            } catch (Exception error) {
                Log.e(TAG,"模型安装失败",error);
                runOnUiThread(()->{
                    if (isDestroyed()) return;
                    busy=false;
                    modelMessage(error.getMessage()==null ? "模型安装失败" : error.getMessage(),false,-1,true);
                });
            }
        });
    }

    private void modelMessage(String label,boolean active,int percent,boolean error) {
        if (modelPanel!=null) modelPanel.message(label,active,percent,error);
        if (shutterProgress!=null) shutterProgress.setVisibility(active ? View.VISIBLE : View.GONE);
        if (error) setError(label); else setStatus(label);
    }

    private void progress(long size,long total) { progress("本地权重",size,total); }

    private void progress(String source,long size,long total) {
        int percent=(int)(100*size/total);
        if (percent==lastProgress) return;
        lastProgress=percent;
        String label=percent>=100 ? "正在校验 SHA-256"
            : String.format(Locale.ROOT,"正在从 %s 下载 · %d%% · %d / %d MB",source,percent,size/1_000_000,total/1_000_000);
        runOnUiThread(()->{ if (!isDestroyed()) modelMessage(label,true,percent,false); });
    }

    private void takePhoto() {
        if (checkSelfPermission(Manifest.permission.CAMERA)!=PackageManager.PERMISSION_GRANTED) {
            cameraPermission.launch(Manifest.permission.CAMERA);
            return;
        }
        if (capture==null) { status.setText("正在启动相机"); return; }
        busy=true;
        if (shutterProgress!=null) shutterProgress.setVisibility(View.VISIBLE);
        try {
            File photo=File.createTempFile("capture-",".jpg",getCacheDir());
            shutterSound.play(MediaActionSound.SHUTTER_CLICK);
            ImageCapture.Metadata metadata=new ImageCapture.Metadata();
            metadata.setReversedHorizontal(cameraSelector==CameraSelector.DEFAULT_FRONT_CAMERA);
            capture.takePicture(new ImageCapture.OutputFileOptions.Builder(photo).setMetadata(metadata).build(),getMainExecutor(),
                new ImageCapture.OnImageSavedCallback() {
                    @Override public void onImageSaved(ImageCapture.OutputFileResults result) {
                        if (isDestroyed()) { photo.delete(); return; }
                        busy=false;
                        begin(Uri.fromFile(photo),photo);
                    }
                    @Override public void onError(ImageCaptureException error) {
                        photo.delete(); fail("拍摄失败",error);
                    }
                });
        } catch (IOException error) { fail("拍摄失败",error); }
    }

    private void begin(Uri photo) { begin(photo,null); }

    private void begin(Uri uri,File original) {
        if (busy) return;
        busy=true;
        if (capturedOriginal!=null && !capturedOriginal.equals(original)) capturedOriginal.delete();
        capturedOriginal=original;
        currentPhoto=uri;
        savedVideo=null;
        card=null;
        scene=null;
        timing=null;
        preview=null;
        if (shutterProgress!=null) shutterProgress.setVisibility(View.GONE);
        generationStarted=SystemClock.elapsedRealtime();
        generationPhase="相纸正在显影";
        setStatus(generationPhase);
        buttons();
        resultControls();
        if (cameraProvider!=null) cameraProvider.unbindAll();
        capture=null;
        work.execute(()->{
            try {
                Bitmap image=decode(uri);
                float focal=focal(uri);
                runOnUiThread(()->showPaper(image));
                if (pipeline==null) pipeline=new SharpPipeline(models.installed(),getCacheDir(),!debugCpu);
                SharpPipeline.Result result=pipeline.generate(image,focal,phase->runOnUiThread(()->{
                    if (isDestroyed()) return;
                    generationPhase=switch (phase) {
                        case LOADING -> "载入空间模型";
                        case INFERENCE -> "生成空间结构";
                        case BAKING -> "烘焙 16 个深度层";
                    };
                    if (phaseMarks!=null) {
                        for (int i=0;i<phaseMarks.length;i++)
                            phaseMarks[i].setBackground(design.shape(i<=phase.ordinal()?SHUTTER:LINE,2,0));
                    }
                    refreshGeneration();
                }));
                runOnUiThread(()->display(result.scene(),result.timing()));
                if (debugFolder==null) {
                    try { cache(image,result.scene()); }
                    catch (IOException error) { Log.w(TAG,"Scene cache unavailable",error); }
                }
            } catch (Exception | OutOfMemoryError error) {
                fail("显影失败",error);
            }
        });
    }

    private Bitmap decode(Uri uri) throws IOException {
        ImageDecoder.Source source="file".equals(uri.getScheme())
            ? ImageDecoder.createSource(new File(java.util.Objects.requireNonNull(uri.getPath())))
            : ImageDecoder.createSource(getContentResolver(),uri);
        return ImageDecoder.decodeBitmap(source,(decoder,info,src)->{
            decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
            decoder.setTargetColorSpace(ColorSpace.get(ColorSpace.Named.SRGB));
            int w=info.getSize().getWidth(),h=info.getSize().getHeight();
            float scale=Math.min(1,2048f/Math.max(w,h));
            decoder.setTargetSize(Math.max(1,Math.round(w*scale)),Math.max(1,Math.round(h*scale)));
        });
    }

    private float focal(Uri uri) {
        try (InputStream input=getContentResolver().openInputStream(uri)) {
            if (input!=null) {
                int focal=new ExifInterface(input).getAttributeInt(ExifInterface.TAG_FOCAL_LENGTH_IN_35MM_FILM,30);
                if (focal>0) return focal;
            }
        } catch (IOException ignored) {}
        return 30;
    }

    private void clearPrint() {
        uiTimer.removeCallbacks(generationClock);
        if (capturedOriginal!=null) capturedOriginal.delete();
        capturedOriginal=null;
        currentPhoto=null;
        generationPhase=null;
        savedVideo=null;
        print=null;
        paperStatus=null;
        phaseMarks=null;
        paperCrop=null;
        card=null;
        scene=null;
        timing=null;
    }

    private void showPaper(Bitmap image) {
        if (isDestroyed()) return;
        createPaper((float)image.getWidth()/image.getHeight());
        ImageView photo=new ImageView(this);
        photo.setImageBitmap(image);
        photo.setScaleType(ImageView.ScaleType.FIT_CENTER);
        photo.setAlpha(.55f);
        ColorMatrix saturation=new ColorMatrix();
        saturation.setSaturation(.4f);
        photo.setColorFilter(new ColorMatrixColorFilter(saturation));
        paperCrop.addView(photo,new FrameLayout.LayoutParams(-1,-1));
        if (!reducedMotion) {
            paperCrop.addView(new PaperSweep(this),new FrameLayout.LayoutParams(-1,-1));
            print.setTranslationY(dp(96));
            print.setAlpha(.55f);
            print.animate().translationY(0).alpha(1)
                .setInterpolator(new android.view.animation.OvershootInterpolator(.78f)).setDuration(480).start();
        }
        setStatus("");
        generationClock.run();
    }

    private void createPaper(float aspect) {
        stage.removeAllViews();
        stage.setBackground(null);
        print=new LinearLayout(this);
        print.setOrientation(LinearLayout.VERTICAL);
        print.setPadding(dp(12),dp(12),dp(12),dp(8));
        print.setBackground(design.shape(PAPER,14,0));
        print.setElevation(dp(9));
        paperCrop=new FrameLayout(this);
        print.addView(paperCrop,new LinearLayout.LayoutParams(-1,0,1));
        LinearLayout marks=new LinearLayout(this);
        marks.setPadding(0,dp(8),0,0);
        phaseMarks=new View[3];
        for (int i=0;i<phaseMarks.length;i++) {
            View mark=new View(this);
            mark.setBackground(design.shape(LINE,2,0));
            LinearLayout.LayoutParams width=new LinearLayout.LayoutParams(dp(15),dp(3));
            width.setMarginEnd(dp(5));
            marks.addView(mark,width);
            phaseMarks[i]=mark;
        }
        print.addView(marks);
        paperStatus=text("",15,MUTED);
        paperStatus.setTypeface(Typeface.create("serif",Typeface.NORMAL));
        paperStatus.setPadding(0,dp(4),0,0);
        paperStatus.setMinHeight(dp(26));
        paperStatus.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        print.addView(paperStatus,new LinearLayout.LayoutParams(-1,-2));
        stage.addView(print,paperSize(aspect));
    }

    private FrameLayout.LayoutParams paperSize(float aspect) {
        int frameWidth=dp(24),frameHeight=dp(64);
        int width=Math.min(Math.max(1,stage.getWidth()-frameWidth),Math.max(1,Math.round((stage.getHeight()-frameHeight)*aspect)));
        int height=Math.max(1,Math.round(width/aspect));
        return new FrameLayout.LayoutParams(width+frameWidth,height+frameHeight,Gravity.CENTER);
    }

    private final Runnable generationClock=new Runnable() {
        @Override public void run() {
            if (generationPhase==null || isDestroyed()) return;
            refreshGeneration();
            uiTimer.postDelayed(this,1000);
        }
    };

    private void refreshGeneration() {
        if (generationPhase==null) return;
        String label=generationPhase+" · "+((SystemClock.elapsedRealtime()-generationStarted)/1000)+" 秒";
        if (paperStatus!=null) paperStatus.setText(label);
        else setStatus(label);
    }

    private void display(SpatialScene result,SharpPipeline.Timing stats) {
        if (isDestroyed()) return;
        if (stage.getWidth()==0) { stage.post(()->display(result,stats)); return; }
        generationPhase=null;
        uiTimer.removeCallbacks(generationClock);
        scene=result; timing=stats; recorded=false; firstMs=0; fpsWindows=0; fpsSum=0;
        gyroPrimed=false;
        if (print==null || print.getParent()!=stage) createPaper(result.aspect());
        else print.setLayoutParams(paperSize(result.aspect()));
        for (View mark:phaseMarks) mark.setVisibility(View.GONE);
        FrameLayout crop=paperCrop;
        LinearLayout sheet=print;
        View still=crop.getChildCount()>0?crop.getChildAt(0):null;
        for (int i=crop.getChildCount()-1;i>=1;i--) crop.removeViewAt(i);
        if (still!=null) {
            still.setAlpha(1);
            if (still instanceof ImageView image) image.clearColorFilter();
        }
        paperStatus.setText("正在展示空间视角");
        card=new PhotoCard(this,result,reducedMotion || stats==null,fixedView,new PhotoCard.Callbacks() {
            @Override public void firstFrame(long time) {
                if (scene!=result) return;
                firstFrameTime=time;
                if (still!=null) {
                    if (reducedMotion) crop.removeView(still);
                    else still.animate().alpha(0).setDuration(450).withEndAction(()->crop.removeView(still)).start();
                }
                if (stats!=null) {
                    firstMs=time-stats.started();
                    Log.i(TAG,"FIRST_FRAME "+stats.backend()+" load="+stats.loadMs()+" ort="+stats.inferenceMs()
                        +" bake="+stats.bakeMs()+" first="+firstMs+" peak_kib="+SharpPipeline.peakRssKiB());
                }
                if (reducedMotion || stats==null) paperStatus.setText("倾斜手机或拖动相纸");
                busy=false;
                resultControls();
            }
            @Override public void unlocked() {
                if (scene!=result) return;
                gyroPrimed=false;
                paperStatus.setText("倾斜手机或拖动相纸");
                Log.i(TAG,"INTERACTION_UNLOCK ms="+(SystemClock.elapsedRealtime()-firstFrameTime));
            }
            @Override public void fps(float value) {
                if (scene!=result || stats==null) return;
                if (fpsWindows<4) { fpsWindows++; fpsSum+=value; }
                updateTiming();
                if (fpsWindows==4 && !recorded) {
                    recordTiming();
                    if (debugExport) export();
                }
            }
            @Override public void error(RuntimeException error) {
                if (scene!=result) return;
                scene=null;
                if (sheet==print) paperStatus.setText("空间画面显示失败");
                fail("显示失败",error);
            }
        });
        crop.addView(card,0,new FrameLayout.LayoutParams(-1,-1));
        setStatus("");
    }

    private void resultControls() {
        buttons();
        Button back=action(capturedOriginal==null ? "返回取景" : "重拍",false,()->{
            recordTiming(); showCamera();
        });
        if (savedVideo!=null) {
            action("分享",true,this::shareVideo);
        } else if (scene!=null) {
            action(busy ? "正在保存…" : capturedOriginal==null ? "保存短片" : "保存原图和短片",true,this::export);
        } else if (currentPhoto!=null) {
            action(busy ? "正在显影…" : "重新生成",true,()->begin(currentPhoto,capturedOriginal));
        }
        if (busy) {
            for (int i=0;i<actions.getChildCount();i++) {
                actions.getChildAt(i).setEnabled(false);
                actions.getChildAt(i).setAlpha(.45f);
            }
        }
        if (debugFolder!=null && !busy && scene!=null && savedVideo==null) {
            back.setText("重复基准");
            back.setOnClickListener(v->{ recordTiming(); startBenchmark(); });
        }
    }

    private void shareVideo() {
        if (savedVideo==null) return;
        Intent send=new Intent(Intent.ACTION_SEND).setType("video/mp4")
            .putExtra(Intent.EXTRA_STREAM,savedVideo).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        startActivity(Intent.createChooser(send,"分享短片"));
    }

    private void updateTiming() {
        if (timing==null) return;
        timingText.setText(String.format(Locale.ROOT,
            "%s\n加载 %d ms   推理 %d ms\n烘焙 %d ms   首帧 %d ms\n%.1f fps   峰值 RSS %.0f MiB\n点此导出计时 CSV",
            timing.backend(),timing.loadMs(),timing.inferenceMs(),timing.bakeMs(),firstMs,
            fpsWindows==0?0:fpsSum/fpsWindows,SharpPipeline.peakRssKiB()/1024f));
    }

    private void recordTiming() {
        if (timing==null || recorded || firstMs==0) return;
        recorded=true;
        String row=String.format(Locale.ROOT,"%d,%s,%d,%d,%d,%d,%d,%s,%d",
            System.currentTimeMillis(),timing.backend(),timing.loadMs(),timing.inferenceMs(),timing.bakeMs(),
            firstMs,fpsWindows,fpsWindows==0?"":String.format(Locale.ROOT,"%.2f",fpsSum/fpsWindows),
            SharpPipeline.peakRssKiB());
        measurements.add(row);
        Log.i(TAG,"TIMING "+row);
        if (debugFolder!=null) {
            try { Files.write(new File(debugFolder,"timing.csv").toPath(),csv().getBytes(StandardCharsets.UTF_8)); }
            catch (IOException error) { Log.e(TAG,"CSV write failed",error); }
        }
    }

    private String csv() {
        return "timestamp_ms,backend,load_ms,inference_ms,bake_ms,first_frame_ms,fps_windows,fps,peak_process_rss_kib\n"
            +String.join("\n",measurements)+"\n";
    }

    private void writeCsv(Uri target) {
        recordTiming();
        try (OutputStream output=getContentResolver().openOutputStream(target)) {
            if (output==null) throw new IOException("CSV destination unavailable");
            output.write(csv().getBytes(StandardCharsets.UTF_8));
            status.setText("已导出计时 CSV");
        } catch (IOException error) { fail("CSV 导出失败",error); }
    }

    @Override public boolean dispatchTouchEvent(MotionEvent event) {
        if (event.getActionMasked()==MotionEvent.ACTION_POINTER_DOWN && event.getPointerCount()==3) {
            timingVisible=!timingVisible;
            timingText.setVisibility(timingVisible?View.VISIBLE:View.GONE);
            updateTiming();
            return true;
        }
        return super.dispatchTouchEvent(event);
    }

    private void export() {
        if (busy || scene==null || savedVideo!=null) return;
        SpatialScene selected=scene;
        File source=capturedOriginal;
        Uri photo=currentPhoto;
        busy=true;
        setStatus("正在保存…");
        resultControls();
        work.execute(()->{
            File temp=null;
            Uri savedOriginal=null;
            try {
                temp=File.createTempFile("orbit-",".mp4",getCacheDir());
                Bitmap texture = photo == null ? null : decode(photo);
                try {
                    if (debugExport) SpatialVideo.exportStressOrbit(selected,texture,temp);
                    else SpatialVideo.export(selected,texture,temp);
                } finally {
                    if (texture != null) texture.recycle();
                }
                String name="SP-"+System.currentTimeMillis();
                if (debugExport) Files.copy(temp.toPath(),new File(debugFolder,"orbit.mp4").toPath(),
                    java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                if (source!=null) savedOriginal=saveMedia(source,"image/jpeg",false,name+".jpg");
                Uri saved=saveMedia(temp,"video/mp4",true,name+".mp4");
                Log.i(TAG,"SAVED_VIDEO "+saved);
                runOnUiThread(()->{
                    if (isDestroyed()) return;
                    busy=false;
                    savedVideo=saved;
                    setStatus("已存入相册");
                    status.setTextColor(SUCCESS);
                    resultControls();
                });
            } catch (Exception error) {
                if (savedOriginal!=null) getContentResolver().delete(savedOriginal,null,null);
                fail("短片保存失败",error);
            } finally { if (temp!=null) temp.delete(); }
        });
    }

    private Uri saveMedia(File file,String mime,boolean video,String name) throws IOException {
        ContentValues values=new ContentValues();
        values.put(MediaStore.MediaColumns.DISPLAY_NAME,name);
        values.put(MediaStore.MediaColumns.MIME_TYPE,mime);
        values.put(MediaStore.MediaColumns.RELATIVE_PATH,(video?"Movies":"Pictures")+"/SpatialPolaroid");
        values.put(MediaStore.MediaColumns.IS_PENDING,1);
        ContentResolver resolver=getContentResolver();
        Uri target=resolver.insert(video?MediaStore.Video.Media.EXTERNAL_CONTENT_URI:
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI,values);
        if (target==null) throw new IOException("MediaStore could not create "+name);
        try {
            try (OutputStream output=resolver.openOutputStream(target)) {
                if (output==null) throw new IOException("MediaStore destination unavailable");
                Files.copy(file.toPath(),output);
            }
            values.clear(); values.put(MediaStore.MediaColumns.IS_PENDING,0);
            if (resolver.update(target,values,null,null)!=1) throw new IOException("MediaStore could not publish "+name);
            return target;
        } catch (IOException | RuntimeException error) {
            resolver.delete(target,null,null); throw error;
        }
    }

    private File wall() { return new File(getFilesDir(),"paper-wall-v1"); }

    private void cache(Bitmap image,SpatialScene value) throws IOException {
        Files.createDirectories(wall().toPath());
        String id=Long.toString(System.currentTimeMillis());
        File temp=File.createTempFile("scene-",".tmp",wall());
        File thumb=new File(wall(),id+".jpg");
        boolean committed=false;
        try {
            try (OutputStream output=new GZIPOutputStream(new FileOutputStream(temp))) { value.write(output); }
            float factor=Math.min(1,240f/Math.max(image.getWidth(),image.getHeight()));
            Bitmap tiny=Bitmap.createScaledBitmap(image,Math.max(1,Math.round(image.getWidth()*factor)),
                Math.max(1,Math.round(image.getHeight()*factor)),true);
            try (OutputStream output=new FileOutputStream(thumb)) {
                if (!tiny.compress(Bitmap.CompressFormat.JPEG,85,output)) throw new IOException("Thumbnail write failed");
            } finally { if (tiny!=image) tiny.recycle(); }
            Files.move(temp.toPath(),new File(wall(),id+".scene").toPath(),java.nio.file.StandardCopyOption.ATOMIC_MOVE);
            committed=true;
            File[] items=entries();
            for (int i=6;i<items.length;i++) {
                Files.deleteIfExists(thumbnail(items[i]).toPath());
                Files.deleteIfExists(items[i].toPath());
            }
        } finally {
            Files.deleteIfExists(temp.toPath());
            if (!committed) Files.deleteIfExists(thumb.toPath());
        }
    }

    private File[] entries() {
        File[] entries=wall().listFiles((dir,name)->name.endsWith(".scene"));
        if (entries==null) return new File[0];
        Arrays.sort(entries,Comparator.comparing(File::getName).reversed());
        return entries;
    }

    private File thumbnail(File item) {
        return new File(wall(),item.getName().replace(".scene",".jpg"));
    }

    private void showWall() {
        if (busy) return;
        if (cameraProvider!=null) cameraProvider.unbindAll();
        capture=null; preview=null; clearPrint();
        stage.removeAllViews();
        stage.setBackground(design.shape(PAPER,14,LINE));
        ScrollView scroll=new ScrollView(this);
        LinearLayout gallery=new LinearLayout(this);
        gallery.setPadding(dp(10),dp(10),dp(10),dp(10));
        gallery.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(gallery);
        for (File item:entries()) {
            ImageButton image=new ImageButton(this);
            image.setImageBitmap(BitmapFactory.decodeFile(thumbnail(item).getPath()));
            image.setScaleType(ImageView.ScaleType.FIT_CENTER);
            image.setBackgroundColor(PAPER);
            image.setContentDescription("查看 "+new java.text.SimpleDateFormat("MM-dd HH:mm",Locale.ROOT)
                .format(new Date(item.lastModified()))+" 的空间相纸");
            LinearLayout.LayoutParams params=new LinearLayout.LayoutParams(-1,dp(170));
            params.bottomMargin=dp(10);
            gallery.addView(image,params);
            image.setOnClickListener(v->open(item));
        }
        stage.addView(scroll,new FrameLayout.LayoutParams(-1,-1));
        setStatus(gallery.getChildCount()==0?"还没有空间相纸":"相纸墙 · 最近六张");
        buttons(); action("返回取景",false,this::showCamera); action("相册",true,this::openAlbum);
    }

    private void open(File item) {
        if (busy) return;
        busy=true;
        setStatus("打开本地空间相纸");
        work.execute(()->{
            try (InputStream stream=new GZIPInputStream(new FileInputStream(item))) {
                SpatialScene cached=SpatialScene.read(stream);
                runOnUiThread(()->display(cached,null));
            } catch (IOException error) { fail("打开相纸失败",error); }
        });
    }

    private void startBenchmark() {
        Runnable run=()->{
            File exactInput=new File(debugFolder,"input.png");
            begin(Uri.fromFile(exactInput.isFile()?exactInput:new File(debugFolder,"original.jpg")));
        };
        if (models.installed()!=null) run.run();
        else install(()->models.install(accepted(),name->new FileInputStream(new File(debugFolder,name)),this::progress),run);
    }

    private void fail(String message,Throwable error) {
        Log.e(TAG,message,error);
        runOnUiThread(()->{
            if (isDestroyed()) return;
            busy=false;
            generationPhase=null;
            uiTimer.removeCallbacks(generationClock);
            if (shutterProgress!=null) shutterProgress.setVisibility(View.GONE);
            if (currentPhoto!=null || scene!=null) {
                if (paperStatus!=null && scene==null) paperStatus.setText("显影失败");
                resultControls();
            }
            String reason=error.getMessage();
            setError(reason==null ? message : message+" · "+reason);
        });
    }

    private void setStatus(String label) {
        status.setText(label);
        status.setTextColor(MUTED);
        status.setBackground(null);
        status.setVisibility(label.isEmpty()?View.GONE:View.VISIBLE);
    }

    private void setError(String label) {
        setStatus(label);
        status.setTextColor(ERROR);
        status.setBackground(design.shape(ERROR_SURFACE,12,0));
    }

    private void buttons() { actions.removeAllViews(); }

    private Button action(String label,boolean primary,Runnable action) {
        Button button=design.pill(label,primary,()->{ if (!busy) action.run(); });
        LinearLayout.LayoutParams size=new LinearLayout.LayoutParams(0,-2,1);
        size.setMarginStart(dp(4));
        size.setMarginEnd(dp(4));
        actions.addView(button,size);
        return button;
    }

    private TextView text(String value,float size,int color) { return design.text(value,size,color); }

    private int dp(int value) { return Math.round(value*getResources().getDisplayMetrics().density); }

    @Override protected void onResume() {
        super.onResume();
        if (card!=null) card.onResume();
        if (preview!=null && capture==null && !busy &&
            checkSelfPermission(Manifest.permission.CAMERA)==PackageManager.PERMISSION_GRANTED) bindCamera();
        Sensor sensor=sensors.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR);
        if (sensor!=null) sensors.registerListener(this,sensor,SensorManager.SENSOR_DELAY_GAME);
        gyroPrimed=false;
    }

    @Override protected void onPause() {
        if (card!=null) card.onPause();
        sensors.unregisterListener(this);
        super.onPause();
    }

    @Override public void onSensorChanged(SensorEvent event) {
        if (card==null) return;
        SensorManager.getRotationMatrixFromVector(sensorMatrix,event.values);
        if (!gyroPrimed) {
            System.arraycopy(sensorMatrix,0,baselineMatrix,0,sensorMatrix.length);
            gyroPrimed=true;
        }
        for (int row=0;row<3;row++) for (int column=0;column<3;column++) {
            relativeMatrix[row*3+column]=baselineMatrix[row]*sensorMatrix[column]
                +baselineMatrix[3+row]*sensorMatrix[3+column]+baselineMatrix[6+row]*sensorMatrix[6+column];
        }
        SensorManager.getOrientation(relativeMatrix,orientation);
        card.tilt(orientation[2]*.17f,orientation[1]*.17f);
    }

    @Override public void onAccuracyChanged(Sensor sensor,int accuracy) {}

    @Override protected void onDestroy() {
        shutterSound.release();
        uiTimer.removeCallbacksAndMessages(null);
        if (modelPanel!=null) modelPanel.dismiss();
        work.execute(()->{
            try {
                if (capturedOriginal!=null) capturedOriginal.delete();
                if (pipeline!=null) pipeline.close();
            }
            catch (Exception error) { Log.w(TAG,"ORT close failed",error); }
        });
        work.shutdown();
        super.onDestroy();
    }
}
