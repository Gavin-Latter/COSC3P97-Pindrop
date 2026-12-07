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
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.util.concurrent.atomic.AtomicBoolean;

/** A genuine equirectangular camera projected locally, compatible with clipped Android 6 views. */
final class PanoramaTextureView extends TextureView implements TextureView.SurfaceTextureListener {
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

    PanoramaTextureView(Context context, Bitmap bitmap, Runnable ready, Runnable failed) {
        super(context);
        this.ready = ready;
        this.failed = failed;
        renderer = new SphereRenderer(bitmap);
        renderThread.start();
        worker = new Handler(renderThread.getLooper());
        setSurfaceTextureListener(this);
        setOpaque(true);
        setClickable(true);
        setContentDescription("360-degree street photo. Drag in any direction to look around and pinch to zoom.");
        scaleGesture = new ScaleGestureDetector(context, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override public boolean onScale(ScaleGestureDetector detector) {
                renderer.fov = clamp(renderer.fov / detector.getScaleFactor(), 35, 100);
                requestRender();
                return true;
            }
        });
    }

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

    @Override public boolean onSurfaceTextureDestroyed(SurfaceTexture surface) {
        if (currentTexture == surface) currentTexture = null;
        // Delay releasing the actual surface until all queued GPU work has stopped targeting it.
        if (!worker.post(() -> {
            destroyEgl();
            surface.release();
            if (released) renderThread.quitSafely();
        })) surface.release();
        return false;
    }

    void onResume() { if (!released) { resumed = true; requestRender(); } }
    void onPause() { resumed = false; }
    void release() {
        if (released) return;
        released = true;
        resumed = false;
        worker.post(() -> { destroyEgl(); if (currentTexture == null) renderThread.quitSafely(); });
    }

    private void requestRender() {
        if (released || failedOnce.get() || !queued.compareAndSet(false, true)) return;
        if (!worker.post(() -> { queued.set(false); drawFrame(); })) queued.set(false);
    }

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

    @Override public boolean onTouchEvent(MotionEvent event) {
        scaleGesture.onTouchEvent(event);
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                lastX = event.getX(); lastY = event.getY();
                if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
                break;
            case MotionEvent.ACTION_MOVE:
                if (!scaleGesture.isInProgress() && event.getPointerCount() == 1) {
                    renderer.yaw -= (event.getX() - lastX) * renderer.fov / Math.max(1, getWidth());
                    renderer.pitch = clamp(renderer.pitch + (event.getY() - lastY) * renderer.fov / Math.max(1, getWidth()), -85, 85);
                    requestRender();
                }
                lastX = event.getX(); lastY = event.getY();
                break;
            case MotionEvent.ACTION_POINTER_UP:
                int remaining = event.getActionIndex() == 0 ? 1 : 0;
                lastX = event.getX(remaining); lastY = event.getY(remaining);
                break;
            case MotionEvent.ACTION_UP:
                if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(false);
                performClick();
                break;
            case MotionEvent.ACTION_CANCEL:
                if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(false);
                break;
            default: break;
        }
        return true;
    }
    @Override public boolean performClick() { super.performClick(); return true; }
    private static float clamp(float value, float min, float max) { return Math.max(min, Math.min(max, value)); }
    private static void require(boolean condition) { if (!condition) throw new IllegalStateException("Panorama rendering unavailable"); }

    private static final class SphereRenderer {
        private static final String VERTEX = "attribute vec2 aPosition; varying vec2 vPosition; void main(){vPosition=aPosition;gl_Position=vec4(aPosition,0.0,1.0);}";
        private static final String FRAGMENT =
                "precision mediump float; varying vec2 vPosition; uniform sampler2D uTexture; uniform vec4 uCamera;" +
                "void main(){" +
                "vec3 r=normalize(vec3(vPosition.x*uCamera.x*uCamera.y,vPosition.y*uCamera.y,-1.0));" +
                "float cp=cos(uCamera.w);float sp=sin(uCamera.w);r=vec3(r.x,cp*r.y-sp*r.z,sp*r.y+cp*r.z);" +
                "float cy=cos(uCamera.z);float sy=sin(uCamera.z);r=vec3(cy*r.x-sy*r.z,r.y,sy*r.x+cy*r.z);" +
                "vec2 uv=vec2(fract(atan(r.x,-r.z)/6.2831853+0.5),acos(clamp(r.y,-1.0,1.0))/3.1415927);" +
                "gl_FragColor=texture2D(uTexture,uv);}";
        private final Bitmap bitmap;
        private final FloatBuffer vertices = ByteBuffer.allocateDirect(8 * 4).order(ByteOrder.nativeOrder()).asFloatBuffer();
        volatile float yaw;
        volatile float pitch;
        volatile float fov = 75;
        private int program;
        private int texture;

        SphereRenderer(Bitmap bitmap) {
            this.bitmap = bitmap;
            vertices.put(new float[]{-1, -1, 1, -1, -1, 1, 1, 1});
            vertices.position(0);
        }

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
            int[] textures = new int[1];
            GLES20.glGenTextures(1, textures, 0);
            texture = textures[0];
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texture);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE);
            // Safety net for a GPU that can't hold a 4096 px texture: upload a smaller copy instead.
            // The original bitmap is shared through the photo cache, so it is never recycled here.
            int[] maxTexture = new int[1];
            GLES20.glGetIntegerv(GLES20.GL_MAX_TEXTURE_SIZE, maxTexture, 0);
            int limit = Math.max(2048, maxTexture[0]);
            Bitmap upload = bitmap;
            if (bitmap.getWidth() > limit || bitmap.getHeight() > limit) {
                float scale = Math.min(limit / (float) bitmap.getWidth(), limit / (float) bitmap.getHeight());
                upload = Bitmap.createScaledBitmap(bitmap, Math.round(bitmap.getWidth() * scale),
                        Math.round(bitmap.getHeight() * scale), true);
            }
            GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, upload, 0);
            if (upload != bitmap) upload.recycle();
            require(GLES20.glGetError() == GLES20.GL_NO_ERROR);
        }

        void draw(int width, int height) {
            GLES20.glViewport(0, 0, width, height);
            GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT);
            require(program != 0);
            GLES20.glUseProgram(program);
            int position = GLES20.glGetAttribLocation(program, "aPosition");
            GLES20.glEnableVertexAttribArray(position);
            GLES20.glVertexAttribPointer(position, 2, GLES20.GL_FLOAT, false, 0, vertices);
            GLES20.glUniform4f(GLES20.glGetUniformLocation(program, "uCamera"), width / (float) Math.max(1, height),
                    (float) Math.tan(Math.toRadians(fov) / 2), (float) Math.toRadians(yaw), (float) Math.toRadians(pitch));
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texture);
            GLES20.glUniform1i(GLES20.glGetUniformLocation(program, "uTexture"), 0);
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4);
            GLES20.glDisableVertexAttribArray(position);
        }

        void release() {
            if (program != 0) GLES20.glDeleteProgram(program);
            if (texture != 0) GLES20.glDeleteTextures(1, new int[]{texture}, 0);
            program = texture = 0;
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
