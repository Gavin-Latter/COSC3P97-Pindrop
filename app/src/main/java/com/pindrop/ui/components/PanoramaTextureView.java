package com.pindrop.ui.components;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.SurfaceTexture;
import android.opengl.EGL14;
import android.opengl.EGLConfig;
import android.opengl.EGLContext;
import android.opengl.EGLDisplay;
import android.opengl.EGLSurface;
import android.opengl.GLES20;
import android.opengl.GLUtils;
import android.os.Handler;
import android.os.HandlerThread;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.TextureView;
import com.pindrop.data.GeoMath;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.util.concurrent.atomic.AtomicBoolean;

/** A genuine equirectangular camera projected locally, compatible with clipped Android 6 views. */
final class PanoramaTextureView extends TextureView implements TextureView.SurfaceTextureListener {
    private static final float MIN_FOV = 35f;
    private static final float MAX_FOV = 100f;
    private static final float DEFAULT_FOV = 75f;
    private static final float MAX_PITCH = 85f;

    private final Runnable ready;
    private final Runnable failed;
    private final AtomicBoolean failedOnce = new AtomicBoolean(false);
    private final AtomicBoolean queued = new AtomicBoolean(false);
    private final HandlerThread renderThread = new HandlerThread("PindropPanorama");
    private final Handler worker;
    private final SphereRenderer renderer;
    private final ScaleGestureDetector scaleGesture;
    private volatile boolean released;
    private volatile boolean resumed;
    private volatile SurfaceTexture currentTexture;
    private volatile int surfaceWidth = 1;
    private volatile int surfaceHeight = 1;
    private float lastX;
    private float lastY;

    // EGL state belongs only to the render thread.
    private EGLDisplay display = EGL14.EGL_NO_DISPLAY;
    private EGLContext glContext = EGL14.EGL_NO_CONTEXT;
    private EGLSurface glSurface = EGL14.EGL_NO_SURFACE;
    private boolean firstFramePresented;

    /*
     * Uses a dedicated HandlerThread with TextureView (instead of GLSurfaceView) so the 360°
     * view respects rounded-corner outline clipping on older Android versions. Pinching divides
     * FOV by the scale factor because a narrower FOV zooms the camera in.
     *
     * Connects to: GeoMath.clamp(), PanoramaTextureView.requestRender(), and
     * StreetPhotoView.showPanorama().
     */
    PanoramaTextureView(Context context, Bitmap bitmap, float[] computedRotation,
                        Runnable ready, Runnable failed) {
        super(context);
        this.ready = ready;
        this.failed = failed;
        renderer = new SphereRenderer(bitmap, computedRotation);

        renderThread.start();
        worker = new Handler(renderThread.getLooper());
        setSurfaceTextureListener(this);
        setOpaque(true);
        setClickable(true);
        setContentDescription("360-degree street photo. Drag in any direction to look around and pinch to zoom.");
        scaleGesture = new ScaleGestureDetector(context, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override public boolean onScale(ScaleGestureDetector detector) {
                renderer.fov = GeoMath.clamp(renderer.fov / detector.getScaleFactor(), MIN_FOV, MAX_FOV);
                requestRender();
                return true;
            }
        });
    }

    /*
     * Mirrors ZoomablePhotoView.zoomBy() so '+' / '−' buttons can also control 360° camera
     * zoom (dividing FOV because a smaller FOV zooms in).
     *
     * Connects to: GeoMath.clamp(), PanoramaTextureView.requestRender(), and StreetPhotoView.
     */
    void zoomBy(float factor) {
        renderer.fov = GeoMath.clamp(renderer.fov / factor, MIN_FOV, MAX_FOV);
        requestRender();
    }

    void resetZoom() {
        renderer.fov = DEFAULT_FOV;
        requestRender();
    }

    /*
     * Initializes EGL14 and OpenGL ES 2.0 on the dedicated render thread once the SurfaceTexture
     * is ready. Fails immediately on software-rendered surfaces so StreetPhotoView can offer the
     * flat-photo fallback instead of hanging.
     *
     * Connects to: destroyEgl(), SphereRenderer.initialize(), drawFrame(), and reportFailure().
     */
    @Override public void onSurfaceTextureAvailable(SurfaceTexture surface, int width, int height) {
        currentTexture = surface;
        surfaceWidth = width;
        surfaceHeight = height;
        if (!isHardwareAccelerated()) { reportFailure(); return; }
        worker.post(() -> {
            if (released || currentTexture != surface) return;
            try {
                destroyEgl();
                display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY);
                require(display != EGL14.EGL_NO_DISPLAY);
                int[] version = new int[2];
                require(EGL14.eglInitialize(display, version, 0, version, 1));
                require(EGL14.eglBindAPI(EGL14.EGL_OPENGL_ES_API));
                int[] attributes = {
                        EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8,
                        EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_ALPHA_SIZE, 8,
                        EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
                        EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT, EGL14.EGL_NONE
                };
                EGLConfig[] configs = new EGLConfig[1];
                int[] count = new int[1];
                require(EGL14.eglChooseConfig(display, attributes, 0, configs, 0, 1, count, 0) && count[0] > 0);
                glContext = EGL14.eglCreateContext(display, configs[0], EGL14.EGL_NO_CONTEXT,
                        new int[]{EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE}, 0);
                require(glContext != EGL14.EGL_NO_CONTEXT);
                glSurface = EGL14.eglCreateWindowSurface(display, configs[0], surface, new int[]{EGL14.EGL_NONE}, 0);
                require(glSurface != EGL14.EGL_NO_SURFACE);
                require(EGL14.eglMakeCurrent(display, glSurface, glSurface, glContext));
                renderer.initialize();
                firstFramePresented = false;
                drawFrame();
            } catch (Exception ignored) { reportFailure(); destroyEgl(); }
        });
    }

    @Override public void onSurfaceTextureSizeChanged(SurfaceTexture surface, int width, int height) {
        surfaceWidth = width;
        surfaceHeight = height;
        requestRender();
    }

    @Override public void onSurfaceTextureUpdated(SurfaceTexture surface) { }

    /*
     * Returns false so Android does not destroy the SurfaceTexture while the render thread may
     * still be drawing to it; instead, the render thread tears down EGL first and releases the
     * surface safely afterward.
     *
     * Connects to: destroyEgl() and release().
     */
    @Override public boolean onSurfaceTextureDestroyed(SurfaceTexture surface) {
        if (currentTexture == surface) currentTexture = null;
        if (!worker.post(() -> {
            destroyEgl();
            surface.release();
            if (released) renderThread.quitSafely();
        })) surface.release();
        return false;
    }

    void onResume() { if (!released) { resumed = true; requestRender(); } }
    void onPause() { resumed = false; }

    /*
     * Tears down EGL on the render thread and quits the looper once no SurfaceTexture remains.
     *
     * Connects to: destroyEgl(), StreetPhotoView.clearRenderer(), StreetPhotoView.release(),
     * and StreetPhotoView's watchdog timeout.
     */
    void release() {
        if (released) return;
        released = true;
        resumed = false;
        worker.post(() -> { destroyEgl(); if (currentTexture == null) renderThread.quitSafely(); });
    }

    /*
     * Coalesces rapid touch-drag events using an AtomicBoolean flag so the render thread draws
     * on demand without piling up a backlog of stale frames.
     *
     * Connects to: drawFrame(), onTouchEvent(), onScale(), zoomBy(), resetZoom(), and onResume().
     */
    private void requestRender() {
        if (released || failedOnce.get() || !queued.compareAndSet(false, true)) return;
        if (!worker.post(() -> { queued.set(false); drawFrame(); })) queued.set(false);
    }

    /*
     * Renders one frame and notifies StreetPhotoView after the very first successful buffer swap
     * so the round timer starts only when the 360° view is actually visible.
     *
     * Connects to: SphereRenderer.draw(), reportFailure(), StreetPhotoView.emitReady(), and
     * GameViewModel.photoReady().
     */
    private void drawFrame() {
        if (released || !resumed || failedOnce.get() || currentTexture == null || glSurface == EGL14.EGL_NO_SURFACE) return;
        try {
            renderer.draw(surfaceWidth, surfaceHeight);
            require(GLES20.glGetError() == GLES20.GL_NO_ERROR);
            require(EGL14.eglSwapBuffers(display, glSurface));
            if (!firstFramePresented) {
                firstFramePresented = true;
                post(() -> { if (!released && !failedOnce.get()) ready.run(); });
            }
        } catch (Exception ignored) { reportFailure(); }
    }

    private void reportFailure() {
        if (failedOnce.compareAndSet(false, true)) post(() -> { if (!released) failed.run(); });
    }

    private void destroyEgl() {
        if (display == EGL14.EGL_NO_DISPLAY) return;
        if (glContext != EGL14.EGL_NO_CONTEXT) renderer.release();
        EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT);
        if (glSurface != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(display, glSurface);
        if (glContext != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(display, glContext);
        EGL14.eglTerminate(display);
        glSurface = EGL14.EGL_NO_SURFACE;
        glContext = EGL14.EGL_NO_CONTEXT;
        display = EGL14.EGL_NO_DISPLAY;
    }

    /*
     * Scales drag sensitivity by current FOV so looking around feels consistent whether zoomed
     * in or out, and clamps pitch to ±85° to prevent flipping upside-down at the zenith/nadir.
     *
     * Connects to: GeoMath.clamp() and requestRender().
     */
    @Override public boolean onTouchEvent(MotionEvent event) {
        scaleGesture.onTouchEvent(event);
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                lastX = event.getX();
                lastY = event.getY();
                if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
                break;
            case MotionEvent.ACTION_MOVE:
                if (!scaleGesture.isInProgress() && event.getPointerCount() == 1) {
                    renderer.yaw -= (event.getX() - lastX) * renderer.fov / Math.max(1, getWidth());
                    renderer.pitch = GeoMath.clamp(
                            renderer.pitch + (event.getY() - lastY) * renderer.fov / Math.max(1, getWidth()),
                            -MAX_PITCH, MAX_PITCH);
                    requestRender();
                }
                lastX = event.getX();
                lastY = event.getY();
                break;
            case MotionEvent.ACTION_POINTER_UP:
                int remaining = event.getActionIndex() == 0 ? 1 : 0;
                if (remaining < event.getPointerCount()) {
                    lastX = event.getX(remaining);
                    lastY = event.getY(remaining);
                }
                break;
            case MotionEvent.ACTION_UP:
                if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(false);
                performClick();
                break;
            case MotionEvent.ACTION_CANCEL:
                if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(false);
                break;
            default:
                break;
        }
        return true;
    }

    @Override public boolean performClick() {
        super.performClick();
        return true;
    }

    private static void require(boolean condition) {
        if (!condition) throw new IllegalStateException("Panorama rendering unavailable");
    }

    private static final class SphereRenderer {
        private static final String VERTEX =
                "attribute vec2 aPosition; varying vec2 vPosition; void main(){vPosition=aPosition;gl_Position=vec4(aPosition,0.0,1.0);}";
        private static final String FRAGMENT =
                "precision mediump float; varying vec2 vPosition; uniform sampler2D uTexture;" +
                        "uniform vec4 uCamera; uniform mat3 uLevel;" +
                        "void main(){" +
                        "vec3 r=normalize(vec3(vPosition.x*uCamera.x*uCamera.y,vPosition.y*uCamera.y,-1.0));" +
                        "float cp=cos(uCamera.w);float sp=sin(uCamera.w);r=vec3(r.x,cp*r.y-sp*r.z,sp*r.y+cp*r.z);" +
                        "float cy=cos(uCamera.z);float sy=sin(uCamera.z);r=vec3(cy*r.x-sy*r.z,r.y,sy*r.x+cy*r.z);" +
                        "r=normalize(uLevel*r);" +
                        "vec2 uv=vec2(fract(atan(r.x,-r.z)/6.2831853+0.5),acos(clamp(r.y,-1.0,1.0))/3.1415927);" +
                        "gl_FragColor=texture2D(uTexture,uv);}";

        private final Bitmap bitmap;
        private final float[] levelMatrix;
        private final FloatBuffer vertices = ByteBuffer.allocateDirect(8 * 4).order(ByteOrder.nativeOrder()).asFloatBuffer();
        volatile float yaw;
        volatile float pitch;
        volatile float fov = DEFAULT_FOV;
        private int program;
        private int texture;
        private int positionHandle;
        private int cameraHandle;
        private int textureHandle;
        private int levelHandle;

        /*
         * Builds the 3x3 horizon-leveling matrix once from Mapillary's computed_rotation and
         * sets the initial yaw to face the camera's forward direction along the leveled horizon
         * so rounds start looking down the street instead of always facing North.
         *
         * Connects to: buildLevelMatrix(), StreetPhoto.computedRotation, and
         * PanoramaTextureView constructor.
         */
        SphereRenderer(Bitmap bitmap, float[] computedRotation) {
            this.bitmap = bitmap;
            this.levelMatrix = buildLevelMatrix(computedRotation);
            this.yaw = (float) Math.toDegrees(Math.atan2(-levelMatrix[2], levelMatrix[8]));
            vertices.put(new float[]{-1, -1, 1, -1, -1, 1, 1, 1});
            vertices.position(0);
        }

        /*
         * Converts OpenSfM's axis-angle rotation vector (world ENU -> OpenCV camera) via
         * Rodrigues' formula into a column-major OpenGL 3x3 matrix M = B * R * A that maps
         * leveled viewer rays (X right, Y up, -Z forward) into the tilted equirectangular
         * photo frame. Falls back to identity when computedRotation is absent.
         *
         * Connects to: SphereRenderer constructor and SphereRenderer.draw() (uLevel uniform).
         */
        private static float[] buildLevelMatrix(float[] rot) {
            if (rot == null || rot.length != 3) {
                return new float[]{1, 0, 0, 0, 1, 0, 0, 0, 1};
            }
            double rx = rot[0], ry = rot[1], rz = rot[2];
            double theta = Math.sqrt(rx * rx + ry * ry + rz * rz);
            double r00 = 1, r01 = 0, r02 = 0;
            double r10 = 0, r11 = 1, r12 = 0;
            double r20 = 0, r21 = 0, r22 = 1;
            if (theta > 1e-6) {
                double kx = rx / theta, ky = ry / theta, kz = rz / theta;
                double c = Math.cos(theta), s = Math.sin(theta), t = 1.0 - c;
                r00 = c + kx * kx * t;      r01 = kx * ky * t - kz * s; r02 = kx * kz * t + ky * s;
                r10 = ky * kx * t + kz * s; r11 = c + ky * ky * t;      r12 = ky * kz * t - kx * s;
                r20 = kz * kx * t - ky * s; r21 = kz * ky * t + kx * s; r22 = c + kz * kz * t;
            }
            // Column-major M = diag(1, -1, -1) * R * [[1,0,0],[0,0,-1],[0,1,0]]
            return new float[]{
                    (float) r00,  (float) -r10, (float) -r20,
                    (float) r02,  (float) -r12, (float) -r22,
                    (float) -r01, (float) r11,  (float) r21
            };
        }

        /*
         * Compiles the equirectangular ray-casting shader, uploads the bitmap once as a 2D
         * texture, and caches attribute/uniform locations (including uLevel) so draw() avoids
         * per-frame lookups.
         *
         * Connects to: PanoramaTextureView.onSurfaceTextureAvailable() and SphereRenderer.draw().
         */
        void initialize() {
            int vertex = shader(GLES20.GL_VERTEX_SHADER, VERTEX);
            int fragment = shader(GLES20.GL_FRAGMENT_SHADER, FRAGMENT);
            program = GLES20.glCreateProgram();
            GLES20.glAttachShader(program, vertex);
            GLES20.glAttachShader(program, fragment);
            GLES20.glLinkProgram(program);
            int[] linked = new int[1];
            GLES20.glGetProgramiv(program, GLES20.GL_LINK_STATUS, linked, 0);
            require(linked[0] != 0);
            GLES20.glDeleteShader(vertex);
            GLES20.glDeleteShader(fragment);
            positionHandle = GLES20.glGetAttribLocation(program, "aPosition");
            cameraHandle = GLES20.glGetUniformLocation(program, "uCamera");
            textureHandle = GLES20.glGetUniformLocation(program, "uTexture");
            levelHandle = GLES20.glGetUniformLocation(program, "uLevel");

            int[] textures = new int[1];
            GLES20.glGenTextures(1, textures, 0);
            texture = textures[0];
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texture);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE);
            GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bitmap, 0);
            require(GLES20.glGetError() == GLES20.GL_NO_ERROR);
        }

        void draw(int width, int height) {
            GLES20.glViewport(0, 0, width, height);
            GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT);
            require(program != 0);
            GLES20.glUseProgram(program);
            GLES20.glEnableVertexAttribArray(positionHandle);
            GLES20.glVertexAttribPointer(positionHandle, 2, GLES20.GL_FLOAT, false, 0, vertices);
            GLES20.glUniform4f(cameraHandle, width / (float) Math.max(1, height),
                    (float) Math.tan(Math.toRadians(fov) / 2), (float) Math.toRadians(yaw), (float) Math.toRadians(pitch));
            GLES20.glUniformMatrix3fv(levelHandle, 1, false, levelMatrix, 0);
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texture);
            GLES20.glUniform1i(textureHandle, 0);
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4);
            GLES20.glDisableVertexAttribArray(positionHandle);
        }

        void release() {
            if (program != 0) GLES20.glDeleteProgram(program);
            if (texture != 0) GLES20.glDeleteTextures(1, new int[]{texture}, 0);
            program = 0;
            texture = 0;
        }

        private static int shader(int type, String source) {
            int result = GLES20.glCreateShader(type);
            GLES20.glShaderSource(result, source);
            GLES20.glCompileShader(result);
            int[] compiled = new int[1];
            GLES20.glGetShaderiv(result, GLES20.GL_COMPILE_STATUS, compiled, 0);
            require(compiled[0] != 0);
            return result;
        }
    }
}