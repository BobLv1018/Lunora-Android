#include <jni.h>
#include <oboe/Oboe.h>
#include <android/log.h>
#include <cmath>
#include <memory>
#include "pcm_queue.h"

namespace {
using namespace oboe;
constexpr int kOpenSL = 1, kAAudio = 2, kDirect = 3;

struct Callback final : AudioStreamDataCallback, AudioStreamErrorCallback {
    melox::PcmQueue queue;
    std::atomic<bool> failed{false};
    Callback(int rate, int channels) : queue(rate, channels, rate / 6) {}

    DataCallbackResult onAudioReady(AudioStream *, void *data, int32_t frames) override {
        queue.render(static_cast<int16_t *>(data), frames);
        return DataCallbackResult::Continue;
    }
    void onErrorBeforeClose(AudioStream *, Result) override { failed.store(true); }
};

struct Output {
    std::shared_ptr<Callback> callback;
    std::shared_ptr<AudioStream> stream;
    bool started = false;
    ~Output() {
        if (stream) stream->close();
    }
    bool open(int mode, int rate, int channels) {
        callback = std::make_shared<Callback>(rate, channels);
        const auto api = mode == kOpenSL ? AudioApi::OpenSLES : AudioApi::AAudio;
        const bool direct = mode == kDirect;
        AudioStreamBuilder b;
        b.setDirection(Direction::Output)
            ->setAudioApi(api)
            ->setUsage(Usage::Media)
            ->setContentType(ContentType::Music)
            ->setPerformanceMode(PerformanceMode::LowLatency)
            ->setSharingMode(direct ? SharingMode::Exclusive : SharingMode::Shared)
            ->setFormat(AudioFormat::I16)
            ->setSampleRate(rate)
            ->setChannelCount(channels)
            ->setFormatConversionAllowed(!direct)
            ->setChannelConversionAllowed(false)
            ->setSampleRateConversionQuality(SampleRateConversionQuality::None)
            ->setDataCallback(callback)
            ->setErrorCallback(callback);
        const auto result = b.openStream(stream);
        if (result != Result::OK || !stream) {
            __android_log_print(ANDROID_LOG_WARN, "MeloXOutput", "Open failed mode=%d rate=%d result=%d", mode, rate, int(result));
            return false;
        }
        if (stream->getAudioApi() != api || stream->getFormat() != AudioFormat::I16 ||
            stream->getSampleRate() != rate || stream->getChannelCount() != channels) return false;
        // HyperOS can grant Shared even after an Exclusive request. Only accept that
        // route when the device reports the exact source rate. Never infer it from
        // the client stream rate, which may have an invisible resampler underneath.
        const int hardware = stream->getHardwareSampleRate();
        if (direct && (hardware > 0 ? hardware != rate : stream->getSharingMode() != SharingMode::Exclusive)) return false;
        const auto burst = stream->getFramesPerBurst();
        if (api == AudioApi::AAudio && burst > 0) stream->setBufferSizeInFrames(burst * 3);
        return true;
    }
};
Output *output(jlong h) { return reinterpret_cast<Output *>(h); }
} // namespace

#define PCM_JNI(name) Java_com_lladlam_melox_playback_NativePcm_##name
extern "C" JNIEXPORT jlong JNICALL PCM_JNI(open)(JNIEnv *, jobject, jint mode, jint rate, jint channels) {
    if (rate < 8000 || rate > 192000 || channels < 1 || channels > 2 || mode < kOpenSL || mode > kDirect) return 0;
    try {
        std::unique_ptr<Output> o(new Output);
        if (!o->open(mode, rate, channels)) return 0;
        return reinterpret_cast<jlong>(o.release());
    } catch (...) { return 0; }
}
extern "C" JNIEXPORT jint JNICALL PCM_JNI(write)(JNIEnv *env, jobject, jlong h, jobject buffer, jint pos, jint bytes) {
    auto &c = *output(h)->callback;
    const int stride = c.queue.channels * sizeof(int16_t);
    if (c.failed.load() || pos < 0 || bytes < 0 || bytes % stride != 0 ||
        jlong(pos) + bytes > env->GetDirectBufferCapacity(buffer)) return -1;
    auto *data = static_cast<uint8_t *>(env->GetDirectBufferAddress(buffer));
    return data ? c.queue.write(data + pos, bytes / stride) * stride : -1;
}
extern "C" JNIEXPORT jboolean JNICALL PCM_JNI(play)(JNIEnv *, jobject, jlong h) {
    auto &o = *output(h);
    if (o.callback->failed.load()) return false;
    if (!o.started) o.started = o.stream->requestStart() == oboe::Result::OK;
    return o.started;
}
extern "C" JNIEXPORT jboolean JNICALL PCM_JNI(pause)(JNIEnv *, jobject, jlong h) {
    auto &o = *output(h);
    if (!o.started) return true;
    o.started = false;
    return o.stream->pause() == oboe::Result::OK;
}
extern "C" JNIEXPORT jboolean JNICALL PCM_JNI(flush)(JNIEnv *, jobject, jlong h) {
    auto &o = *output(h);
    if (o.started && o.stream->pause() != oboe::Result::OK) return false;
    o.started = false;
    if (o.stream->flush() != oboe::Result::OK) return false;
    o.callback->queue.reset();
    return true;
}
extern "C" JNIEXPORT void JNICALL PCM_JNI(volume)(JNIEnv *, jobject, jlong h, jfloat v) {
    output(h)->callback->queue.volume = std::isfinite(v) ? std::max(0.f, std::min(1.f, v)) : 0.f;
}
extern "C" JNIEXPORT jlong JNICALL PCM_JNI(frames)(JNIEnv *, jobject, jlong h) {
    auto &c = *output(h)->callback;
    return c.failed.load() ? -1 : c.queue.played.load(std::memory_order_acquire);
}
extern "C" JNIEXPORT jboolean JNICALL PCM_JNI(exclusive)(JNIEnv *, jobject, jlong h) {
    return output(h)->stream->getSharingMode() == oboe::SharingMode::Exclusive;
}
extern "C" JNIEXPORT void JNICALL PCM_JNI(close)(JNIEnv *, jobject, jlong h) {
    delete output(h);
}
