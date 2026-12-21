package io.yash.meetube.tv;

import android.content.Context;
import android.opengl.EGL14;
import android.opengl.EGLConfig;
import android.opengl.EGLContext;
import android.opengl.EGLDisplay;
import android.opengl.EGLExt;
import android.opengl.EGLSurface;
import android.opengl.GLES20;
import android.opengl.GLES30;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.view.Surface;
import android.view.SurfaceHolder;
import android.view.SurfaceView;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;

/**
 * Direct OpenGL ES 3.0 YUV420 (10/12/8-bit) to BT.2020 PQ EGLSurface renderer for NVIDIA Shield TV.
 *
 * Preserves the exact proven Shield HDR10 TV trigger from PqVideo:
 * - dedicated SurfaceView behind the transparent WebView
 * - EGL_NATIVE_VISUAL_ID == 22 (HAL_PIXEL_FORMAT_RGBA_FP16, R/G/B = 16)
 * - EGL_GL_COLORSPACE_KHR (0x309D) = EGL_GL_COLORSPACE_BT2020_PQ_EXT (0x3340)
 * - BT.2020 NCL PQ output without window COLOR_MODE_HDR or RGBA_1010102 holder overrides
 *
 * Eliminates Android 11 SoftwareRenderer's single-threaded CPU Planar16 -> Y410 copy and
 * SurfaceTexture indirection by uploading FFmpeg's 3 Y/U/V planes directly with GL_UNPACK_ROW_LENGTH.
 */
final class ShieldPqGl implements SurfaceHolder.Callback {

    interface Frame {
        int width();
        int height();
        int bitDepth();
        boolean fullRange();
        int strideY();
        int strideU();
        int strideV();
        ByteBuffer planeY();
        ByteBuffer planeU();
        ByteBuffer planeV();
        void release();
    }

    interface Listener {
        void onFirstFrame(String note);
        void onFailure(String reason);
    }

    private static final int EGL_GL_COLORSPACE_KHR = 0x309D;
    private static final int EGL_GL_COLORSPACE_BT2020_PQ_EXT = 0x3340;
    private static final int EGL_OPENGL_ES3_BIT = 0x0040;
    private static final int GL_R16_EXT = 0x822A;
    private static final int GL_R16UI = 0x8234;
    private static final int GL_RED_INTEGER = 0x8D94;

    final SurfaceView view;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final HandlerThread thread = new HandlerThread("Shield-PQ-direct");
    private final Handler gl;
    private final Listener listener;
    private final float fps;
    private final int maxWidth;
    private final int maxHeight;

    private final FloatBuffer quad = ByteBuffer.allocateDirect(32)
            .order(ByteOrder.nativeOrder()).asFloatBuffer();

    private EGLDisplay display = EGL14.EGL_NO_DISPLAY;
    private EGLSurface window = EGL14.EGL_NO_SURFACE;
    private EGLContext context = EGL14.EGL_NO_CONTEXT;
    private boolean ready;
    private boolean useNorm16;
    private int program;
    private int uYSize, uUvSize, uScale, uYOffset, uYDiv, uCOffset, uCDiv;
    private final int[] textures = new int[3];
    private int texW, texH, texBitDepth;
    private int lastViewportW, lastViewportH;
    private volatile int targetWidth, targetHeight;
    private volatile int fixedWidth, fixedHeight;
    private volatile boolean closed;
    volatile boolean sent;
    volatile long swaps;
    volatile int replaced;
    volatile String timing = "";
    private long decodeTotal, glTotal, windowStart;
    private int samples;

    private void sample(long decodeNs, long started) {
        long now = System.nanoTime();
        swaps++;
        if (windowStart == 0 || now - windowStart > 6000000000L) {
            samples = 0;
            windowStart = started;
            decodeTotal = glTotal = 0;
        }
        samples++;
        decodeTotal += decodeNs;
        glTotal += now - started;
        if (now - windowStart >= 2000000000L) {
            timing = String.format(java.util.Locale.FRANCE,
                    "FFmpeg %.1f ms • GL+swap %.1f ms • EGL %.1f i/s • remplacées %d",
                    decodeTotal / (samples * 1e6), glTotal / (samples * 1e6),
                    samples * 1e9 / (now - windowStart), replaced);
            windowStart = now;
            samples = 0;
            decodeTotal = glTotal = 0;
        }
    }

    private final Object frameLock = new Object();
    private Frame pendingFrame;
    private long pendingPtsNs;
    private boolean drainScheduled;

    private final Runnable drainTask = this::drainFrame;

    ShieldPqGl(Context context, float fps, int maxWidth, int maxHeight, Listener listener) {
        this.view = new SurfaceView(context);
        this.fps = fps;
        this.maxWidth = maxWidth;
        this.maxHeight = maxHeight;
        this.listener = listener;
        this.thread.start();
        this.gl = new Handler(thread.getLooper());
        this.quad.put(new float[] { -1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f }).position(0);
        this.view.getHolder().addCallback(this);
    }

    private void hint() {
        if (Build.VERSION.SDK_INT >= 30 && fps > 0 && !closed) {
            try {
                view.getHolder().getSurface().setFrameRate(fps, Surface.FRAME_RATE_COMPATIBILITY_FIXED_SOURCE);
            } catch (RuntimeException ignored) {
                /* Optional display hint. */
            }
        }
    }

    void updateFixedSize(int videoWidth, int videoHeight) {
        if (closed || videoWidth <= 0 || videoHeight <= 0) {
            return;
        }
        int sw = videoWidth;
        int sh = videoHeight;
        if (maxWidth > 0 && maxHeight > 0 && (sw > maxWidth || sh > maxHeight)) {
            float scale = Math.min((float) maxWidth / sw, (float) maxHeight / sh);
            sw = Math.max(2, Math.round(sw * scale) & ~1);
            sh = Math.max(2, Math.round(sh * scale) & ~1);
        }
        if (sw == fixedWidth && sh == fixedHeight) {
            return;
        }
        fixedWidth = sw;
        fixedHeight = sh;
        int finalW = sw;
        int finalH = sh;
        main.post(() -> {
            if (!closed) {
                try {
                    view.getHolder().setFixedSize(finalW, finalH);
                } catch (RuntimeException ignored) {
                    /* Keep layout size if holder rejects fixed size. */
                }
            }
        });
    }

    void submitFrame(Frame frame, long presentationTimeNs) {
        if (closed) {
            frame.release();
            return;
        }
        updateFixedSize(frame.width(), frame.height());
        boolean schedule = false;
        Frame dropped = null;
        synchronized (frameLock) {
            if (closed) {
                dropped = frame;
            } else {
                dropped = pendingFrame;
                if (dropped != null) replaced++;
                pendingFrame = frame;
                pendingPtsNs = presentationTimeNs;
                if (!drainScheduled) {
                    drainScheduled = true;
                    schedule = true;
                }
            }
        }
        if (dropped != null) {
            dropped.release();
        }
        if (schedule) {
            gl.post(drainTask);
        }
    }

    @Override
    public void surfaceCreated(SurfaceHolder holder) {
        Surface target = holder.getSurface();
        gl.post(() -> {
            if (closed) {
                return;
            }
            try {
                initEgl(target);
                ready = true;
                drainFrame();
            } catch (RuntimeException ex) {
                fail(ex.getMessage());
            }
        });
    }

    @Override
    public void surfaceChanged(SurfaceHolder holder, int format, int width, int height) {
        targetWidth = width;
        targetHeight = height;
        hint();
        gl.post(drainTask);
    }

    @Override
    public void surfaceDestroyed(SurfaceHolder holder) {
        // Normal Back removes the view only after EGL is detached. Android can
        // also take it away independently (Home, screen off, activity teardown).
        if (!closed) {
            stopGl();
            main.post(() -> {
                if (listener != null) listener.onFailure("surface fermée");
            });
        }
        try {
            if (!detached.await(500, java.util.concurrent.TimeUnit.MILLISECONDS)) {
                android.util.Log.w("ShieldFFVP9", "EGL detach timeout on surface destruction");
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    private void check(boolean ok, String phase) {
        if (!ok) {
            throw new IllegalStateException(phase + " EGL " + Integer.toHexString(EGL14.eglGetError()));
        }
    }

    private boolean attr(EGLConfig config, int key, int value) {
        int[] result = new int[1];
        return EGL14.eglGetConfigAttrib(display, config, key, result, 0) && result[0] == value;
    }

    private int compileShader(int type, String src) {
        int id = GLES30.glCreateShader(type);
        GLES30.glShaderSource(id, src);
        GLES30.glCompileShader(id);
        int[] status = new int[1];
        GLES30.glGetShaderiv(id, GLES30.GL_COMPILE_STATUS, status, 0);
        if (status[0] == 0) {
            String log = GLES30.glGetShaderInfoLog(id);
            GLES30.glDeleteShader(id);
            throw new IllegalStateException("shader " + log);
        }
        return id;
    }

    private void initEgl(Surface target) {
        display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY);
        int[] n = new int[2];
        check(EGL14.eglInitialize(display, n, 0, n, 1), "init");
        check(EGL14.eglGetConfigs(display, null, 0, 0, n, 0), "configs");
        EGLConfig[] list = new EGLConfig[n[0]];
        check(EGL14.eglGetConfigs(display, list, 0, list.length, n, 0), "liste");

        // Exact same proven Shield HDR10 EGLConfig selection (RGBA_FP16 visual ID 22 + BT.2020 PQ 0x3340),
        // requesting an OpenGL ES 3.0 context for GL_UNPACK_ROW_LENGTH and 16-bit single-channel textures.
        for (int pass = 0; pass < 2 && window == EGL14.EGL_NO_SURFACE; pass++) {
            for (EGLConfig c : list) {
                if (closed) {
                    return;
                }
                if (c == null || !attr(c, EGL14.EGL_NATIVE_VISUAL_ID, 22)
                        || !attr(c, EGL14.EGL_RED_SIZE, 16) || !attr(c, EGL14.EGL_GREEN_SIZE, 16)
                        || !attr(c, EGL14.EGL_BLUE_SIZE, 16)) {
                    continue;
                }
                if (!EGL14.eglGetConfigAttrib(display, c, EGL14.EGL_SURFACE_TYPE, n, 0)
                        || (n[0] & EGL14.EGL_WINDOW_BIT) == 0) {
                    continue;
                }
                if (pass == 0 && (!EGL14.eglGetConfigAttrib(display, c, EGL14.EGL_RENDERABLE_TYPE, n, 0)
                        || (n[0] & EGL_OPENGL_ES3_BIT) == 0)) {
                    continue;
                }
                context = EGL14.eglCreateContext(display, c, EGL14.EGL_NO_CONTEXT,
                        new int[] { EGL14.EGL_CONTEXT_CLIENT_VERSION, 3, EGL14.EGL_NONE }, 0);
                if (context == EGL14.EGL_NO_CONTEXT) {
                    continue;
                }
                window = EGL14.eglCreateWindowSurface(display, c, target,
                        new int[] { EGL_GL_COLORSPACE_KHR, EGL_GL_COLORSPACE_BT2020_PQ_EXT, EGL14.EGL_NONE }, 0);
                if (window != EGL14.EGL_NO_SURFACE) {
                    break;
                }
                EGL14.eglDestroyContext(display, context);
                context = EGL14.EGL_NO_CONTEXT;
            }
        }

        check(window != EGL14.EGL_NO_SURFACE, "RGB16");
        check(EGL14.eglMakeCurrent(display, window, window, context), "context");
        check(EGL14.eglQuerySurface(display, window, EGL_GL_COLORSPACE_KHR, n, 0)
                && n[0] == EGL_GL_COLORSPACE_BT2020_PQ_EXT, "PQ");
        EGL14.eglSwapInterval(display, 0);

        String extensions = GLES30.glGetString(GLES30.GL_EXTENSIONS);
        useNorm16 = extensions != null && extensions.contains("GL_EXT_texture_norm16");

        String vertexSrc =
                "#version 300 es\n"
                + "layout(location = 0) in vec2 aPos;\n"
                + "out vec2 vUv;\n"
                + "void main() {\n"
                + "  gl_Position = vec4(aPos, 0.0, 1.0);\n"
                + "  vUv = vec2((aPos.x + 1.0) * 0.5, (1.0 - aPos.y) * 0.5);\n"
                + "}\n";

        String fragmentSrc;
        if (useNorm16) {
            fragmentSrc =
                    "#version 300 es\n"
                    + "precision highp float;\n"
                    + "in vec2 vUv;\n"
                    + "uniform highp sampler2D texY;\n"
                    + "uniform highp sampler2D texU;\n"
                    + "uniform highp sampler2D texV;\n"
                    + "uniform float uScale;\n"
                    + "uniform float uYOffset;\n"
                    + "uniform float uYDiv;\n"
                    + "uniform float uCOffset;\n"
                    + "uniform float uCDiv;\n"
                    + "out vec4 fragColor;\n"
                    + "void main() {\n"
                    + "  float y = (texture(texY, vUv).r * uScale - uYOffset) / uYDiv;\n"
                    + "  float cb = (texture(texU, vUv).r * uScale - uCOffset) / uCDiv;\n"
                    + "  float cr = (texture(texV, vUv).r * uScale - uCOffset) / uCDiv;\n"
                    + "  vec3 rgb = vec3(y + 1.4746 * cr, y - 0.164553127 * cb - 0.571353127 * cr, y + 1.8814 * cb);\n"
                    + "  fragColor = vec4(clamp(rgb, 0.0, 1.0), 1.0);\n"
                    + "}\n";
        } else {
            fragmentSrc =
                    "#version 300 es\n"
                    + "precision highp float;\n"
                    + "precision highp int;\n"
                    + "in vec2 vUv;\n"
                    + "uniform highp usampler2D texY;\n"
                    + "uniform highp usampler2D texU;\n"
                    + "uniform highp usampler2D texV;\n"
                    + "uniform vec2 uYSize;\n"
                    + "uniform vec2 uUvSize;\n"
                    + "uniform float uYOffset;\n"
                    + "uniform float uYDiv;\n"
                    + "uniform float uCOffset;\n"
                    + "uniform float uCDiv;\n"
                    + "out vec4 fragColor;\n"
                    + "float sampleLinear(highp usampler2D tex, vec2 uv, vec2 size) {\n"
                    + "  vec2 p = uv * size - 0.5;\n"
                    + "  vec2 f = fract(p);\n"
                    + "  ivec2 last = ivec2(size) - 1;\n"
                    + "  ivec2 i0 = clamp(ivec2(floor(p)), ivec2(0), last);\n"
                    + "  ivec2 i1 = min(i0 + 1, last);\n"
                    + "  float s00 = float(texelFetch(tex, i0, 0).r);\n"
                    + "  float s10 = float(texelFetch(tex, ivec2(i1.x, i0.y), 0).r);\n"
                    + "  float s01 = float(texelFetch(tex, ivec2(i0.x, i1.y), 0).r);\n"
                    + "  float s11 = float(texelFetch(tex, i1, 0).r);\n"
                    + "  return mix(mix(s00, s10, f.x), mix(s01, s11, f.x), f.y);\n"
                    + "}\n"
                    + "void main() {\n"
                    + "  ivec2 iy = clamp(ivec2(vUv * uYSize), ivec2(0), ivec2(uYSize) - 1);\n"
                    + "  float y = (float(texelFetch(texY, iy, 0).r) - uYOffset) / uYDiv;\n"
                    + "  float cb = (sampleLinear(texU, vUv, uUvSize) - uCOffset) / uCDiv;\n"
                    + "  float cr = (sampleLinear(texV, vUv, uUvSize) - uCOffset) / uCDiv;\n"
                    + "  vec3 rgb = vec3(y + 1.4746 * cr, y - 0.164553127 * cb - 0.571353127 * cr, y + 1.8814 * cb);\n"
                    + "  fragColor = vec4(clamp(rgb, 0.0, 1.0), 1.0);\n"
                    + "}\n";
        }

        program = GLES30.glCreateProgram();
        int vs = compileShader(GLES30.GL_VERTEX_SHADER, vertexSrc);
        int fs = compileShader(GLES30.GL_FRAGMENT_SHADER, fragmentSrc);
        GLES30.glAttachShader(program, vs);
        GLES30.glAttachShader(program, fs);
        GLES30.glLinkProgram(program);
        GLES30.glDeleteShader(vs);
        GLES30.glDeleteShader(fs);
        GLES30.glGetProgramiv(program, GLES30.GL_LINK_STATUS, n, 0);
        check(n[0] != 0, "link");
        GLES30.glUseProgram(program);

        GLES30.glUniform1i(GLES30.glGetUniformLocation(program, "texY"), 0);
        GLES30.glUniform1i(GLES30.glGetUniformLocation(program, "texU"), 1);
        GLES30.glUniform1i(GLES30.glGetUniformLocation(program, "texV"), 2);
        uYSize = GLES30.glGetUniformLocation(program, "uYSize");
        uUvSize = GLES30.glGetUniformLocation(program, "uUvSize");
        uScale = GLES30.glGetUniformLocation(program, "uScale");
        uYOffset = GLES30.glGetUniformLocation(program, "uYOffset");
        uYDiv = GLES30.glGetUniformLocation(program, "uYDiv");
        uCOffset = GLES30.glGetUniformLocation(program, "uCOffset");
        uCDiv = GLES30.glGetUniformLocation(program, "uCDiv");

        GLES30.glEnableVertexAttribArray(0);
        GLES30.glVertexAttribPointer(0, 2, GLES30.GL_FLOAT, false, 0, quad);

        GLES30.glGenTextures(3, textures, 0);
        int filter = useNorm16 ? GLES30.GL_LINEAR : GLES30.GL_NEAREST;
        for (int i = 0; i < 3; i++) {
            GLES30.glActiveTexture(GLES30.GL_TEXTURE0 + i);
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, textures[i]);
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, filter);
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, filter);
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE);
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE);
        }
    }

    private void drainFrame() {
        Frame frame;
        long ptsNs;
        synchronized (frameLock) {
            drainScheduled = false;
            if (closed || !ready || pendingFrame == null) {
                return;
            }
            frame = pendingFrame;
            ptsNs = pendingPtsNs;
            pendingFrame = null;
        }
        try {
            renderFrame(frame, ptsNs);
        } catch (RuntimeException ex) {
            fail(ex.getMessage());
        }
    }

    private void uploadPlane(int unit, int width, int height, int strideBytes, int bytesPerSample,
            int internalFmt, int fmt, int type, ByteBuffer data, boolean allocate) {
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0 + unit);
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, textures[unit]);
        GLES30.glPixelStorei(GLES30.GL_UNPACK_ALIGNMENT, bytesPerSample);
        GLES30.glPixelStorei(GLES30.GL_UNPACK_ROW_LENGTH, strideBytes / bytesPerSample);
        data.position(0);
        if (allocate) {
            GLES30.glTexImage2D(GLES30.GL_TEXTURE_2D, 0, internalFmt, width, height, 0, fmt, type, data);
        } else {
            GLES30.glTexSubImage2D(GLES30.GL_TEXTURE_2D, 0, 0, 0, width, height, fmt, type, data);
        }
    }

    private void renderFrame(Frame frame, long ptsNs) {
        int vw = targetWidth;
        int vh = targetHeight;
        if (vw <= 0 || vh <= 0) {
            frame.release();
            return;
        }

        long started = System.nanoTime();
        long decodeNs = frame instanceof ShieldVp9Decoder.OutputBuffer
                ? ((ShieldVp9Decoder.OutputBuffer) frame).decodeNs : 0;
        int fw = frame.width();
        int fh = frame.height();
        int uvw = (fw + 1) >> 1;
        int uvh = (fh + 1) >> 1;
        int depth = frame.bitDepth();
        boolean full = frame.fullRange();

        int bytesPerSample = depth > 8 ? 2 : 1;
        int internalFmt;
        int fmt;
        int type;
        if (useNorm16) {
            internalFmt = depth > 8 ? GL_R16_EXT : GLES30.GL_R8;
            fmt = GLES30.GL_RED;
            type = depth > 8 ? GLES30.GL_UNSIGNED_SHORT : GLES30.GL_UNSIGNED_BYTE;
        } else {
            internalFmt = depth > 8 ? GL_R16UI : GLES30.GL_R8UI;
            fmt = GL_RED_INTEGER;
            type = depth > 8 ? GLES30.GL_UNSIGNED_SHORT : GLES30.GL_UNSIGNED_BYTE;
        }

        boolean allocate = (fw != texW || fh != texH || depth != texBitDepth);
        try {
            uploadPlane(0, fw, fh, frame.strideY(), bytesPerSample, internalFmt, fmt, type, frame.planeY(), allocate);
            uploadPlane(1, uvw, uvh, frame.strideU(), bytesPerSample, internalFmt, fmt, type, frame.planeU(), allocate);
            uploadPlane(2, uvw, uvh, frame.strideV(), bytesPerSample, internalFmt, fmt, type, frame.planeV(), allocate);
        } finally {
            // OpenGL ES finishes reading client memory before glTexSubImage2D returns:
            // return AVFrame to FFmpeg immediately so decoding never stalls on swap.
            frame.release();
        }
        if (closed) return;
        texW = fw;
        texH = fh;
        texBitDepth = depth;

        if (vw != lastViewportW || vh != lastViewportH) {
            GLES30.glViewport(0, 0, vw, vh);
            lastViewportW = vw;
            lastViewportH = vh;
        }

        if (useNorm16) {
            GLES30.glUniform1f(uScale, depth > 8 ? 65535.0f : 255.0f);
        } else {
            GLES30.glUniform2f(uYSize, fw, fh);
            GLES30.glUniform2f(uUvSize, uvw, uvh);
        }

        float yOffset, yDiv, cOffset, cDiv;
        if (depth == 10) {
            if (full) {
                yOffset = 0f; yDiv = 1023f; cOffset = 512f; cDiv = 1023f;
            } else {
                yOffset = 64f; yDiv = 876f; cOffset = 512f; cDiv = 896f;
            }
        } else if (depth == 12) {
            if (full) {
                yOffset = 0f; yDiv = 4095f; cOffset = 2048f; cDiv = 4095f;
            } else {
                yOffset = 256f; yDiv = 3504f; cOffset = 2048f; cDiv = 3584f;
            }
        } else {
            if (full) {
                yOffset = 0f; yDiv = 255f; cOffset = 128f; cDiv = 255f;
            } else {
                yOffset = 16f; yDiv = 219f; cOffset = 128f; cDiv = 224f;
            }
        }
        GLES30.glUniform1f(uYOffset, yOffset);
        GLES30.glUniform1f(uYDiv, yDiv);
        GLES30.glUniform1f(uCOffset, cOffset);
        GLES30.glUniform1f(uCDiv, cDiv);

        GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4);
        if (!sent) {
            check(GLES20.glGetError() == GLES20.GL_NO_ERROR, "dessin");
        }
        if (closed) return;
        if (ptsNs > 0) {
            EGLExt.eglPresentationTimeANDROID(display, window, ptsNs);
        }
        check(EGL14.eglSwapBuffers(display, window), "swap");
        sample(decodeNs, started);
        if (!sent) {
            sent = true;
            String mode = useNorm16 ? "YUV10(R16)" : "YUV10(R16UI)";
            main.post(() -> {
                if (!closed && listener != null) {
                    listener.onFirstFrame("F • ffvp9 " + mode + " → RGB16 • BT.2020 PQ");
                }
            });
        }
    }

    private void fail(String why) {
        if (closed) {
            return;
        }
        String message = why != null ? why : "erreur GL";
        main.post(() -> {
            if (!closed && listener != null) {
                listener.onFailure(message);
            }
        });
    }

    private final java.util.concurrent.CountDownLatch detached = new java.util.concurrent.CountDownLatch(1);
    private Runnable onDetached;
    private boolean finished;

    // Main thread only. The GL thread never waits for the UI.
    void release(Runnable afterDetach) {
        if (finished) {
            main.post(afterDetach);
            return;
        }
        onDetached = afterDetach;
        stopGl();
    }

    private void stopGl() {
        if (closed) return;
        closed = true;
        Frame leftover;
        synchronized (frameLock) {
            leftover = pendingFrame;
            pendingFrame = null;
        }
        if (leftover != null) {
            leftover.release();
        }
        gl.post(() -> {
            try {
                disposeEgl();
            } catch (RuntimeException error) {
                android.util.Log.w("ShieldFFVP9", "EGL teardown", error);
            } finally {
                detached.countDown();
                main.post(() -> {
                    finished = true;
                    view.getHolder().removeCallback(this);
                    if (onDetached != null) onDetached.run();
                    onDetached = null;
                });
                thread.quitSafely();
            }
        });
    }

    private void disposeEgl() {
        ready = false;
        // The unshared context owns the textures and program. Never bind a
        // disappearing window again just to delete its resources.
        if (display != EGL14.EGL_NO_DISPLAY) {
            EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT);
            if (window != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(display, window);
            if (context != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(display, context);
            EGL14.eglTerminate(display);
        }
        EGL14.eglReleaseThread();
    }
}
