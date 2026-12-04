package research.spatial.polaroid;

import android.content.Context;
import android.opengl.GLSurfaceView;
import android.os.SystemClock;
import android.view.*;

import research.spatial.sdk.SpatialRenderer;
import research.spatial.sdk.SpatialScene;

final class PhotoCard extends GLSurfaceView implements GLSurfaceView.Renderer {
    interface Callbacks {
        void firstFrame(long time);
        void unlocked();
        void fps(float value);
        void error(RuntimeException error);
    }

    private final SpatialScene scene;
    private final Callbacks callbacks;
    private final boolean reducedMotion;
    private final float fixedView;
    private SpatialRenderer renderer;
    private int width,height;
    private volatile long first;
    private long lastWindow,previousFrame;
    private int frames;
    private volatile boolean interactive;
    private volatile float dragX,dragY,tiltX,tiltY;
    private float lastX,lastY,displayX,displayY;

    PhotoCard(Context context,SpatialScene scene,boolean reducedMotion,float fixedView,Callbacks callbacks) {
        super(context);
        this.scene=scene;
        this.reducedMotion=reducedMotion;
        this.fixedView=fixedView;
        this.callbacks=callbacks;
        setEGLContextClientVersion(3);
        setPreserveEGLContextOnPause(true);
        setRenderer(this);
    }

    private static float limit(float value,float magnitude) {
        return Math.max(-magnitude,Math.min(magnitude,value));
    }

    void tilt(float x,float y) {
        if (!interactive) return;
        tiltX=limit(x,.065f);
        tiltY=limit(y,.065f);
    }

    @Override public boolean onTouchEvent(android.view.MotionEvent event) {
        if (!interactive) return true;
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN -> { lastX=event.getX(); lastY=event.getY(); }
            case MotionEvent.ACTION_MOVE -> {
                dragX=limit((event.getX()-lastX)/Math.max(1,getWidth())*.16f,.08f);
                dragY=limit((event.getY()-lastY)/Math.max(1,getHeight())*.16f,.08f);
            }
            case MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { dragX=0; dragY=0; performClick(); }
        }
        return true;
    }

    @Override public boolean performClick() { return super.performClick(); }

    @Override public void onSurfaceCreated(javax.microedition.khronos.opengles.GL10 gl,
                                           javax.microedition.khronos.egl.EGLConfig config) {
        try { renderer=new SpatialRenderer(scene); }
        catch (RuntimeException error) { post(()->callbacks.error(error)); }
    }

    @Override public void onSurfaceChanged(javax.microedition.khronos.opengles.GL10 gl,int w,int h) {
        width=w; height=h;
    }

    @Override public void onDrawFrame(javax.microedition.khronos.opengles.GL10 gl) {
        if (renderer==null || width<1 || height<1) return;
        long now=SystemClock.elapsedRealtime();
        float t=first==0 ? 0 : (now-first)/1000f;
        float scan=0,intensity=0;
        float dt=previousFrame==0 ? 0 : Math.min(.1f,(now-previousFrame)/1000f);
        if (now-previousFrame>2000) { lastWindow=now; frames=0; }
        previousFrame=now;
        if (Float.isFinite(fixedView)) {
            displayX=fixedView;
        } else if (!reducedMotion && t<2.65f) {
            float position=Math.min(1,t/1.45f);
            float swing=(float)(Math.sin(2*Math.PI*position)*Math.sin(Math.PI*position));
            displayX=.082f*swing;
            displayY=.036f*swing;
            float scanProgress=Math.min(1,t/1.95f);
            scan=.12f+1.6f*scanProgress;
            intensity=(float)Math.sin(Math.PI*scanProgress);
        } else {
            float damping=(float)(1-Math.exp(-dt*14));
            displayX+=(limit(tiltX+dragX,.08f)-displayX)*damping;
            displayY+=(limit(tiltY+dragY,.08f)-displayY)*damping;
        }
        renderer.draw(width,height,displayX,displayY,scan,intensity);
        if (first==0) {
            android.opengl.GLES30.glFinish();
            first=SystemClock.elapsedRealtime();
            lastWindow=first;
            post(()->callbacks.firstFrame(first));
        }
        if (!interactive && (reducedMotion || t>=2.65f)) {
            interactive=true;
            post(callbacks::unlocked);
        }
        frames++;
        if (now-lastWindow>=1000) {
            float fps=1000f*frames/(now-lastWindow);
            lastWindow=now; frames=0;
            post(()->callbacks.fps(fps));
        }
    }
}
