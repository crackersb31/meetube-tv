package io.yash.meetube.tv;

import android.os.Handler;
import android.view.Surface;

import androidx.annotation.Nullable;
import androidx.media3.common.C;
import androidx.media3.common.Format;
import androidx.media3.common.MimeTypes;
import androidx.media3.decoder.CryptoConfig;
import androidx.media3.decoder.Decoder;
import androidx.media3.decoder.DecoderException;
import androidx.media3.decoder.DecoderInputBuffer;
import androidx.media3.decoder.VideoDecoderOutputBuffer;
import androidx.media3.exoplayer.DecoderReuseEvaluation;
import androidx.media3.exoplayer.ExoPlaybackException;
import androidx.media3.exoplayer.RendererCapabilities;
import androidx.media3.exoplayer.video.DecoderVideoRenderer;
import androidx.media3.exoplayer.video.VideoDecoderOutputBufferRenderer;
import androidx.media3.exoplayer.video.VideoRendererEventListener;

/**
 * Media3 DecoderVideoRenderer backed by in-process FFmpeg VP9 (ShieldVp9Decoder).
 *
 * Claims only non-DRM VP9 PQ (ST2084) tracks when Shield HDR mode F is active, leaving all SDR,
 * HLG, DRM, and fallback tracks to MediaCodecVideoRenderer. Uses a dedicated message type to bind
 * ShieldPqGl so ExoPlayer's standard SurfaceView messages never interfere with the direct PQ output.
 */
final class ShieldVp9Renderer extends DecoderVideoRenderer {

    static final int MSG_SET_DIRECT_PQ = 10001;

    interface Gate {
        boolean isActive();
    }

    private final Gate gate;
    private final int threads;

    ShieldVp9Renderer(
            long allowedJoiningTimeMs,
            @Nullable Handler eventHandler,
            @Nullable VideoRendererEventListener eventListener,
            int maxDroppedFramesToNotify,
            Gate gate,
            int threads) {
        super(allowedJoiningTimeMs, eventHandler, eventListener, maxDroppedFramesToNotify);
        this.gate = gate;
        this.threads = threads;
    }

    @Override
    public String getName() {
        return "ShieldVp9Renderer";
    }

    @Override
    public int supportsFormat(Format format) {
        if (!gate.isActive() || !ShieldVp9Decoder.isAvailable()) {
            return RendererCapabilities.create(C.FORMAT_UNSUPPORTED_TYPE);
        }
        if (!MimeTypes.VIDEO_VP9.equalsIgnoreCase(format.sampleMimeType)) {
            return RendererCapabilities.create(C.FORMAT_UNSUPPORTED_TYPE);
        }
        if (format.cryptoType != C.CRYPTO_TYPE_NONE) {
            return RendererCapabilities.create(C.FORMAT_UNSUPPORTED_DRM);
        }
        if (format.colorInfo == null || format.colorInfo.colorTransfer != C.COLOR_TRANSFER_ST2084) {
            return RendererCapabilities.create(C.FORMAT_UNSUPPORTED_SUBTYPE);
        }
        return RendererCapabilities.create(
                C.FORMAT_HANDLED,
                ADAPTIVE_SEAMLESS,
                TUNNELING_NOT_SUPPORTED);
    }

    @Override
    protected Decoder<DecoderInputBuffer, ? extends VideoDecoderOutputBuffer, ? extends DecoderException> createDecoder(
            Format format, @Nullable CryptoConfig cryptoConfig) throws DecoderException {
        return new ShieldVp9Decoder(threads);
    }

    @Override
    protected DecoderReuseEvaluation canReuseDecoder(String decoderName, Format oldFormat, Format newFormat) {
        boolean sameVp9Pq = MimeTypes.VIDEO_VP9.equalsIgnoreCase(newFormat.sampleMimeType)
                && newFormat.cryptoType == C.CRYPTO_TYPE_NONE
                && newFormat.colorInfo != null
                && newFormat.colorInfo.colorTransfer == C.COLOR_TRANSFER_ST2084;
        if (sameVp9Pq) {
            return new DecoderReuseEvaluation(
                    decoderName,
                    oldFormat,
                    newFormat,
                    DecoderReuseEvaluation.REUSE_RESULT_YES_WITHOUT_RECONFIGURATION,
                    0);
        }
        return super.canReuseDecoder(decoderName, oldFormat, newFormat);
    }

    @Override
    public void handleMessage(int messageType, @Nullable Object message) throws ExoPlaybackException {
        if (messageType == MSG_SET_DIRECT_PQ) {
            if (message == null || message instanceof VideoDecoderOutputBufferRenderer) {
                setOutput(message);
            }
            return;
        }
        if (messageType == MSG_SET_VIDEO_OUTPUT) {
            // Standard SurfaceView output belongs to MediaCodecVideoRenderer.
            return;
        }
        super.handleMessage(messageType, message);
    }

    @Override
    protected void setDecoderOutputMode(int outputMode) {
        // ShieldVp9Decoder always emits YUV planes for ShieldPqGl.
    }

    @Override
    protected void renderOutputBufferToSurface(VideoDecoderOutputBuffer outputBuffer, Surface surface) {
        outputBuffer.release();
    }
}
