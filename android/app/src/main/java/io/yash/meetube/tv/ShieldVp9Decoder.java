package io.yash.meetube.tv;

import android.util.Log;

import androidx.annotation.Nullable;
import androidx.media3.common.C;
import androidx.media3.decoder.Decoder;
import androidx.media3.decoder.DecoderException;
import androidx.media3.decoder.DecoderInputBuffer;
import androidx.media3.decoder.VideoDecoderOutputBuffer;

import java.nio.ByteBuffer;
import java.util.ArrayDeque;
import java.util.concurrent.atomic.AtomicLong;

/**
 * In-process FFmpeg VP9 software decoder (ffvp9) implementing Media3's Decoder interface.
 *
 * Uses frame+slice multithreading on a dedicated decode thread and exposes zero-copy direct
 * ByteBuffer views of AVFrame Y/U/V planes (10/12/8-bit) to ShieldPqGl.
 */
final class ShieldVp9Decoder implements Decoder<DecoderInputBuffer, ShieldVp9Decoder.OutputBuffer, ShieldVp9Decoder.Vp9Exception> {

    private static final String TAG = "ShieldFFVP9";
    private static final int NUM_INPUT_BUFFERS = 8;
    private static final int NUM_OUTPUT_BUFFERS = 5;

    private static final boolean AVAILABLE;

    static {
        boolean loaded = false;
        try {
            System.loadLibrary("shield_ffvp9");
            loaded = true;
        } catch (UnsatisfiedLinkError e) {
            Log.w(TAG, "libshield_ffvp9 unavailable, falling back to MediaCodec", e);
        }
        AVAILABLE = loaded;
    }

    static boolean isAvailable() {
        return AVAILABLE;
    }

    static final class Vp9Exception extends DecoderException {
        Vp9Exception(String message) {
            super(message);
        }
    }

    static final class OutputBuffer extends VideoDecoderOutputBuffer implements ShieldPqGl.Frame {
        private final AtomicLong nativeFrame = new AtomicLong(0);
        volatile boolean inGl;
        long decodeNs;
        int bitDepth;
        boolean fullRange;
        int strideY;
        int strideU;
        int strideV;
        ByteBuffer planeY;
        ByteBuffer planeU;
        ByteBuffer planeV;

        OutputBuffer(Owner<VideoDecoderOutputBuffer> owner) {
            super(owner);
        }

        void bind(long framePtr, int w, int h, int sy, int su, int sv, int depth, boolean full,
                ByteBuffer py, ByteBuffer pu, ByteBuffer pv) {
            freeNative();
            nativeFrame.set(framePtr);
            this.width = w;
            this.height = h;
            this.strideY = sy;
            this.strideU = su;
            this.strideV = sv;
            this.bitDepth = depth;
            this.fullRange = full;
            this.planeY = py;
            this.planeU = pu;
            this.planeV = pv;
            this.mode = C.VIDEO_OUTPUT_MODE_YUV;
        }

        void freeNative() {
            long ptr = nativeFrame.getAndSet(0);
            if (ptr != 0) {
                nativeReleaseFrame(ptr);
            }
            planeY = null;
            planeU = null;
            planeV = null;
        }

        @Override
        public void clear() {
            freeNative();
            super.clear();
        }

        @Override
        public void release() {
            freeNative();
            super.release();
        }

        @Override
        public int width() {
            return width;
        }

        @Override
        public int height() {
            return height;
        }

        @Override
        public int bitDepth() {
            return bitDepth;
        }

        @Override
        public boolean fullRange() {
            return fullRange;
        }

        @Override
        public int strideY() {
            return strideY;
        }

        @Override
        public int strideU() {
            return strideU;
        }

        @Override
        public int strideV() {
            return strideV;
        }

        @Override
        public ByteBuffer planeY() {
            return planeY;
        }

        @Override
        public ByteBuffer planeU() {
            return planeU;
        }

        @Override
        public ByteBuffer planeV() {
            return planeV;
        }
    }

    private final Object lock = new Object();
    private final ArrayDeque<DecoderInputBuffer> availableInputs = new ArrayDeque<>(NUM_INPUT_BUFFERS);
    private final ArrayDeque<DecoderInputBuffer> queuedInputs = new ArrayDeque<>(NUM_INPUT_BUFFERS);
    private final ArrayDeque<OutputBuffer> availableOutputs = new ArrayDeque<>(NUM_OUTPUT_BUFFERS);
    private final ArrayDeque<OutputBuffer> queuedOutputs = new ArrayDeque<>(NUM_OUTPUT_BUFFERS);
    private final OutputBuffer[] allOutputs = new OutputBuffer[NUM_OUTPUT_BUFFERS];

    private final long nativeHandle;
    private final Thread decodeThread;

    @Nullable
    private DecoderInputBuffer dequeuedInput;
    @Nullable
    private Vp9Exception exception;
    private volatile boolean flushRequested;
    private volatile boolean released;
    private boolean finished;
    private long busyNs;
    private volatile long outputStartTimeUs = C.TIME_UNSET;

    ShieldVp9Decoder(int threads) throws Vp9Exception {
        if (!AVAILABLE) {
            throw new Vp9Exception("libshield_ffvp9 not loaded");
        }
        nativeHandle = nativeCreate(threads);
        if (nativeHandle == 0) {
            throw new Vp9Exception("Failed to initialize ffvp9 decoder");
        }
        for (int i = 0; i < NUM_INPUT_BUFFERS; i++) {
            availableInputs.addLast(new DecoderInputBuffer(DecoderInputBuffer.BUFFER_REPLACEMENT_MODE_DIRECT));
        }
        for (int i = 0; i < NUM_OUTPUT_BUFFERS; i++) {
            OutputBuffer out = new OutputBuffer(this::releaseOutputBufferInternal);
            allOutputs[i] = out;
            availableOutputs.addLast(out);
        }
        decodeThread = new Thread(this::runLoop, "Shield-ffvp9-dec");
        decodeThread.start();
    }

    @Override
    public String getName() {
        return "ffvp9";
    }

    @Override
    public void setOutputStartTimeUs(long outputStartTimeUs) {
        this.outputStartTimeUs = outputStartTimeUs;
    }

    @Nullable
    @Override
    public DecoderInputBuffer dequeueInputBuffer() throws Vp9Exception {
        synchronized (lock) {
            maybeThrowException();
            if (dequeuedInput != null || availableInputs.isEmpty()) {
                return null;
            }
            DecoderInputBuffer buffer = availableInputs.removeFirst();
            buffer.clear();
            dequeuedInput = buffer;
            return buffer;
        }
    }

    @Override
    public void queueInputBuffer(DecoderInputBuffer inputBuffer) throws Vp9Exception {
        synchronized (lock) {
            maybeThrowException();
            if (inputBuffer != dequeuedInput) {
                throw new IllegalStateException("Unexpected input buffer");
            }
            dequeuedInput = null;
            queuedInputs.addLast(inputBuffer);
            lock.notifyAll();
        }
    }

    @Nullable
    @Override
    public OutputBuffer dequeueOutputBuffer() throws Vp9Exception {
        synchronized (lock) {
            maybeThrowException();
            if (queuedOutputs.isEmpty()) {
                return null;
            }
            return queuedOutputs.removeFirst();
        }
    }

    private void releaseOutputBufferInternal(VideoDecoderOutputBuffer buffer) {
        OutputBuffer out = (OutputBuffer) buffer;
        synchronized (lock) {
            out.freeNative();
            out.inGl = false;
            if (!released) availableOutputs.addLast(out);
            lock.notifyAll();
        }
    }

    @Override
    public void flush() {
        synchronized (lock) {
            if (dequeuedInput != null) {
                dequeuedInput.clear();
                availableInputs.addLast(dequeuedInput);
                dequeuedInput = null;
            }
            while (!queuedInputs.isEmpty()) {
                DecoderInputBuffer in = queuedInputs.removeFirst();
                in.clear();
                availableInputs.addLast(in);
            }
            while (!queuedOutputs.isEmpty()) {
                OutputBuffer out = queuedOutputs.removeFirst();
                out.freeNative();
                availableOutputs.addLast(out);
            }
            flushRequested = true;
            lock.notifyAll();
            // The worker serializes flushes before taking another packet. Never
            // block Media3 on native code (or on a worker that has already died).
        }
    }

    // Only after both playback and the decoder are done. GL owns its borrowed
    // AVFrame references until glTex(Sub)Image2D returns, even across a seek.
    private void cleanupLocked() {
        if (!finished || !released) return;
        for (OutputBuffer out : allOutputs) {
            if (!out.inGl) out.freeNative();
        }
        queuedOutputs.clear();
        queuedInputs.clear();
    }

    @Override
    public void release() {
        synchronized (lock) {
            released = true;
            lock.notifyAll();
            cleanupLocked();
        }
    }

    private void maybeThrowException() throws Vp9Exception {
        Vp9Exception ex = exception;
        if (ex != null) {
            throw ex;
        }
    }

    private void runLoop() {
        long[] meta = new long[9];
        ByteBuffer[] planes = new ByteBuffer[3];
        try {
            while (true) {
                DecoderInputBuffer input;
                synchronized (lock) {
                    while (!released && !flushRequested && queuedInputs.isEmpty()) {
                        lock.wait();
                    }
                    if (released) {
                        return;
                    }
                    input = flushRequested ? null : queuedInputs.removeFirst();
                    flushRequested = false;
                }
                if (input == null) {
                    nativeFlush(nativeHandle);
                    busyNs = 0;
                    continue;
                }

                try {
                    if (input.isEndOfStream()) {
                        nativeSendEos(nativeHandle);
                        while (drainOneFrame(meta, planes)) {
                            // Keep draining delayed frame-threaded frames until EOF.
                        }
                        OutputBuffer eos = acquireOutputBuffer();
                        if (eos != null) {
                            eos.clear();
                            eos.addFlag(C.BUFFER_FLAG_END_OF_STREAM);
                            synchronized (lock) {
                                if (!flushRequested && !released) {
                                    queuedOutputs.addLast(eos);
                                    lock.notifyAll();
                                } else {
                                    availableOutputs.addLast(eos);
                                }
                            }
                        }
                    } else if (input.data != null) {
                        ByteBuffer data = input.data;
                        int offset = data.position();
                        int size = data.remaining();
                        if (size > 0) {
                            long ptsUs = input.timeUs;
                            while (!released && !flushRequested) {
                                long start = System.nanoTime();
                                int status = nativeSendPacket(nativeHandle, data, offset, size, ptsUs);
                                busyNs += System.nanoTime() - start;
                                if (status == 0) {
                                    while (drainOneFrame(meta, planes)) {
                                        // Drain all ready frames (handles VP9 superframes too).
                                    }
                                    break;
                                } else if (status == 1) {
                                    // EAGAIN: drain at least one output frame before retrying send.
                                    if (!drainOneFrame(meta, planes)) {
                                        break;
                                    }
                                } else {
                                    if (!flushRequested && !released)
                                        throw new IllegalStateException("ffvp9 packet " + status);
                                    break;
                                }
                            }
                        }
                    }
                } finally {
                    synchronized (lock) {
                        input.clear();
                        availableInputs.addLast(input);
                        lock.notifyAll();
                    }
                }
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (RuntimeException | OutOfMemoryError e) {
            Log.e(TAG, "Decode stopped", e);
            synchronized (lock) {
                exception = new Vp9Exception("ffvp9 runtime error: " + e.getMessage());
            }
        } finally {
            synchronized (lock) {
                finished = true;
                if (!released && exception == null) exception = new Vp9Exception("ffvp9 stopped");
                cleanupLocked();
                lock.notifyAll();
            }
            // Never destroy a context still being used by a slow native call.
            nativeDestroy(nativeHandle);
        }
    }

    @Nullable
    private OutputBuffer acquireOutputBuffer() throws InterruptedException {
        synchronized (lock) {
            while (!released && !flushRequested && availableOutputs.isEmpty()) {
                lock.wait();
            }
            if (released || flushRequested) {
                return null;
            }
            return availableOutputs.removeFirst();
        }
    }

    private boolean drainOneFrame(long[] meta, ByteBuffer[] planes) throws InterruptedException {
        OutputBuffer out = acquireOutputBuffer();
        if (out == null) {
            return false;
        }
        planes[0] = planes[1] = planes[2] = null;
        long start = System.nanoTime();
        int status = nativeReceiveFrame(nativeHandle, meta, planes);
        busyNs += System.nanoTime() - start;
        if (status < 0 && !flushRequested && !released)
            throw new IllegalStateException("ffvp9 output " + status);
        if (status != 0) {
            synchronized (lock) {
                availableOutputs.addLast(out);
                lock.notifyAll();
            }
            return false;
        }

        out.decodeNs = busyNs;
        busyNs = 0;
        long framePtr = meta[0];
        long ptsUs = meta[7];
        long minStart = outputStartTimeUs;
        if (minStart != C.TIME_UNSET && ptsUs < minStart) {
            // Skip pre-seek frames immediately without touching GL.
            nativeReleaseFrame(framePtr);
            synchronized (lock) {
                availableOutputs.addLast(out);
                lock.notifyAll();
            }
            return true;
        }

        out.clear();
        out.timeUs = ptsUs;
        out.bind(
                framePtr,
                (int) meta[1],
                (int) meta[2],
                (int) meta[3],
                (int) meta[4],
                (int) meta[5],
                (int) meta[6],
                meta[8] != 0,
                planes[0],
                planes[1],
                planes[2]);

        synchronized (lock) {
            if (flushRequested || released) {
                out.freeNative();
                availableOutputs.addLast(out);
            } else {
                queuedOutputs.addLast(out);
            }
            lock.notifyAll();
        }
        return true;
    }

    private static native long nativeCreate(int threads);
    private static native int nativeSendPacket(long handle, ByteBuffer data, int offset, int size, long ptsUs);
    private static native int nativeSendEos(long handle);
    private static native int nativeReceiveFrame(long handle, long[] metaOut, ByteBuffer[] planesOut);
    private static native void nativeReleaseFrame(long framePtr);
    private static native void nativeFlush(long handle);
    private static native void nativeDestroy(long handle);
}
