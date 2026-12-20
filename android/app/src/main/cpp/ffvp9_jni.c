#include <jni.h>
#include <stdint.h>
#include <stdlib.h>
#include <string.h>
#include <android/log.h>

#include <libavcodec/avcodec.h>
#include <libavutil/error.h>
#include <libavutil/frame.h>
#include <libavutil/pixfmt.h>

#define LOG_TAG "ShieldFFVP9"
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)

typedef struct {
    AVCodecContext *codec_ctx;
    AVPacket *packet;
    AVFrame *tmp_frame;
} FfVp9Context;

JNIEXPORT jlong JNICALL
Java_io_yash_meetube_tv_ShieldVp9Decoder_nativeCreate(JNIEnv *env, jclass clazz, jint threads) {
    const AVCodec *codec = avcodec_find_decoder(AV_CODEC_ID_VP9);
    if (!codec) {
        LOGE("AV_CODEC_ID_VP9 decoder not found");
        return 0;
    }
    AVCodecContext *ctx = avcodec_alloc_context3(codec);
    if (!ctx) {
        LOGE("avcodec_alloc_context3 failed");
        return 0;
    }
    int count = threads > 0 ? (threads > 8 ? 8 : threads) : 4;
    ctx->thread_count = count;
    ctx->thread_type = FF_THREAD_FRAME | FF_THREAD_SLICE;
    ctx->skip_loop_filter = AVDISCARD_DEFAULT;

    int ret = avcodec_open2(ctx, codec, NULL);
    if (ret < 0) {
        LOGE("avcodec_open2 failed: %d", ret);
        avcodec_free_context(&ctx);
        return 0;
    }

    FfVp9Context *c = (FfVp9Context *) calloc(1, sizeof(FfVp9Context));
    if (!c) {
        avcodec_free_context(&ctx);
        return 0;
    }
    c->codec_ctx = ctx;
    c->packet = av_packet_alloc();
    c->tmp_frame = av_frame_alloc();
    if (!c->packet || !c->tmp_frame) {
        av_packet_free(&c->packet);
        av_frame_free(&c->tmp_frame);
        avcodec_free_context(&c->codec_ctx);
        free(c);
        return 0;
    }
    LOGI("Opened ffvp9 decoder with %d threads (type=%d)", ctx->thread_count, ctx->active_thread_type);
    return (jlong) (intptr_t) c;
}

JNIEXPORT jint JNICALL
Java_io_yash_meetube_tv_ShieldVp9Decoder_nativeSendPacket(
        JNIEnv *env, jclass clazz, jlong handle, jobject buffer, jint offset, jint size, jlong pts_us) {
    FfVp9Context *c = (FfVp9Context *) (intptr_t) handle;
    if (!c || !buffer || offset < 0 || size <= 0) {
        return -1;
    }
    uint8_t *base = (uint8_t *) (*env)->GetDirectBufferAddress(env, buffer);
    jlong capacity = (*env)->GetDirectBufferCapacity(env, buffer);
    if (!base || capacity < (jlong) offset + (jlong) size) {
        return -2;
    }
    if (av_new_packet(c->packet, size) < 0) {
        return -3;
    }
    memcpy(c->packet->data, base + offset, (size_t) size);
    c->packet->pts = pts_us;
    c->packet->dts = pts_us;

    int ret = avcodec_send_packet(c->codec_ctx, c->packet);
    av_packet_unref(c->packet);
    if (ret == 0) {
        return 0;
    }
    if (ret == AVERROR(EAGAIN)) {
        return 1;
    }
    return ret;
}

JNIEXPORT jint JNICALL
Java_io_yash_meetube_tv_ShieldVp9Decoder_nativeSendEos(JNIEnv *env, jclass clazz, jlong handle) {
    FfVp9Context *c = (FfVp9Context *) (intptr_t) handle;
    if (!c) {
        return -1;
    }
    int ret = avcodec_send_packet(c->codec_ctx, NULL);
    if (ret == 0 || ret == AVERROR_EOF) {
        return 0;
    }
    if (ret == AVERROR(EAGAIN)) {
        return 1;
    }
    return ret;
}

JNIEXPORT jint JNICALL
Java_io_yash_meetube_tv_ShieldVp9Decoder_nativeReceiveFrame(
        JNIEnv *env, jclass clazz, jlong handle, jlongArray meta_out, jobjectArray planes_out) {
    FfVp9Context *c = (FfVp9Context *) (intptr_t) handle;
    if (!c || !meta_out || !planes_out) {
        return -1;
    }
    int ret = avcodec_receive_frame(c->codec_ctx, c->tmp_frame);
    if (ret == AVERROR(EAGAIN)) {
        return 1;
    }
    if (ret == AVERROR_EOF) {
        return 2;
    }
    if (ret < 0) {
        return ret;
    }

    int bit_depth;
    switch (c->tmp_frame->format) {
        case AV_PIX_FMT_YUV420P10LE:
            bit_depth = 10;
            break;
        case AV_PIX_FMT_YUV420P12LE:
            bit_depth = 12;
            break;
        case AV_PIX_FMT_YUV420P:
            bit_depth = 8;
            break;
        default:
            LOGE("Unsupported pixel format: %d", c->tmp_frame->format);
            av_frame_unref(c->tmp_frame);
            return -10;
    }

    if (c->tmp_frame->width <= 0 || c->tmp_frame->height <= 0 ||
            !c->tmp_frame->data[0] || !c->tmp_frame->data[1] || !c->tmp_frame->data[2] ||
            c->tmp_frame->linesize[0] <= 0 || c->tmp_frame->linesize[1] <= 0 || c->tmp_frame->linesize[2] <= 0) {
        av_frame_unref(c->tmp_frame);
        return -11;
    }

    AVFrame *owned = av_frame_alloc();
    if (!owned) {
        av_frame_unref(c->tmp_frame);
        return -12;
    }
    av_frame_move_ref(owned, c->tmp_frame);

    jlong y_bytes = (jlong) owned->linesize[0] * (jlong) owned->height;
    jlong uv_h = (jlong) ((owned->height + 1) >> 1);
    jlong u_bytes = (jlong) owned->linesize[1] * uv_h;
    jlong v_bytes = (jlong) owned->linesize[2] * uv_h;

    jobject py = (*env)->NewDirectByteBuffer(env, owned->data[0], y_bytes);
    jobject pu = (*env)->NewDirectByteBuffer(env, owned->data[1], u_bytes);
    jobject pv = (*env)->NewDirectByteBuffer(env, owned->data[2], v_bytes);
    if (!py || !pu || !pv) {
        if (py) (*env)->DeleteLocalRef(env, py);
        if (pu) (*env)->DeleteLocalRef(env, pu);
        if (pv) (*env)->DeleteLocalRef(env, pv);
        av_frame_free(&owned);
        return -13;
    }

    (*env)->SetObjectArrayElement(env, planes_out, 0, py);
    (*env)->SetObjectArrayElement(env, planes_out, 1, pu);
    (*env)->SetObjectArrayElement(env, planes_out, 2, pv);
    (*env)->DeleteLocalRef(env, py);
    (*env)->DeleteLocalRef(env, pu);
    (*env)->DeleteLocalRef(env, pv);

    jlong pts = owned->pts != AV_NOPTS_VALUE ? owned->pts : owned->best_effort_timestamp;
    jlong meta[9];
    meta[0] = (jlong) (intptr_t) owned;
    meta[1] = owned->width;
    meta[2] = owned->height;
    meta[3] = owned->linesize[0];
    meta[4] = owned->linesize[1];
    meta[5] = owned->linesize[2];
    meta[6] = bit_depth;
    meta[7] = pts;
    meta[8] = owned->color_range == AVCOL_RANGE_JPEG ? 1 : 0;
    (*env)->SetLongArrayRegion(env, meta_out, 0, 9, meta);
    return 0;
}

JNIEXPORT void JNICALL
Java_io_yash_meetube_tv_ShieldVp9Decoder_nativeReleaseFrame(JNIEnv *env, jclass clazz, jlong frame_ptr) {
    if (frame_ptr != 0) {
        AVFrame *frame = (AVFrame *) (intptr_t) frame_ptr;
        av_frame_free(&frame);
    }
}

JNIEXPORT void JNICALL
Java_io_yash_meetube_tv_ShieldVp9Decoder_nativeFlush(JNIEnv *env, jclass clazz, jlong handle) {
    FfVp9Context *c = (FfVp9Context *) (intptr_t) handle;
    if (c && c->codec_ctx) {
        avcodec_flush_buffers(c->codec_ctx);
    }
}

JNIEXPORT void JNICALL
Java_io_yash_meetube_tv_ShieldVp9Decoder_nativeDestroy(JNIEnv *env, jclass clazz, jlong handle) {
    FfVp9Context *c = (FfVp9Context *) (intptr_t) handle;
    if (!c) {
        return;
    }
    av_packet_free(&c->packet);
    av_frame_free(&c->tmp_frame);
    avcodec_free_context(&c->codec_ctx);
    free(c);
}
