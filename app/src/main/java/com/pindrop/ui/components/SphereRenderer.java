package com.pindrop.ui.components;

import android.graphics.Bitmap;
import android.opengl.GLES20;
import android.opengl.GLUtils;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;

/** OpenGL ES 2.0 equirectangular ray-caster with Rodrigues horizon-leveling math. */
final class SphereRenderer {
    static final float DEFAULT_FOV = 75f;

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
        PanoramaTextureView.require(linked[0] != 0);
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
        PanoramaTextureView.require(GLES20.glGetError() == GLES20.GL_NO_ERROR);
    }

    void draw(int width, int height) {
        GLES20.glViewport(0, 0, width, height);
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT);
        PanoramaTextureView.require(program != 0);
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
        PanoramaTextureView.require(compiled[0] != 0);
        return result;
    }
}