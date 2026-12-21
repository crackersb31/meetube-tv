// MeeTube TV's own video layer: a video the page hands over (src/youtube/android/native.ts) plays in Android's
// player (Media3) on a SurfaceView under the web view, which is see-through where the page leaves the picture open:
// a layer of its own that the TV's hardware puts on the screen, as the official app's, where a web view's <video>
// is drawn by the GPU into the page (no TV but a few gives a web view a video layer: 4K and 60 fps stutter there).
// The page keeps every screen, key and sign; it asks by window.MeeTubeVideo (the Bridge below) and hears the player's
// state by MeeTubeNative.take, at every change and each second while it plays or loads.
// A video's formats are described to the player as files with their index (Sent) and fetched as YouTube's players
// fetch them: a guest's by their addresses, in pieces (Ranged), the account's from its SABR session (Sabr, SabrSource).
// A live stream is described by an index that moves with its head (Numbered), its segments fetched one by one
// (Segments) and their times put on the player's scale (Rebased).
// With no video loaded the layer is gone and the web view opaque: the app's window is then as without it. The player
// is made a moment after the app's start, on a thread of its own (the first video does not wait for it), and keeps
// its decoders between videos while the app shows (the next one starts on them), letting them go as the app leaves
// the screen or the web view's own player is to play.

package io.yash.meetube.tv;
import android.opengl.EGL14;
import android.opengl.GLES20;

import android.app.Activity;
import android.content.Context;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Base64;
import android.view.SurfaceView;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.JavascriptInterface;
import android.webkit.WebView;
import android.widget.FrameLayout;

import androidx.media3.common.AudioAttributes;
import androidx.media3.common.C;
import androidx.media3.common.MediaItem;
import androidx.media3.common.Timeline;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.PlaybackParameters;
import androidx.media3.common.Player;
import androidx.media3.common.VideoSize;
import androidx.media3.datasource.DataSource;
import androidx.media3.datasource.HttpDataSource;
import androidx.media3.datasource.okhttp.OkHttpDataSource;
import androidx.media3.exoplayer.DecoderCounters;
import androidx.media3.common.audio.AudioProcessor;
import androidx.media3.exoplayer.DefaultRenderersFactory;
import androidx.media3.exoplayer.audio.AudioSink;
import androidx.media3.exoplayer.audio.DefaultAudioSink;
import androidx.media3.exoplayer.audio.DefaultAudioTrackBufferSizeProvider;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.analytics.AnalyticsListener;
import androidx.media3.exoplayer.dash.DashMediaSource;
import androidx.media3.exoplayer.dash.DefaultDashChunkSource;
import androidx.media3.exoplayer.hls.HlsMediaSource;
import androidx.media3.exoplayer.drm.DefaultDrmSessionManager;
import androidx.media3.exoplayer.drm.ExoMediaDrm;
import androidx.media3.exoplayer.drm.FrameworkMediaDrm;
import androidx.media3.exoplayer.drm.UnsupportedDrmException;
import androidx.media3.exoplayer.mediacodec.MediaCodecUtil;
import androidx.media3.exoplayer.source.LoadEventInfo;
import androidx.media3.exoplayer.source.MediaLoadData;
import androidx.media3.exoplayer.source.chunk.BundledChunkExtractor;
import androidx.media3.exoplayer.source.chunk.ChunkExtractor;
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy;
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy;
import androidx.media3.extractor.ChunkIndex;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

public final class NativeVideo implements MainActivity.Extra, Ranged.Table {
    /** The page's layout is this wide (its box for the picture is in these units) */
    private static final float LAYOUT_WIDTH = 1280f;
    /** The player's state is told this often while it plays or loads (ms) */
    private static final long REPORT_MS = 1000;
    /** The player is made this long after the app's start (ms: past the first screen's own work), once the page has
     * said hello: where its script takes no video from the shell (a web view before Chrome 55), or the page is not
     * given the player (Android before 7.0), none is made */
    private static final long MAKE_MS = 2500;
    /** A request that fails is tried again, RETRY_MS later for each time it has failed (RETRY_MOST_MS at most), for
     * as long as the picture has media to play; with none left, its RETRIES-th failure on is the player's (as the
     * page's own engines: player/engine.ts RETRIES) */
    private static final int RETRIES = 3;
    private static final long RETRY_MS = 500;
    private static final long RETRY_MOST_MS = 3000;
    /** Cap on the sound card buffer: a new one is made on every seek and sound starts only once it is full (issue #36) */
    private static final int PCM_BUFFER_US = 150_000;
    private static final SecureRandom RANDOM = new SecureRandom();
    /** A licence the page is asked for is waited for this long (ms): two requests to YouTube's licence service */
    private static final long LICENCE_MS = 20000;

    private WebView web;
    private final Handler main = new Handler(Looper.getMainLooper());
    /** What the app's own page gets as it says hello, and gives back with every call that names an address to
     * fetch: the web view gives the Bridge to every frame, youtube.com's too, which cannot read the page's */
    private final String key = Long.toHexString(new SecureRandom().nextLong()) + Long.toHexString(new SecureRandom().nextLong());
    /** Under the web view while a video is loaded: black (the bars beside a picture of another shape), the picture,
     * and black over it while it is not to show */
    private FrameLayout back;
    private SurfaceView surface;
    private View curtain;
    /** The player (built: on any thread, once; wired to the app's thread and its layers at the first video) */
    private volatile ExoPlayer player;
    private Picker picker;
    /** The equalizer and spatial sound the page has chosen (the page's calls effects and presets) */
    private final Effects effects = new Effects();
    private Loading loading;
    private DataSource.Factory requests;
    /** Plain requests, for a live stream YouTube gives as HLS alone (hls) */
    private DataSource.Factory plain;
    /** The load is such a stream: the page's times are on its period's scale, which stays put as its window moves on
     * (hlsShiftMs: where the window starts on it) */
    private boolean hls;
    private String agent;
    private boolean wired;
    /** The app's window is gone: no player is made any more */
    private boolean gone;
    /** The player keeps its decoders while it rests (not once the app is off the screen, nor while the web view's own
     * player or YouTube's own app has the videos) */
    private boolean keeping;
    private static final boolean SHIELD_HDR = BuildConfig.APPLICATION_ID.endsWith(".shieldhdr");
    // Updated on the main thread before prepare, read by Media3's playback thread.
    private volatile boolean shieldHdrTrack;
    private volatile boolean shieldFfvp9Track;
    private ShieldVp9Renderer shieldVp9Renderer;
    private volatile ShieldPqGl directPq;
    private String fallbackReason = "";
    private float directFps;
    private long watchEpoch;
    private void recoverDirect(ShieldPqGl expected, String reason) {
        if (gone || load == 0 || expected == null || directPq != expected) return;
        android.util.Log.w("ShieldFFVP9", "Recovering F -> E: " + reason + " " + expected.timing);
        web.getContext().getSharedPreferences("shield_playback", Context.MODE_PRIVATE).edit()
                .putString("lastStop", "F → E • " + reason + " • EGL " + expected.swaps + " images\n" + expected.timing).apply();
        long at = Math.max(0, player.getCurrentPosition());
        shieldFfvp9Track = false;
        player.stop();
        stopPq();
        fallbackReason = " • F → E (" + reason + ")";
        decoder = null;
        decoderTold = false;
        shieldOutput = "";
        startPq(directFps, width, height);
        if (live == null) player.seekTo(at);
        player.prepare();
        tell();
    }

    // Independent of the UI and GL loop. Save only method names and counters
    // locally, never the stream address, video ID, titles or account.
    private void monitorDirect(ShieldPqGl target) {
        android.content.SharedPreferences prefs = web.getContext()
                .getSharedPreferences("shield_playback", Context.MODE_PRIVATE);
        new Thread(() -> {
            while (directPq == target) {
                CountDownLatch ping = new CountDownLatch(1);
                if (!main.post(ping::countDown)) return;
                try {
                    if (!ping.await(7, TimeUnit.SECONDS) && directPq == target) {
                        StringBuilder trace = new StringBuilder("Interface sans réponse 7 s • F • EGL ")
                                .append(target.swaps).append(" images");
                        int count = 0;
                        for (StackTraceElement e : main.getLooper().getThread().getStackTrace()) {
                            String name = e.getClassName();
                            trace.append("\n").append(name.substring(name.lastIndexOf('.') + 1))
                                    .append('.').append(e.getMethodName()).append(" L").append(e.getLineNumber());
                            if (++count == 4) break;
                        }
                        prefs.edit().putString("lastStop", trace.toString()).commit();
                        return;
                    }
                    Thread.sleep(2500);
                } catch (InterruptedException done) { return; }
            }
        }, "Shield-UI-watch").start();
        main.postDelayed(new Runnable() {
            long last = -1, since, epoch;
            @Override public void run() {
                if (gone || directPq != target || load == 0) return;
                long now = SystemClock.uptimeMillis();
                long count = target.swaps;
                boolean running = player.isPlaying() || (player.getPlayWhenReady()
                        && player.getPlaybackState() == Player.STATE_BUFFERING
                        && player.getPlaybackSuppressionReason() == Player.PLAYBACK_SUPPRESSION_REASON_NONE
                        && player.getTotalBufferedDuration() > 5000);
                if (!running || last != count || epoch != watchEpoch) {
                    since = now;
                    last = count;
                    epoch = watchEpoch;
                } else if (now - since >= 12000) {
                    recoverDirect(target, "12 s sans image");
                    return;
                }
                main.postDelayed(this, 1000);
            }
        }, 1000);
    }
    // Decoder output reported by Media3, not the input Format or an HDMI measurement.
    // Independent producer/consumer pair: Media3 -> external texture -> PQ window.
    private PqVideo pq;
    private String pqNote = "";

    private int[] displayBounds() {
        int maxW = 3840;
        int maxH = 2160;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && web != null) {
            android.view.Display display = web.getDisplay();
            if (display == null && web.getContext() instanceof Activity) {
                @SuppressWarnings("deprecation")
                android.view.Display fallback = ((Activity) web.getContext()).getWindowManager().getDefaultDisplay();
                display = fallback;
            }
            if (display != null) {
                android.view.Display.Mode mode = display.getMode();
                if (mode != null && mode.getPhysicalWidth() > 0 && mode.getPhysicalHeight() > 0) {
                    maxW = mode.getPhysicalWidth();
                    maxH = mode.getPhysicalHeight();
                }
            }
        }
        return new int[] { maxW, maxH };
    }

    private final class PqVideo implements android.view.SurfaceHolder.Callback {
        final SurfaceView view = new SurfaceView(web.getContext());
        final android.os.HandlerThread thread = new android.os.HandlerThread("Shield-PQ-video");
        final Handler gl;
        final float[] matrix = new float[16];
        final java.nio.FloatBuffer quad = java.nio.ByteBuffer.allocateDirect(32)
                .order(java.nio.ByteOrder.nativeOrder()).asFloatBuffer();
        android.opengl.EGLDisplay display = EGL14.EGL_NO_DISPLAY;
        android.opengl.EGLSurface window = EGL14.EGL_NO_SURFACE;
        android.opengl.EGLContext context = EGL14.EGL_NO_CONTEXT;
        android.graphics.SurfaceTexture texture;
        android.view.Surface input;
        volatile boolean closed;
        volatile boolean sent;
        int program, transform, sampler, position;
        volatile int targetWidth, targetHeight;
        volatile int fixedWidth, fixedHeight;
        int lastWidth, lastHeight;
        final float fps;
        final int maxWidth, maxHeight;
        void hint() {
            if (android.os.Build.VERSION.SDK_INT >= 30 && fps > 0 && !closed) {
                try {
                    view.getHolder().getSurface().setFrameRate(fps, android.view.Surface.FRAME_RATE_COMPATIBILITY_FIXED_SOURCE);
                } catch (RuntimeException ignored) { /* Optional display hint. */ }
            }
        }
        void updateFixedSize(int videoW, int videoH) {
            if (closed || videoW <= 0 || videoH <= 0) return;
            int sw = videoW, sh = videoH;
            if (maxWidth > 0 && maxHeight > 0 && (sw > maxWidth || sh > maxHeight)) {
                float scale = Math.min((float) maxWidth / sw, (float) maxHeight / sh);
                sw = Math.max(2, Math.round(sw * scale) & ~1);
                sh = Math.max(2, Math.round(sh * scale) & ~1);
            }
            if (sw == fixedWidth && sh == fixedHeight) return;
            fixedWidth = sw;
            fixedHeight = sh;
            int fw = sw, fh = sh;
            main.post(() -> {
                if (!closed) {
                    try { view.getHolder().setFixedSize(fw, fh); }
                    catch (RuntimeException ignored) {}
                }
            });
        }
        PqVideo(float fps, int maxWidth, int maxHeight) {
            this.fps = fps;
            this.maxWidth = maxWidth;
            this.maxHeight = maxHeight;
            thread.start();
            gl = new Handler(thread.getLooper());
            quad.put(new float[]{-1,-1,1,-1,-1,1,1,1}).position(0);
            view.getHolder().addCallback(this);
        }
        void check(boolean ok, String phase) {
            if (!ok) throw new IllegalStateException(phase + " EGL " + Integer.toHexString(EGL14.eglGetError()));
        }
        int shader(int type, String src) {
            int id = GLES20.glCreateShader(type);
            GLES20.glShaderSource(id,src);
            GLES20.glCompileShader(id);
            int[] status = new int[1];
            GLES20.glGetShaderiv(id,GLES20.GL_COMPILE_STATUS,status,0);
            check(status[0]!=0,"shader");
            return id;
        }
        @Override public void surfaceCreated(android.view.SurfaceHolder h) {
            android.view.Surface target = h.getSurface();
            gl.post(() -> {
                if (closed) return;
                try { init(target); } catch (RuntimeException ex) { fail(ex.getMessage()); }
            });
        }
        @Override public void surfaceChanged(android.view.SurfaceHolder h,int f,int w,int height) {
            targetWidth=w;
            targetHeight=height;
            hint();
        }
        @Override public void surfaceDestroyed(android.view.SurfaceHolder h) { fail("surface fermée"); }
        void init(android.view.Surface target) {
            display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY);
            int[] n = new int[2];
            check(EGL14.eglInitialize(display,n,0,n,1),"init");
            check(EGL14.eglGetConfigs(display,null,0,0,n,0),"configs");
            android.opengl.EGLConfig[] list = new android.opengl.EGLConfig[n[0]];
            check(EGL14.eglGetConfigs(display,list,0,list.length,n,0),"liste");
            for (android.opengl.EGLConfig c : list) {
                if (closed) return;
                if (c == null || !attr(c,EGL14.EGL_NATIVE_VISUAL_ID,22)
                        || !attr(c,EGL14.EGL_RED_SIZE,16) || !attr(c,EGL14.EGL_GREEN_SIZE,16)
                        || !attr(c,EGL14.EGL_BLUE_SIZE,16)) continue;
                if (!EGL14.eglGetConfigAttrib(display,c,EGL14.EGL_SURFACE_TYPE,n,0)
                        || (n[0]&EGL14.EGL_WINDOW_BIT)==0) continue;
                context = EGL14.eglCreateContext(display,c,EGL14.EGL_NO_CONTEXT,
                        new int[]{EGL14.EGL_CONTEXT_CLIENT_VERSION,2,EGL14.EGL_NONE},0);
                if (context==EGL14.EGL_NO_CONTEXT) continue;
                window = EGL14.eglCreateWindowSurface(display,c,target,new int[]{0x309D,0x3340,EGL14.EGL_NONE},0);
                if (window!=EGL14.EGL_NO_SURFACE) break;
                EGL14.eglDestroyContext(display,context);
                context=EGL14.EGL_NO_CONTEXT;
            }
            check(window!=EGL14.EGL_NO_SURFACE,"RGB16");
            check(EGL14.eglMakeCurrent(display,window,window,context),"context");
            check(EGL14.eglQuerySurface(display,window,0x309D,n,0) && n[0]==0x3340,"PQ");
            program=GLES20.glCreateProgram();
            GLES20.glAttachShader(program,shader(GLES20.GL_VERTEX_SHADER,
                    "attribute vec2 p; uniform mat4 m; varying highp vec2 uv; void main(){ gl_Position=vec4(p,0.,1.); uv=(m*vec4((p+1.)*.5,0.,1.)).xy; }"));
            // Android 11 SoftwareRenderer packs Planar16 BT.2020 PQ as Y410 in
            // RGBA1010102. The external texture exposes Cb, Y', Cr in R,G,B.
            // Expand limited-range 10-bit codes before the BT.2020 NCL inverse.
            // Keep PQ encoding: EGL already labels the resulting RGB as PQ.
            GLES20.glAttachShader(program,shader(GLES20.GL_FRAGMENT_SHADER,
                    "#extension GL_OES_EGL_image_external : require\nprecision highp float; varying highp vec2 uv; uniform highp samplerExternalOES tex; void main(){"
                    + "vec3 code = texture2D(tex,uv).rgb * 1023.0;"
                    + "float y = (code.g - 64.0) / 876.0;"
                    + "float cb = (code.r - 512.0) / 896.0;"
                    + "float cr = (code.b - 512.0) / 896.0;"
                    + "vec3 rgb = vec3(y + 1.4746 * cr, y - 0.164553127 * cb - 0.571353127 * cr, y + 1.8814 * cb);"
                    + "gl_FragColor = vec4(clamp(rgb,0.0,1.0),1.0); }"));
            GLES20.glLinkProgram(program);
            GLES20.glGetProgramiv(program,GLES20.GL_LINK_STATUS,n,0);
            check(n[0]!=0,"link");
            GLES20.glUseProgram(program);
            position=GLES20.glGetAttribLocation(program,"p");
            transform=GLES20.glGetUniformLocation(program,"m");
            sampler=GLES20.glGetUniformLocation(program,"tex");
            GLES20.glUniform1i(sampler,0);
            GLES20.glEnableVertexAttribArray(position);
            GLES20.glVertexAttribPointer(position,2,GLES20.GL_FLOAT,false,0,quad);
            GLES20.glGenTextures(1,n,0);
            int external=android.opengl.GLES11Ext.GL_TEXTURE_EXTERNAL_OES;
            GLES20.glBindTexture(external,n[0]);
            GLES20.glTexParameteri(external,GLES20.GL_TEXTURE_MIN_FILTER,GLES20.GL_LINEAR);
            GLES20.glTexParameteri(external,GLES20.GL_TEXTURE_MAG_FILTER,GLES20.GL_LINEAR);
            GLES20.glTexParameteri(external,GLES20.GL_TEXTURE_WRAP_S,GLES20.GL_CLAMP_TO_EDGE);
            GLES20.glTexParameteri(external,GLES20.GL_TEXTURE_WRAP_T,GLES20.GL_CLAMP_TO_EDGE);
            texture=new android.graphics.SurfaceTexture(n[0]);
            input=new android.view.Surface(texture);
            texture.setOnFrameAvailableListener(t -> {
                if (closed) return;
                try {
                    t.updateTexImage();
                    t.getTransformMatrix(matrix);
                    GLES20.glUniformMatrix4fv(transform,1,false,matrix,0);
                    int w=targetWidth, h=targetHeight;
                    if (w<=0 || h<=0) return;
                    if (w!=lastWidth || h!=lastHeight) {
                        GLES20.glViewport(0,0,w,h);
                        lastWidth=w;
                        lastHeight=h;
                    }
                    GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP,0,4);
                    if (!sent) check(GLES20.glGetError()==0,"dessin");
                    long ts = t.getTimestamp();
                    if (ts > 0) android.opengl.EGLExt.eglPresentationTimeANDROID(display, window, ts);
                    check(EGL14.eglSwapBuffers(display,window),"swap");
                    if (!sent) {
                        sent=true;
                        main.post(() -> {
                            if (pq!=this || gone) return;
                            pqNote="E • Y410 → RGB16 • BT.2020 PQ";
                            decoderTold=false;
                            tell();
                        });
                    }
                } catch (RuntimeException ex) { fail(ex.getMessage()); }
            },gl);
            main.post(() -> {
                if (pq!=this || gone || closed) return;
                try { player.setVideoSurface(input); }
                catch (RuntimeException e) { fail("connexion"); }
            });
        }
        boolean attr(android.opengl.EGLConfig c,int key,int value) {
            int[] result=new int[1];
            return EGL14.eglGetConfigAttrib(display,c,key,result,0) && result[0]==value;
        }
        void fail(String why) {
            if (closed) return;
            main.post(() -> {
                if (pq!=this || gone) return;
                stopPq();
                pqNote="C • échec E : " + why;
                decoderTold=false;
                tell();
            });
        }
        void release() {
            closed=true;
            view.getHolder().removeCallback(this);
            gl.post(() -> {
                if (input!=null) input.release();
                if (texture!=null) texture.release();
                if (display!=EGL14.EGL_NO_DISPLAY) {
                    EGL14.eglMakeCurrent(display,EGL14.EGL_NO_SURFACE,EGL14.EGL_NO_SURFACE,EGL14.EGL_NO_CONTEXT);
                    if (window!=EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(display,window);
                    if (context!=EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(display,context);
                    EGL14.eglTerminate(display);
                }
                EGL14.eglReleaseThread();
                thread.quitSafely();
            });
        }
    }

    private int closingDirect;

    private void stopDirectPq() {
        ShieldPqGl old = directPq;
        directPq = null;
        if (old == null) return;
        if (player != null && shieldVp9Renderer != null) {
            player.createMessage(shieldVp9Renderer)
                    .setType(ShieldVp9Renderer.MSG_SET_DIRECT_PQ)
                    .setPayload(null)
                    .send();
        }
        if (!gone && player != null) {
            surface.setVisibility(View.VISIBLE);
            player.setVideoSurfaceView(surface);
        }
        closingDirect++;
        old.release(() -> {
            closingDirect--;
            if (back == null) return;
            if (old.view.getParent() == back) back.removeView(old.view);
            // A new video or preview may already be using the same parent.
            if (!gone && load == 0 && closingDirect == 0) back.setVisibility(View.GONE);
        });
    }

    private void startDirectPq(float fps, int videoW, int videoH) {
        int[] bounds = displayBounds();
        ShieldPqGl[] box = new ShieldPqGl[1];
        ShieldPqGl next = new ShieldPqGl(web.getContext(), fps, bounds[0], bounds[1], new ShieldPqGl.Listener() {
            @Override
            public void onFirstFrame(String note) {
                if (directPq != box[0] || gone) return;
                pqNote = note;
                decoderTold = false;
                tell();
            }

            @Override
            public void onFailure(String reason) {
                if (directPq != box[0] || gone) return;
                recoverDirect(box[0], reason);
            }
        });
        box[0] = next;
        directPq = next;
        pqNote = "F • ffvp9 initialisation";
        directFps = fps;
        monitorDirect(next);
        if (videoW > 0 && videoH > 0) {
            next.updateFixedSize(videoW, videoH);
        }
        player.clearVideoSurfaceView(surface);
        surface.setVisibility(View.INVISIBLE);
        back.addView(next.view, 1, new FrameLayout.LayoutParams((FrameLayout.LayoutParams) surface.getLayoutParams()));
        if (shieldVp9Renderer != null) {
            androidx.media3.exoplayer.video.VideoDecoderOutputBufferRenderer sink = outputBuffer -> {
                if (outputBuffer instanceof ShieldVp9Decoder.OutputBuffer) {
                    ((ShieldVp9Decoder.OutputBuffer) outputBuffer).inGl = true;
                    next.submitFrame((ShieldVp9Decoder.OutputBuffer) outputBuffer, System.nanoTime());
                } else {
                    outputBuffer.release();
                }
            };
            player.createMessage(shieldVp9Renderer)
                    .setType(ShieldVp9Renderer.MSG_SET_DIRECT_PQ)
                    .setPayload(sink)
                    .send();
        }
    }

    private void stopPq() {
        stopDirectPq();
        PqVideo old=pq;
        pq=null;
        pqNote="";
        if (old==null) return;
        if (!gone && player!=null) {
            surface.setVisibility(View.VISIBLE);
            player.setVideoSurfaceView(surface);
        }
        old.release();
        back.removeView(old.view);
    }

    private void startPq(float fps, int videoW, int videoH) {
        int[] bounds = displayBounds();
        PqVideo next=new PqVideo(fps, bounds[0], bounds[1]);
        pq=next;
        pqNote="E • initialisation";
        main.postDelayed(() -> {
            if (pq == next && !next.sent && !gone) next.fail("aucune image en 12 s");
        }, 12000);
        if (videoW > 0 && videoH > 0) next.updateFixedSize(videoW, videoH);
        player.clearVideoSurfaceView(surface);
        surface.setVisibility(View.INVISIBLE);
        back.addView(next.view,1,new FrameLayout.LayoutParams((FrameLayout.LayoutParams)surface.getLayoutParams()));
    }

    private int renderTrial;
    private int originalWindowMode;
    private String holderFormat = "?";

    // A holder callback describes the requested surface, never the HDMI signal.
    private void selectTrial(boolean hdr) {
        if (!SHIELD_HDR || android.os.Build.VERSION.SDK_INT < 26 || surface == null
                || !(web.getContext() instanceof MainActivity)) return;
        MainActivity host = (MainActivity) web.getContext();
        int next = hdr && host.shieldRenderMode == 2 ? 2 : 0;
        if (next == renderTrial) return;
        android.view.Window window = host.getWindow();
        try {
            if (renderTrial == 0) originalWindowMode = window.getColorMode();
            // Keep the original SurfaceView throughout. The Shield showed black video
            // when the holder was forced to RGBA1010102, with or without window HDR.
            window.setColorMode(next == 2 ? android.content.pm.ActivityInfo.COLOR_MODE_HDR : originalWindowMode);
            renderTrial = next;
        } catch (RuntimeException rejected) {
            host.shieldRenderMode = renderTrial = 0;
            android.util.Log.w("ShieldHDR", "Display trial rejected", rejected);
            try { window.setColorMode(originalWindowMode); } catch (RuntimeException ignored) {}
        }
    }

    private String trialStatus() {
        if (!pqNote.isEmpty()) return "V14 " + pqNote + fallbackReason;
        return "V14 " + (renderTrial == 2 ? "D" : "C")
                + " • SurfaceView " + holderFormat + " • fenêtre HDR demandée " + (renderTrial == 2 ? "oui" : "non");
    }

    private String shieldOutput = "";
    private static String outputField(android.media.MediaFormat out, String key) {
        try {
            if (out != null && out.containsKey(key)) return Integer.toString(out.getInteger(key));
        } catch (RuntimeException ignored) { /* vendor field with another type */ }
        return "?";
    }

    private static String describeOutput(android.media.MediaFormat out) {
        if (out == null) return "V5 sortie codec inconnue";
        String space = outputField(out, "color-standard");
        if ("6".equals(space)) space = "BT.2020";
        else if ("1".equals(space)) space = "BT.709";
        else if ("2".equals(space) || "4".equals(space)) space = "BT.601";
        String transfer = outputField(out, "color-transfer");
        if ("6".equals(transfer)) transfer = "PQ";
        else if ("7".equals(transfer)) transfer = "HLG";
        else if ("3".equals(transfer)) transfer = "SDR";
        String range = outputField(out, "color-range");
        if ("1".equals(range)) range = "plein";
        else if ("2".equals(range)) range = "limité";
        String pixel = outputField(out, "color-format");
        String depth = outputField(out, "bit-depth");
        if ("2135032171".equals(pixel)) pixel = "YUV420Planar16";
        if ("54".equals(pixel)) {
            pixel = "P010";
            if ("?".equals(depth)) depth = "10";
        } else if ("2130708361".equals(pixel)) pixel = "Surface";
        else if ("2135033992".equals(pixel)) pixel = "YUV420Flexible";
        else if ("19".equals(pixel)) pixel = "I420";
        else if ("21".equals(pixel)) pixel = "YUV420SP";
        return "Codec: espace=" + space + " transfert=" + transfer + " " + range
                + " " + depth + "b " + pixel + " HDR-static " + (out.containsKey("hdr-static-info") ? "clé présente" : "?");
    }

    private void watchOutput(int generation) {
        player.setVideoFrameMetadataListener(new androidx.media3.exoplayer.video.VideoFrameMetadataListener() {
            private android.media.MediaFormat previous;
            private boolean seen;
            @Override
            public void onVideoFrameAboutToBeRendered(long pts, long releaseNs,
                    androidx.media3.common.Format input, android.media.MediaFormat output) {
                if (load != generation || (seen && output == previous)) return;
                previous = output;
                seen = true;
                String description = (output == null && directPq != null)
                        ? "Codec: ffvp9 BT.2020 PQ 10b YUV420P10LE (GLES3 direct)"
                        : describeOutput(output);
                main.post(() -> {
                    if (generation == load && load != 0 && !gone && !description.equals(shieldOutput)) {
                        shieldOutput = description;
                        decoderTold = false;
                        tell();
                    }
                });
            }
        });
    }



    /** The video loaded: the page's number for the load (0: none), its formats */
    private volatile int load;
    private volatile List<Sent> videos = Collections.emptyList();
    private volatile List<Sent> audios = Collections.emptyList();
    /** Its SABR session where its streams come that way (the account's; null: a guest's, by their addresses) */
    private Sabr session;
    /** A live stream's segments by SABR (null: a video, or a live stream by its formats' addresses) */
    private SabrLive liveSession;
    /** A copy-protected video's pieces (null: none), and whether its formats' indexes are still being read (the player
     * has nothing loaded then, and would report the empty playlist as ended: told as loading) */
    private Otf otf;
    private boolean indexing;
    /** Where such a video starts (ms): the position told while its indexes are read */
    private long indexingAtMs;
    /** Android's key system (Widevine): made at the first such video beside its indexes (its service starts when it is
     * first asked for: 1.7 s of a start on the emulator) and kept for the app's run, as the page's MediaKeys on webOS
     * (keys.ts); each video's key sessions are its own (null: none made yet) */
    private volatile FrameworkMediaDrm keySystem;
    /** (its own lock: making it takes the service's start, which the player's own, build and destroy, must not wait for) */
    private final Object keySystemLock = new Object();
    /** The licences asked of the page and not answered yet, by their number (askLicence) */
    private final Map<Integer, Answer> answers = new ConcurrentHashMap<>();
    private final AtomicInteger asks = new AtomicInteger();
    /** A live stream's index (null: a video), and whether the player was stood at the end of one that has ended */
    private Numbered live;
    private boolean playedOut;
    /** The last of the page's play, pause and seek that ran (its count of them), and whether a seek was among them */
    private int done;
    private boolean sought;
    /** The picture's size, and its box and whether it shows as the page has it */
    private int width;
    private int height;
    private double boxLeft;
    private double boxTop;
    private double boxWidth = LAYOUT_WIDTH;
    private double boxHeight = 720;
    private boolean shown;
    /** The app is in the picture-in-picture window: the picture's layer is over the page and fills the window */
    private boolean pipped;
    /** The picture takes the box's shape, not fitted in it (the page's Zoom › Stretch) */
    private boolean stretched;
    /** What the next report tells once: a failure, the video's keyframes, the video requests done (bytes and ms) */
    private String failure;
    private String failureText;
    /** A request was refused for its address (told once for the addresses it has: the page renews them in place) */
    private boolean stale;
    private boolean staleTold;
    private long[] starts;
    /** The video decoder the player holds, by the device's name for it (null: none), and whether this load's reports
     * have told it (Stats for nerds: the next video plays on it too, with no new one made) */
    private String decoder;
    private boolean decoderTold;
    private final List<long[]> downloads = new ArrayList<>();
    /** A start's steps for the page's play log, each with its ms since the load was asked, until its first picture
     * (null: told, or none): where a slow start's time went */
    private StringBuilder steps;
    private long began;

    private final Runnable report = this::send;
    /** When the player is to be made (uptime ms; 0: asked for already) */
    private long makeAt;

    @Override
    public void attach(WebView web) {
        this.web = web;
        // As the page's own requests name the app (YouTube serves a client by it)
        agent = web.getSettings().getUserAgentString();
        // (Android before 7.0 is not given the player: on the emulator's Android 6.0, web view 44, a video in a box (a
        // tile's preview, a channel's header) came out as noise where a full-screen one played; whether Android's or
        // the web view's doing is not known, so the page's script leaves such a web view out too (native.ts install).
        // The web view's own player plays everything there, as in the builds without this layer)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            web.addJavascriptInterface(new Bridge(), "MeeTubeVideo");
        }
        makeAt = SystemClock.uptimeMillis() + MAKE_MS;
        // (a debug build's test of a line whose IPv6 leads nowhere: an address in the app's file dead-first, tried
        // before every host's own, written by adb's run-as)
        if (BuildConfig.DEBUG) {
            Net.DeadFirst.from(new File(web.getContext().getFilesDir(), "dead-first"));
        }
    }

    /** The app is off the screen (the page stops its video too, and asks anew as it comes back): the video and the
     * decoders let go */
    @Override
    public void stop() {
        free();
    }

    /** A video plays on the whole screen, as the viewer's Home may take it into a small window (not a tile's preview,
     * nor a video that rests) */
    @Override
    public boolean pipReady() {
        return load != 0 && shown && boxWidth >= LAYOUT_WIDTH - 10 && boxHeight >= 710 && player != null && player.getPlayWhenReady();
    }

    @Override
    public boolean playing() {
        return load != 0 && player != null && player.getPlayWhenReady();
    }

    /** The video's shape for the small window (width, height) */
    @Override
    public int[] pipShape() {
        return width > 0 && height > 0 ? new int[] { width, height } : new int[] { 16, 9 };
    }

    /** The small window is there (on) or gone: the layer of the picture over the page, filling it, or under it again */
    @Override
    public void pip(boolean on) {
        pipped = on;
        if (back == null) {
            return;
        }
        if (on) {
            back.bringToFront();
        } else {
            web.bringToFront();
        }
        place();
    }

    /** The video let go (the page's stop): the layer gone, the web view opaque again; the decoders stay for the
     * next video */
    private void halt() {
        if (load == 0) {
            return;
        }
        load = 0;
        loading.held = false;
        main.removeCallbacks(report);
        player.stop();
        player.clearMediaItems();
        close();
        videos = audios = Collections.emptyList();
        stopPq();
        if (closingDirect == 0) back.setVisibility(View.GONE);
        selectTrial(false);
        MainActivity.opaque(web);
    }

    /** What the video before asked YouTube by is let go: its SABR session, a live stream's requests */
    private void close() {
        if (session != null) {
            session.close();
            session = null;
        }
        if (otf != null) {
            otf.close();
            otf = null;
        }
        indexing = false;
        // (a licence still waited for: no more)
        for (Answer answer : answers.values()) {
            answer.done.countDown();
        }
        if (live != null) {
            live.end(false);
            live = null;
        }
        liveSession = null;
    }

    /** The video and the decoders let go: the app is off the screen, or the web view's own player or YouTube's own
     * app is to play */
    private void free() {
        halt();
        if (keeping) {
            keeping = false;
            decoder = null;
            player.setForegroundMode(false);
        }
    }

    @Override
    public synchronized void destroy() {
        gone = true;
        main.removeCallbacksAndMessages(null);
        if (player != null) {
            player.release();
            player = null;
        }
        stopPq();
        effects.release();
        // (on a thread of its own: one being made holds its lock for the service's start)
        new Thread(() -> {
            synchronized (keySystemLock) {
                if (keySystem != null) {
                    keySystem.release();
                    keySystem = null;
                }
            }
        }, "meetube-keys-release").start();
    }

    /** The player itself, on whichever thread comes first (the one of its own a moment after the app's start, or the
     * app's at a video handed over before that), once. The decoders the device has are looked up with it, off the
     * first start's way */
    private synchronized void build() {
        if (player != null || gone) {
            return;
        }
        Activity activity = (Activity) web.getContext();
        picker = new Picker();
        loading = Loading.of(((android.app.ActivityManager) activity.getSystemService(Context.ACTIVITY_SERVICE)).getMemoryClass());
        // (by the layer's client: no data for Net.STALL_MS a stall, the next request to another of the video's
        // networks; a host's addresses tried at almost the same time)
        HttpDataSource.Factory http = new OkHttpDataSource.Factory(Net.client()).setUserAgent(agent);
        requests = () -> new Ranged(http.createDataSource(), this);
        plain = http;
        // (the audio chain with spatial sound at its start: the player's own speed and silence skipping come after it)
        DefaultRenderersFactory renderers = new DefaultRenderersFactory(activity) {
            @Override
            protected void buildVideoRenderers(
                    Context context,
                    int extensionRendererMode,
                    androidx.media3.exoplayer.mediacodec.MediaCodecSelector mediaCodecSelector,
                    boolean enableDecoderFallback,
                    Handler eventHandler,
                    androidx.media3.exoplayer.video.VideoRendererEventListener eventListener,
                    long allowedVideoJoiningTimeMs,
                    ArrayList<androidx.media3.exoplayer.Renderer> out) {
                if (SHIELD_HDR && ShieldVp9Decoder.isAvailable()) {
                    shieldVp9Renderer = new ShieldVp9Renderer(
                            allowedVideoJoiningTimeMs,
                            eventHandler,
                            eventListener,
                            DefaultRenderersFactory.MAX_DROPPED_VIDEO_FRAME_COUNT_TO_NOTIFY,
                            () -> shieldFfvp9Track,
                            4);
                    out.add(shieldVp9Renderer);
                }
                super.buildVideoRenderers(context, extensionRendererMode, mediaCodecSelector,
                        enableDecoderFallback, eventHandler, eventListener, allowedVideoJoiningTimeMs, out);
            }

            @Override
            protected AudioSink buildAudioSink(Context context, boolean floatOutput, boolean paramsPlayback) {
                return new DefaultAudioSink.Builder(context).setEnableFloatOutput(floatOutput)
                        .setEnableAudioTrackPlaybackParams(paramsPlayback)
                        .setAudioProcessors(new AudioProcessor[] { effects.spatial() })
                        .setAudioTrackBufferSizeProvider(new DefaultAudioTrackBufferSizeProvider.Builder()
                                .setMinPcmBufferDurationUs(PCM_BUFFER_US).setMaxPcmBufferDurationUs(PCM_BUFFER_US).build()).build();
            }
        };
        if (SHIELD_HDR) {
            renderers.setMediaCodecSelector((mime, secure, tunnel) -> {
                List<androidx.media3.exoplayer.mediacodec.MediaCodecInfo> available =
                        androidx.media3.exoplayer.mediacodec.MediaCodecSelector.DEFAULT
                                .getDecoderInfos(mime, secure, tunnel);
                if (!shieldHdrTrack && !secure && !tunnel && "video/x-vnd.on2.vp9".equals(mime)) {
                    for (androidx.media3.exoplayer.mediacodec.MediaCodecInfo candidate : available) {
                        if ("OMX.Nvidia.vp9.decode".equalsIgnoreCase(candidate.name)) {
                            List<androidx.media3.exoplayer.mediacodec.MediaCodecInfo> ordered =
                                    new java.util.ArrayList<>(available);
                            ordered.remove(candidate);
                            ordered.add(0, candidate);
                            return ordered;
                        }
                    }
                }
                if (shieldHdrTrack && !secure && !tunnel && "video/x-vnd.on2.vp9".equals(mime)) {
                    for (androidx.media3.exoplayer.mediacodec.MediaCodecInfo candidate : available) {
                        if ("OMX.google.vp9.decoder".equalsIgnoreCase(candidate.name)) {
                            return Collections.singletonList(candidate);
                        }
                    }
                }
                return available;
            });
        }
        ExoPlayer made = new ExoPlayer.Builder(activity, renderers.setEnableDecoderFallback(true))
                .setTrackSelector(picker).setLoadControl(loading).setLooper(Looper.getMainLooper()).setUsePlatformDiagnostics(false).build();
        for (String kind : new String[] { "video/x-vnd.on2.vp9", "video/avc", "video/av01", "audio/mp4a-latm", "audio/opus" }) {
            MediaCodecUtil.warmDecoderInfoCache(kind, false, false);
        }
        player = made;
    }

    /** The layers under the web view, and the player wired to them and to the reports, at the first video */
    private void make() {
        build();
        if (wired) {
            return;
        }
        wired = true;
        Activity activity = (Activity) web.getContext();
        back = new FrameLayout(activity);
        back.setBackgroundColor(Color.BLACK);
        surface = new SurfaceView(activity);
        if (SHIELD_HDR) surface.getHolder().addCallback(new android.view.SurfaceHolder.Callback() {
            @Override public void surfaceCreated(android.view.SurfaceHolder h) {}
            @Override public void surfaceDestroyed(android.view.SurfaceHolder h) { holderFormat = "?"; }
            @Override public void surfaceChanged(android.view.SurfaceHolder h, int format, int w, int height) {
                holderFormat = format == android.graphics.PixelFormat.RGBA_1010102 ? "RGBA1010102" : String.valueOf(format);
                decoderTold = false;
                if (!gone && load != 0) tell();
            }
        });
        curtain = new View(activity);
        curtain.setBackgroundColor(Color.BLACK);
        ViewGroup.LayoutParams whole = new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        back.addView(surface, new FrameLayout.LayoutParams(whole));
        back.addView(curtain, new FrameLayout.LayoutParams(whole));
        ((ViewGroup) web.getParent()).addView(back, 0, whole);
        // (placed anew as either changes size, the one laid out last having the size the place is taken from: into the
        // small window and out of it, where the picture stayed the window's size in the corner, issue #23)
        View.OnLayoutChangeListener resized = (v, l, t, r, b, ol, ot, or, ob) -> {
            if (r - l != or - ol || b - t != ob - ot) {
                place();
            }
        };
        back.addOnLayoutChangeListener(resized);
        web.addOnLayoutChangeListener(resized);
        player.setAudioAttributes(new AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(), true);
        player.setVideoSurfaceView(surface);
        // (on the app's thread, the player's: the equalizer goes onto its audio session)
        effects.session(player.getAudioSessionId());
        player.addListener(new Player.Listener() {
            @Override
            public void onAudioSessionIdChanged(int id) {
                effects.session(id);
            }

            @Override
            public void onPlaybackStateChanged(int state) {
                tell();
            }

            @Override
            public void onIsPlayingChanged(boolean playing) {
                watchEpoch++;
                tell();
            }

            @Override
            public void onIsLoadingChanged(boolean isLoading) {
                tell();
            }

            @Override
            public void onPlayWhenReadyChanged(boolean play, int reason) {
                tell();
            }

            @Override
            public void onPlaybackSuppressionReasonChanged(int reason) {
                tell();
            }

            @Override
            public void onPositionDiscontinuity(Player.PositionInfo from, Player.PositionInfo to, int reason) {
                watchEpoch++;
                tell();
            }

            @Override
            public void onVideoSizeChanged(VideoSize size) {
                if (size.width > 0 && size.height > 0) {
                    width = Math.round(size.width * size.pixelWidthHeightRatio);
                    height = size.height;
                    if (pq != null) pq.updateFixedSize(width, height);
                    if (directPq != null) directPq.updateFixedSize(width, height);
                    place();
                    tell();
                }
            }

            @Override
            public void onPlayerError(PlaybackException error) {
                loading.held = false;
                if (directPq != null && Net.cause(error, ShieldVp9Decoder.Vp9Exception.class) != null) {
                    ShieldPqGl failed = directPq;
                    main.post(() -> recoverDirect(failed, "erreur ffvp9"));
                    return;
                }
                if (pq != null || directPq != null) stopPq();
                if (renderTrial != 0) {
                    ((MainActivity) web.getContext()).shieldRenderMode = 0;
                    selectTrial(false);
                }
                failure = why(error);
                Throwable cause = error.getCause();
                failureText = error.getErrorCodeName() + (cause != null && cause.getMessage() != null ? ": " + cause.getMessage() : "");
                tell();
            }
        });
        player.addAnalyticsListener(new AnalyticsListener() {
            @Override
            public void onLoadCompleted(EventTime time, LoadEventInfo info, MediaLoadData data) {
                step((data.trackType == C.TRACK_TYPE_VIDEO ? "video" : "audio") + (data.dataType == C.DATA_TYPE_MEDIA ? " media " : " head ")
                        + info.bytesLoaded / 1024 + " KB in " + info.loadDurationMs + " ms");
            }

            @Override
            public void onAudioDecoderInitialized(EventTime time, String name, long at, long took) {
                step("audio decoder in " + took + " ms");
            }

            @Override
            public void onVideoDecoderInitialized(EventTime time, String name, long at, long took) {
                decoder = name;
                decoderTold = false;
                step(name + " in " + took + " ms");
            }

            @Override
            public void onRenderedFirstFrame(EventTime time, Object output, long renderTimeMs) {
                // (the start's last step: told with the report that follows)
                if (steps != null) {
                    step("picture");
                    tell();
                }
            }
        });
    }

    /** A step of the start on its way, with its time */
    private void step(String what) {
        if (steps != null && steps.indexOf("picture") < 0) {
            steps.append(steps.length() > 0 ? ", " : "").append(what).append(" at ").append(SystemClock.elapsedRealtime() - began);
        }
    }

    /** A request's failure: tried again while the picture plays on what is loaded (the player fails it only once that
     * has run out). One refused for its address is told to the page at once, which renews the addresses in place: the
     * next try takes the new one. No format is left out for a failure: the page picks them */
    private final LoadErrorHandlingPolicy onFailure = new LoadErrorHandlingPolicy() {
        @Override
        public FallbackSelection getFallbackSelectionFor(FallbackOptions options, LoadErrorInfo info) {
            return null;
        }

        /** (on a loading thread) */
        @Override
        public long getRetryDelayMsFor(LoadErrorInfo info) {
            // (the server's own no: no use in asking again)
            if (Net.cause(info.exception, Sabr.Refused.class) != null) {
                return C.TIME_UNSET;
            }
            // (one network failing: asked of the next at once. A SABR request's; a guest's and a live stream's are
            // asked of the next within the load)
            if (Net.cause(info.exception, Net.Moved.class) != null) {
                return 0;
            }
            if (refused(info.exception) == 403) {
                main.post(() -> {
                    if (load != 0 && !staleTold) {
                        stale = staleTold = true;
                        tell();
                    }
                });
            }
            return Math.min(RETRY_MOST_MS, RETRY_MS * info.errorCount);
        }

        @Override
        public int getMinimumLoadableRetryCount(int dataType) {
            return RETRIES;
        }
    };

    /** A licence is asked once by the key system's sessions: the page asks YouTube's service once more itself where it
     * did not answer (keys.ts licence, for both platforms); one refused is not asked again (Media3's own policy asked
     * it 4 times a session, 0, 1 and 2 s apart, up to 8 requests a start, each refused; webOS fails the session at the
     * first) */
    private static final LoadErrorHandlingPolicy LICENCE_TRIES = new DefaultLoadErrorHandlingPolicy(0);

    /** The status a server refused a request with, somewhere in e's causes (0: none did) */
    private static int refused(Throwable e) {
        HttpDataSource.InvalidResponseCodeException no = Net.cause(e, HttpDataSource.InvalidResponseCodeException.class);
        return no != null ? no.responseCode : 0;
    }

    /** A failure as the page's engines name theirs: 'expired' (the addresses: renewed), 'network', 'stream' (a file
     * it cannot read), 'media' (a decoder, the sound's output); what is none of these is the player's own ('player':
     * the page starts the video anew in the web view's) */
    private static String why(PlaybackException error) {
        Sabr.Refused no = Net.cause(error, Sabr.Refused.class);
        if (no != null) {
            return no.why;
        }
        if (refused(error) == 403) {
            return "expired";
        }
        int kind = error.errorCode / 1000;
        // (a licence that did not come, its tries over: the line's or YouTube's trouble, tried again as such, not the
        // key system's)
        Otf.NoLicence none = Net.cause(error, Otf.NoLicence.class);
        if (none != null && !none.refused) {
            return "network";
        }
        // (the key system's: the licence refused, or the device's keys: YouTube's player is the way left)
        if (kind == 6) {
            return "protection";
        }
        return kind == 2 ? "network" : kind == 3 ? "stream" : kind == 4 || kind == 5 ? "media" : "player";
    }

    /** (on a loading thread; the names are Sent.address's) */
    @Override
    public Sent of(Uri address) {
        List<Sent> formats = Sent.videoOf(address) ? videos : audios;
        int index = Sent.placeOf(address);
        return index < formats.size() ? formats.get(index) : null;
    }

    /** (on a loading thread) */
    @Override
    public void loaded(long bytes, long ms) {
        synchronized (downloads) {
            downloads.add(new long[] { bytes, ms });
        }
    }

    /** The picture in its box: whole and in its own shape in the middle of it, the box in the web view's own pixels */
    private void place() {
        if (web.getWidth() == 0) {
            return;
        }
        float scale = web.getWidth() / LAYOUT_WIDTH;
        int left = Math.round((float) boxLeft * scale);
        int top = Math.round((float) boxTop * scale);
        int w = Math.round((float) boxWidth * scale);
        int h = Math.round((float) boxHeight * scale);
        // (in the picture-in-picture window the whole of it is the box)
        if (pipped) {
            left = top = 0;
            w = back.getWidth();
            h = back.getHeight();
        }
        if (width > 0 && height > 0 && w > 0 && h > 0 && !(stretched && !pipped)) {
            float shape = width / (float) height;
            if (w > h * shape) {
                int fitted = Math.round(h * shape);
                left += (w - fitted) / 2;
                w = fitted;
            } else {
                int fitted = Math.round(w / shape);
                top += (h - fitted) / 2;
                h = fitted;
            }
        }
        FrameLayout.LayoutParams at = (FrameLayout.LayoutParams) surface.getLayoutParams();
        if (at.width != w || at.height != h || at.leftMargin != left || at.topMargin != top) {
            at.width = w;
            at.height = h;
            at.leftMargin = left;
            at.topMargin = top;
            surface.setLayoutParams(at);
            if (pq != null) pq.view.setLayoutParams(new FrameLayout.LayoutParams(at));
            if (directPq != null) directPq.view.setLayoutParams(new FrameLayout.LayoutParams(at));
        }
        int dark = shown || pipped ? View.GONE : View.VISIBLE;
        if (curtain.getVisibility() != dark) {
            curtain.setVisibility(dark);
        }
    }

    /** The player's state told now-ish: once for all that changed in this turn of the player's */
    private void tell() {
        main.removeCallbacks(report);
        if (load != 0) {
            main.post(report);
        }
    }

    /** The report (native.ts: Report), and the next one REPORT_MS on while it plays or loads (the time and what is
     * loaded move then; never while it rests) */
    private void send() {
        long length = player.getDuration();
        long shift = hlsShiftMs();
        long position = (indexing ? indexingAtMs : player.getCurrentPosition()) + shift;
        if (session != null) {
            session.at(position, player.isPlaying() ? player.getPlaybackParameters().speed : 0, loading.behindUs());
        }
        // A live stream that has ended is over once the picture is at its last sample. The player, told a day's
        // length, would run its time on past that with nothing to show (it ends by the length alone): it is stood
        // there, and told to the page as ended and not paused, as a video's end is. (Ready: a jump back into it
        // that the player has still to run is not taken for the end again)
        long playedUs = live != null ? live.playedUs() : -1;
        long end = playedUs >= 0 ? playedUs / 1000 : -1;
        boolean out = end >= 0 && position >= end && player.getPlaybackState() == Player.STATE_READY;
        if (out && !playedOut) {
            playedOut = true;
            player.setPlayWhenReady(false);
        }
        long loaded = player.getBufferedPosition() + shift;
        if (live != null) {
            // (all of it in: the player says the day's end)
            loaded = Math.min(loaded, Math.max(live.edgeUs() / 1000, position));
        }
        StringBuilder s = new StringBuilder(256);
        s.append("window.MeeTubeNative&&MeeTubeNative.take({g:").append(load).append(",n:").append(done)
                .append(",st:").append(indexing ? Player.STATE_BUFFERING : out ? Player.STATE_ENDED : player.getPlaybackState())
                .append(",pw:").append(playedOut || player.getPlayWhenReady() && player.getPlaybackSuppressionReason() == Player.PLAYBACK_SUPPRESSION_REASON_NONE ? 1 : 0)
                .append(",pl:").append(player.isPlaying() ? 1 : 0)
                .append(",pos:").append(position / 1000.0).append(",t:").append(System.currentTimeMillis())
                .append(",buf:").append(loaded / 1000.0).append(",back:").append(loading.behindUs() / 1000000.0)
                .append(",dur:").append(length == C.TIME_UNSET || live != null || hls ? 0 : length / 1000.0)
                .append(",w:").append(width).append(",h:").append(height);
        DecoderCounters frames = player.getVideoDecoderCounters();
        if (frames != null) {
            frames.ensureUpdated();
            int replaced = directPq == null ? 0 : Math.min(directPq.replaced, frames.renderedOutputBufferCount);
            s.append(",dr:").append(frames.droppedBufferCount + replaced).append(",fr:")
                    .append(frames.renderedOutputBufferCount + frames.droppedBufferCount + frames.skippedOutputBufferCount);
        } else {
            s.append(",dr:0,fr:0");
        }
        synchronized (downloads) {
            if (!downloads.isEmpty()) {
                s.append(",dl:[");
                for (int i = 0; i < downloads.size(); i++) {
                    s.append(i > 0 ? "," : "").append('[').append(downloads.get(i)[0]).append(',').append(downloads.get(i)[1]).append(']');
                }
                s.append(']');
                downloads.clear();
            }
        }
        if (starts != null) {
            // (in step with the seeks' rounding: Sent.msAtOrAfter)
            s.append(",starts:[");
            for (int i = 0; i < starts.length; i++) {
                s.append(i > 0 ? "," : "").append(Sent.msAtOrAfter(starts[i]) / 1000.0);
            }
            s.append(']');
            starts = null;
        }
        if (failure != null) {
            s.append(",err:").append(JSONObject.quote(failure)).append(",text:").append(JSONObject.quote(failureText));
            failure = null;
        }
        if (stale) {
            s.append(",stale:1");
            stale = false;
        }
        // (the video decoder's name from this load's picture on: until then it may still be the last video's, which a
        // new codec replaces)
        if (decoder != null && (!decoderTold || directPq != null) && (steps == null || steps.indexOf("picture") >= 0)) {
            s.append(",dec:").append(JSONObject.quote(SHIELD_HDR ? decoder + "\n" + trialStatus() + "\n" + (directPq != null && !directPq.timing.isEmpty() ? directPq.timing : shieldOutput) : decoder));
            decoderTold = true;
        }
        if (live != null) {
            live.report(s);
        } else if (hls && length != C.TIME_UNSET) {
            // (its window's start and head, and whether what is loaded reaches the head)
            s.append(",live:[").append(shift / 1000.0).append(',').append((shift + length) / 1000.0).append(',')
                    .append(loaded >= shift + length - 1000 ? 1 : 0).append(",0]");
        }
        if (session != null) {
            session.report(s);
        }
        if (liveSession != null) {
            liveSession.report(s);
        }
        if (steps != null && steps.indexOf("picture") >= 0) {
            s.append(",steps:").append(JSONObject.quote(steps.toString()));
            steps = null;
        }
        web.evaluateJavascript(s.append("})").toString(), null);
        // (not while all that is loading is a SABR lane waiting for the picture to move on; a stream that has
        // ended: at its end, where that is sooner)
        if (player.isPlaying() || player.isLoading() && !(session != null && session.resting())) {
            main.postDelayed(report, end >= 0 && !out ? Math.max(20, Math.min(REPORT_MS, end - position)) : REPORT_MS);
        }
    }

    /** Where an HLS stream's window starts on its period's scale (ms; 0 for anything else, or not known yet) */
    private long hlsShiftMs() {
        if (!hls) {
            return 0;
        }
        Timeline timeline = player.getCurrentTimeline();
        return timeline.isEmpty() ? 0 : timeline.getWindow(player.getCurrentMediaItemIndex(), new Timeline.Window()).getPositionInFirstPeriodMs();
    }

    /** The player goes on after a live stream's end stood it (a jump back into it) */
    private void on() {
        if (playedOut) {
            playedOut = false;
            player.setPlayWhenReady(true);
        }
    }

    /** A load of the page's (native.ts: VideoShell.load) */
    private void begin(String json) {
        JSONObject o;
        try {
            o = new JSONObject(json);
            // (not the app's own page: nothing of its is loaded)
            if (!key.equals(o.optString("key"))) {
                return;
            }
            load = o.getInt("g");
        } catch (JSONException e) {
            // (no load of the page's to tell a failure of)
            return;
        }
        began = SystemClock.elapsedRealtime();
        steps = new StringBuilder();
        main.removeCallbacks(report);
        make();
        step("player");
        // Never keep a previous SDR hardware codec across Shield test loads.
        if (SHIELD_HDR) {
            player.stop();
            decoder = null;
            stopPq();
            shieldHdrTrack = false;
            shieldFfvp9Track = false;
            fallbackReason = "";
            shieldOutput = "sortie codec ?";
            watchOutput(load);
        }
        if (!SHIELD_HDR && !keeping) {
            keeping = true;
            player.setForegroundMode(true);
        }
        done = 0;
        sought = false;
        playedOut = false;
        close();
        loading.holdUs = 0;
        loading.held = false;
        loading.mostUs = 0;
        width = height = 0;
        failure = null;
        stale = staleTold = decoderTold = false;
        starts = null;
        synchronized (downloads) {
            downloads.clear();
        }
        back.setVisibility(View.VISIBLE);
        web.setBackgroundColor(Color.TRANSPARENT);
        hls = false;
        try {
            String manifest = o.optString("hls");
            if (!manifest.isEmpty()) {
                selectTrial(false);
                // A live stream YouTube gives as HLS alone (made for kids, to the iOS client): played from its
                // manifest, as Android's player picks the quality, from where it puts a live start
                hls = true;
                picker.video.id = picker.audio.id = "";
                player.setPlayWhenReady(false);
                player.setPlaybackParameters(new PlaybackParameters((float) o.optDouble("rate", 1)));
                player.setVolume((float) o.optDouble("volume", 1));
                player.setMediaSource(new HlsMediaSource.Factory(plain).setLoadErrorHandlingPolicy(onFailure)
                        .createMediaSource(MediaItem.fromUri(manifest)));
                player.prepare();
                step("asked");
                tell();
                return;
            }
            List<Sent> v = Sent.list(o.getJSONArray("video"), true);
            List<Sent> a = Sent.list(o.getJSONArray("audio"), false);
            if (SHIELD_HDR) {
                Sent selected = v.get(o.getInt("v"));
                shieldHdrTrack = !selected.eotf.isEmpty() && o.optJSONObject("drm") == null;
                boolean isVp9 = selected.codecs.startsWith("vp9") || selected.codecs.startsWith("vp09");
                boolean isPq = "smpte2084".equals(selected.eotf);
                int mode = web.getContext() instanceof MainActivity ? ((MainActivity) web.getContext()).shieldRenderMode : 0;
                selectTrial(shieldHdrTrack && selected.codecs.startsWith("vp"));
                if (shieldHdrTrack && isVp9 && isPq && mode == 4 && ShieldVp9Decoder.isAvailable()) {
                    shieldFfvp9Track = true;
                    startDirectPq(selected.fps, selected.width, selected.height);
                    shieldOutput = "Codec: ffvp9 BT.2020 PQ 10b YUV420P10LE (GLES3 direct)";
                    step("Shield HDR PQ ffvp9 direct requested");
                } else if (shieldHdrTrack && isVp9 && isPq && (mode == 3 || mode == 4)) {
                    shieldFfvp9Track = false;
                    startPq(selected.fps, selected.width, selected.height);
                    step("Shield HDR " + selected.eotf + " VP9 software requested");
                } else {
                    shieldFfvp9Track = false;
                }
            }
            videos = v;
            audios = a;
            want(picker.video, v.get(o.getInt("v")), -1);
            want(picker.audio, a.get(o.getInt("a")), -1);
            player.setPlayWhenReady(false);
            player.setPlaybackParameters(new PlaybackParameters((float) o.optDouble("rate", 1)));
            player.setVolume((float) o.optDouble("volume", 1));
            int of = load;
            long startUs = Math.round(o.optDouble("at", 0) * 1000000);
            JSONObject stream = o.optJSONObject("live");
            JSONObject sabr = o.optJSONObject("sabr");
            JSONObject drm = o.optJSONObject("drm");
            if (drm != null) {
                protectedStart(of, v, a, v.get(o.getInt("v")), a.get(o.getInt("a")), drm, startUs);
                tell();
                return;
            }
            DataSource.Factory from;
            ChunkExtractor.Factory readers;
            if (stream != null) {
                // A live stream: its segments by its own index (Numbered), from START_BEHIND behind its head
                Numbered numbered = new Numbered(stream.getDouble("segment"), stream.optDouble("dvr", 0), stream.optBoolean("over"));
                live = numbered;
                loading.mostUs = Numbered.AHEAD_US;
                // (the account's streams: their segments asked of SABR's server, SabrLive, everything else the same)
                SabrLive by = sabr != null ? new SabrLive(agent, sabr, v.get(o.getInt("v")), a.get(o.getInt("a")), stream.getDouble("segment")) : null;
                liveSession = by;
                from = () -> new Segments(agent, numbered, this, by);
                readers = new Rebased(numbered);
                startUs = numbered.startUs();
            } else {
                // A video: by its formats' addresses, or the account's streams (SABR) asked of their session (Sabr,
                // SabrSource), by the same description, readers and loading, only as far ahead as its server sends
                Sabr asked = sabr != null ? new Sabr(agent, sabr, v.get(o.getInt("v")), a.get(o.getInt("a")), startUs / 1000, this) : null;
                session = asked;
                loading.mostUs = asked != null ? Sabr.READAHEAD_US : 0;
                from = asked != null ? () -> new SabrSource(asked, this) : requests;
                readers = heads(of, startUs, asked);
            }
            player.setMediaSource(new DashMediaSource.Factory(new DefaultDashChunkSource.Factory(readers, from, 1), null)
                    .setLoadErrorHandlingPolicy(onFailure).createMediaSource(Sent.manifest(v, a, Math.round(o.optDouble("length", 0) * 1000), live, null)),
                    startUs / 1000);
            player.prepare();
            step("asked");
        } catch (JSONException | RuntimeException e) {
            // (what the page sent cannot be played: told as a file the player cannot read)
            failure = "stream";
            failureText = String.valueOf(e);
        }
        tell();
    }

    /** A copy-protected video (the page's drm: Otf), load `of`: its formats' indexes read from their init pieces first,
     * on threads of their own (picture and sound at once), then it is described and played as any video, its pieces
     * decrypted by Android's key system with the licences the page asks for (askLicence) */
    private void protectedStart(int of, List<Sent> v, List<Sent> a, Sent picture, Sent sound, JSONObject drm, long startUs) throws JSONException {
        Otf by = new Otf(agent, drm);
        otf = by;
        indexing = true;
        indexingAtMs = startUs / 1000;
        // (the video before stops now, not once these indexes are in: up to the server's hold, some 3 s)
        player.clearMediaItems();
        String licences = Long.toHexString(RANDOM.nextLong());
        step("protected: init pieces");
        new Thread(() -> {
            IOException[] failed = { null };
            Thread other = new Thread(() -> {
                try {
                    by.index(sound);
                } catch (IOException e) {
                    failed[0] = e;
                }
            }, "meetube-otf-sound");
            other.start();
            // (the key system meanwhile, the first time: no request, the device's own)
            FrameworkMediaDrm[] made = { keySystem };
            Thread keys = made[0] != null ? null : new Thread(() -> made[0] = keySystem(), "meetube-otf-keys");
            if (keys != null) {
                keys.start();
            }
            IOException e = null;
            try {
                by.index(picture);
            } catch (IOException got) {
                e = got;
            }
            // (all three in before anything is told: a failure of the picture's is not the key system's, still made)
            try {
                other.join();
                if (keys != null) {
                    keys.join();
                }
            } catch (InterruptedException got) {
                Thread.currentThread().interrupt();
                e = e != null ? e : new InterruptedIOException("let go");
            }
            IOException why = e != null ? e : failed[0];
            FrameworkMediaDrm system = made[0];
            main.post(() -> {
                if (load != of || otf != by) {
                    return;
                }
                indexing = false;
                if (why != null) {
                    failure = refused(why) == 403 ? "expired" : why instanceof Otf.Unreadable ? "stream" : "network";
                    failureText = String.valueOf(why);
                    tell();
                } else if (system == null) {
                    failure = "protection";
                    failureText = "Android's key system (Widevine) could not be made";
                    tell();
                } else {
                    protectedPlay(of, v, a, picture, by, licences, system);
                }
            });
        }, "meetube-otf").start();
    }

    /** The start (indexingAtMs: where the load starts, or where a seek during the indexes' reading went) goes to the
     * start of the piece it lies in (a keyframe), as a jump does: the page is told the pieces' starts as the video's
     * keyframes */
    private void protectedPlay(int of, List<Sent> v, List<Sent> a, Sent picture, Otf by, String licences, FrameworkMediaDrm system) {
        try {
            Otf.Index index = by.indexed(picture);
            starts = index.starts();
            long atUs = index.startsUs[index.pieceAt(indexingAtMs * 1000)];
            DefaultDrmSessionManager keys = new DefaultDrmSessionManager.Builder()
                    .setUuidAndExoMediaDrmProvider(C.WIDEVINE_UUID, new ExoMediaDrm.AppManagedProvider(system))
                    .setMultiSession(true)
                    .setLoadErrorHandlingPolicy(LICENCE_TRIES)
                    .build(new Otf.Licences(request -> askLicence(of, licences, request)));
            step("protected: indexes in");
            player.setMediaSource(new DashMediaSource.Factory(new DefaultDashChunkSource.Factory(new BundledChunkExtractor.Factory(), () -> new Otf.Source(by, this), 1), null)
                    .setDrmSessionManagerProvider(item -> keys)
                    .setLoadErrorHandlingPolicy(onFailure)
                    .createMediaSource(Sent.manifest(v, a, index.endUs() / 1000, null, by)), Sent.msAtOrAfter(atUs));
            player.prepare();
            step("asked");
        } catch (RuntimeException e) {
            // (what was read cannot be played: told as a file the player cannot read, as begin tells its own)
            failure = "stream";
            failureText = String.valueOf(e);
        }
        tell();
    }

    /** (on a thread of a start's) The key system, made the first time (null: the device has none it lets the app use) */
    private FrameworkMediaDrm keySystem() {
        synchronized (keySystemLock) {
            if (keySystem == null && !gone) {
                try {
                    keySystem = FrameworkMediaDrm.newInstance(C.WIDEVINE_UUID);
                } catch (UnsupportedDrmException e) {
                    return null;
                }
            }
            return keySystem;
        }
    }

    /** A licence asked of the page and its answer (null: refused, or none came; unanswered: YouTube's service did not
     * answer, or failed with its own trouble) */
    private static final class Answer {
        final CountDownLatch done = new CountDownLatch(1);
        volatile byte[] bytes;
        volatile boolean unanswered;
    }

    /** (on the key system's thread) A request of the key system's handed to the page for load `of`, which asks YouTube's
     * licence service as the account (licences: this video's sessions' id there), and its answer waited for */
    private byte[] askLicence(int of, String licences, byte[] request) throws IOException {
        int n = asks.incrementAndGet();
        Answer answer = new Answer();
        answers.put(n, answer);
        String body = Base64.encodeToString(request, Base64.NO_WRAP);
        main.post(() -> {
            if (load == of) {
                web.evaluateJavascript("window.MeeTubeNative&&MeeTubeNative.licence&&MeeTubeNative.licence(" + of + "," + n + ",'" + licences + "','" + body + "')", null);
            } else {
                answer.done.countDown();
            }
        });
        try {
            if (!answer.done.await(LICENCE_MS, TimeUnit.MILLISECONDS)) {
                throw new Otf.NoLicence(false, "no licence from the page in " + LICENCE_MS + " ms");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new InterruptedIOException("let go");
        } finally {
            answers.remove(n);
        }
        if (answer.bytes == null) {
            throw answer.unanswered ? new Otf.NoLicence(false, "no licence: YouTube's licence service did not answer") :
                    new Otf.NoLicence(true, "no licence: YouTube's licence service refused, or the video was let go");
        }
        return answer.bytes;
    }

    /** A video's readers of its formats' heads, for load `of` starting at startUs.
     * The video's index, read as the player takes it (on the thread that loads the head, before the player's own
     * hears of it and asks for the first media), is told to the page, for this load alone (one read late, for the
     * video before, is dropped), and each kind's to the SABR session where there is one.
     * A start within the video is put on the keyframe at or before it, as the page's own engine starts there
     * (dash.ts open): from the exact place the decoder would work through the frames between them before the first
     * shows (0.5 s and more). Nothing is asked for until it is there: the hold is let go on the player's own thread,
     * in turn after the seek. Let go here, a request for more that waits there ahead of the seek would ask for the
     * first media from the old start, and the player, which takes a first request within a segment as a start to
     * come back to, would go back there after the seek (the frames up to it worked through after all). The seek
     * goes to the first whole ms at or after the keyframe (an MP4's are not on whole ms): one before it is in the
     * segment before, all of which would be worked through.
     * The sound's head is usually in before the video's index: its first media, asked from the old start, would be
     * thrown away at the seek and asked again, so the hold begins with whichever head is in first */
    private Indexed heads(int of, long startUs, Sabr asked) {
        boolean[] indexed = { false };
        return new Indexed(new Indexed.Heard() {
            @Override
            public void index(boolean video, String id, ChunkIndex index) {
                if (asked != null && load == of) {
                    asked.index((video ? videos : audios).get(Integer.parseInt(id)), index);
                }
            }

            @Override
            public void sound() {
                synchronized (indexed) {
                    // (of this load still: a head of the video before, in late, holds nothing)
                    if (!indexed[0] && startUs > 0 && load == of) {
                        loading.held = true;
                    }
                }
            }

            @Override
            public void starts(long[] times) {
                if (load != of) {
                    return;
                }
                long key;
                synchronized (indexed) {
                    key = indexed[0] ? startUs : keyframe(times, startUs);
                    indexed[0] = true;
                    if (key < startUs) {
                        loading.held = true;
                    }
                }
                main.post(() -> {
                    if (load != of || player == null) {
                        return;
                    }
                    if (key < startUs && !sought) {
                        player.seekTo(Sent.msAtOrAfter(key));
                        step("on its keyframe " + key / 1000 / 1000.0 + " for " + startUs / 1000 / 1000.0);
                    }
                    starts = times;
                    tell();
                    player.createMessage((type, payload) -> loading.held = false).send();
                });
            }
        });
    }

    /** The player stopped at a failure (it is idle with its video still loaded) and the page goes on with it (new
     * addresses, a jump to where it stood as the line is back, Play): on from where it is. Its loads were let go
     * without waiting for their threads: a SABR session gets new lanes for the new ones */
    private void revive() {
        if (player.getPlaybackState() == Player.STATE_IDLE) {
            if (session != null) {
                session.anew();
            }
            player.prepare();
        }
    }

    /** The last of the segment starts (the video's keyframes, us, in order) at or before t; t where none is */
    private static long keyframe(long[] starts, long t) {
        long key = t;
        for (long start : starts) {
            if (start > t) {
                break;
            }
            key = start;
        }
        return key;
    }

    /** A kind's format wanted from here on, what is loaded in another let go from aheadUs past the picture (-1: none) */
    private void want(Picker.Wish wish, Sent format, long aheadUs) {
        wish.id = format.id();
        wish.aheadUs = aheadUs;
        loading.bitrate = bitrate(picker.video.id, videos) + bitrate(picker.audio.id, audios);
    }

    private static int bitrate(String id, List<Sent> formats) {
        for (Sent f : formats) {
            if (f.id().equals(id)) {
                return f.bitrate;
            }
        }
        return 0;
    }

    /** The page's calls (native.ts: VideoShell); they come on a thread of their own and are run on the app's, those
     * for the video loaded only while one is */
    private final class Bridge {
        private void whileLoaded(Runnable call) {
            main.post(() -> {
                if (load != 0) {
                    call.run();
                }
            });
        }

        /** (answered in the app's own page alone: a frame's script is not run by this) */
        @JavascriptInterface
        public void hello() {
            main.post(() -> {
                if (makeAt > 0) {
                    main.postAtTime(() -> new Thread(NativeVideo.this::build, "meetube-video").start(), makeAt);
                    makeAt = 0;
                }
                web.evaluateJavascript("window.MeeTubeNative&&MeeTubeNative.unlock('" + key + "')", null);
            });
        }

        @JavascriptInterface
        public void load(String json) {
            main.post(() -> begin(json));
        }

        @JavascriptInterface
        public void play(int n) {
            whileLoaded(() -> {
                done = n;
                playedOut = false;
                player.setPlayWhenReady(true);
                revive();
                tell();
            });
        }

        @JavascriptInterface
        public void pause(int n) {
            whileLoaded(() -> {
                done = n;
                playedOut = false;
                player.setPlayWhenReady(false);
                tell();
            });
        }

        @JavascriptInterface
        public void seek(double t, int n) {
            whileLoaded(() -> {
                done = n;
                sought = true;
                on();
                step("the page seeks to " + t);
                // (a protected video whose indexes are still read: it starts there once they are in)
                if (indexing) {
                    indexingAtMs = Math.round(t * 1000);
                    tell();
                    return;
                }
                if (session != null) {
                    session.seek(Math.round(t * 1000));
                }
                // (a live stream: to the start of the segment it lies in, within what the stream has, as the
                // page's engine moves by whole segments)
                Numbered stream = live;
                long to = stream != null ? stream.landUs(Math.round(t * 1000000)) / 1000 + 1 : Math.round(t * 1000);
                if (hls) {
                    // (from the period's scale to its window's, within the window)
                    long length = player.getDuration();
                    to = Math.max(0, to - hlsShiftMs());
                    to = length == C.TIME_UNSET ? to : Math.min(to, length);
                }
                long from = player.getCurrentPosition();
                boolean out = to < from - loading.behindUs() / 1000 || to > player.getBufferedPosition();
                player.seekTo(to);
                // Out of what is loaded, the player lets its loads go and asks at the new place once they have
                // returned: a live stream's request for the segment to come, which waits at YouTube, is cut (on the
                // player's own thread, in turn after the seek: its load is let go by then, the cut no failure)
                if (stream != null && out) {
                    player.createMessage((type, payload) -> stream.cut()).send();
                }
                revive();
                tell();
            });
        }

        @JavascriptInterface
        public void speed(double rate) {
            whileLoaded(() -> player.setPlaybackParameters(new PlaybackParameters((float) rate)));
        }

        @JavascriptInterface
        public void volume(double v) {
            whileLoaded(() -> player.setVolume((float) v));
        }

        @JavascriptInterface
        public void pick(String kind, int i, double ahead, String url, String k) {
            whileLoaded(() -> {
                if (!key.equals(k)) {
                    return;
                }
                // (an HLS stream has no formats of the page's: Android's player picks)
                if (hls) {
                    return;
                }
                boolean video = "v".equals(kind);
                Sent format = (video ? videos : audios).get(i);
                format.url = url;
                Picker.Wish wish = video ? picker.video : picker.audio;
                want(wish, format, ahead > 0 ? Math.round(ahead * 1000000) : -1);
                // (one the player makes its track anew for: a new loader, which takes a SABR lane of its own, the old
                // loader's let go)
                if (session != null && !wish.among.contains(wish.id)) {
                    session.anew(video);
                }
                picker.taken(wish);
            });
        }

        @JavascriptInterface
        public void renew(int v, String video, int a, String audio, String k) {
            whileLoaded(() -> {
                if (!key.equals(k)) {
                    return;
                }
                staleTold = false;
                if (hls) {
                    // (its manifest anew, from where a live start goes)
                    player.setMediaSource(new HlsMediaSource.Factory(plain).setLoadErrorHandlingPolicy(onFailure)
                            .createMediaSource(MediaItem.fromUri(video)));
                    player.prepare();
                    tell();
                    return;
                }
                videos.get(v).url = video;
                audios.get(a).url = audio;
                revive();
                tell();
            });
        }

        /** A licence the page asked YouTube for (askLicence's n): base64, '' where it was refused */
        @JavascriptInterface
        public void licensed(int n, String licence, String k) {
            if (!key.equals(k)) {
                return;
            }
            Answer answer = answers.get(n);
            if (answer == null) {
                return;
            }
            // ("!": YouTube's service did not answer, or failed with its own trouble: native.ts licence)
            if ("!".equals(licence)) {
                answer.unanswered = true;
            } else if (licence != null && !licence.isEmpty()) {
                try {
                    answer.bytes = Base64.decode(licence, Base64.DEFAULT);
                } catch (IllegalArgumentException e) {
                    // (none: told as refused)
                }
            }
            answer.done.countDown();
        }

        /** New streams for the live stream playing by the account's (SABR: their address, config and client, as load
         * takes them): on from where it stopped for the old ones */
        @JavascriptInterface
        public void renewed(String sabr, String k) {
            whileLoaded(() -> {
                SabrLive by = liveSession;
                if (!key.equals(k) || by == null) {
                    return;
                }
                try {
                    by.renew(new JSONObject(sabr));
                } catch (JSONException | RuntimeException e) {
                    // (what the page sent cannot be read: the session as it was, the address still refused)
                    return;
                }
                staleTold = false;
                revive();
                tell();
            });
        }

        @JavascriptInterface
        public void box(double left, double top, double w, double h, boolean show) {
            whileLoaded(() -> {
                boxLeft = left;
                boxTop = top;
                boxWidth = w;
                boxHeight = h;
                shown = show;
                place();
            });
        }

        @JavascriptInterface
        public void stretch(boolean on) {
            main.post(() -> stretched = on);
        }

        @JavascriptInterface
        public void hold(double s) {
            whileLoaded(() -> {
                loading.holdUs = Math.round(s * 1000000);
                if (session != null) {
                    session.holding = s > 0;
                }
            });
        }

        @JavascriptInterface
        public void over() {
            whileLoaded(() -> {
                if (live != null) {
                    live.end(true);
                    tell();
                }
            });
        }

        /** The equalizer (Effects: -1 off, -2 Bass boost, 0.. the TV's presets) and spatial sound (0 off, 1 light, 2 wide) */
        @JavascriptInterface
        public void effects(int equalizer, int spatial) {
            effects.choose(equalizer, spatial);
            new Thread(effects::apply, "meetube-effects").start();
        }

        /** The TV's equalizer presets' names (a JSON list; "[]": none) */
        @JavascriptInterface
        public String presets() {
            return Effects.presets();
        }

        @JavascriptInterface
        public void stop() {
            main.post(NativeVideo.this::halt);
        }

        @JavascriptInterface
        public void free() {
            main.post(() -> {
                if (player != null) {
                    NativeVideo.this.free();
                }
            });
        }
    }
}
