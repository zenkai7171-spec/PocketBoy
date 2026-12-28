#include "oboe_audio.h"

#include <android/log.h>
#include <algorithm>
#include <chrono>
#include <cstring>
#include <thread>

#define LOG_TAG "PocketBoy-Oboe"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGW(...) __android_log_print(ANDROID_LOG_WARN, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

size_t SpscAudioRingBuffer::write(const int16_t* src, size_t frames) noexcept {
    if (!src || frames == 0) return 0;

    const size_t w = writePos_.load(std::memory_order_relaxed);
    const size_t r = readPos_.load(std::memory_order_acquire);
    const size_t freeFrames = kCapacityFrames - (w - r);
    const size_t toWrite = std::min(frames, freeFrames);
    if (toWrite == 0) return 0;

    const size_t idx = w & kMask;
    const size_t first = std::min(toWrite, kCapacityFrames - idx);
    std::memcpy(buffer_ + idx * 2, src, first * 2 * sizeof(int16_t));
    if (toWrite > first) {
        std::memcpy(buffer_, src + first * 2, (toWrite - first) * 2 * sizeof(int16_t));
    }

    writePos_.store(w + toWrite, std::memory_order_release);
    return toWrite;
}

size_t SpscAudioRingBuffer::read(int16_t* dst, size_t frames) noexcept {
    if (!dst || frames == 0) return 0;

    const size_t r = readPos_.load(std::memory_order_relaxed);
    const size_t w = writePos_.load(std::memory_order_acquire);
    const size_t avail = w - r;
    const size_t toRead = std::min(frames, avail);
    if (toRead == 0) return 0;

    const size_t idx = r & kMask;
    const size_t first = std::min(toRead, kCapacityFrames - idx);
    std::memcpy(dst, buffer_ + idx * 2, first * 2 * sizeof(int16_t));
    if (toRead > first) {
        std::memcpy(dst + first * 2, buffer_, (toRead - first) * 2 * sizeof(int16_t));
    }

    readPos_.store(r + toRead, std::memory_order_release);
    return toRead;
}

OboeAudioOutput::~OboeAudioOutput() {
    close();
}

bool OboeAudioOutput::openStreamLocked() {
    closeStreamLocked();

    auto tryOpen = [&](oboe::SharingMode sharingMode,
                       std::shared_ptr<oboe::AudioStream>& outStream) -> oboe::Result {
        oboe::AudioStreamBuilder builder;
        builder.setDirection(oboe::Direction::Output)
            ->setPerformanceMode(oboe::PerformanceMode::LowLatency)
            ->setSharingMode(sharingMode)
            ->setFormat(oboe::AudioFormat::I16)
            ->setChannelCount(oboe::ChannelCount::Stereo)
            ->setSampleRate(kSampleRate)
            ->setSampleRateConversionQuality(oboe::SampleRateConversionQuality::Medium)
            ->setUsage(oboe::Usage::Game)
            ->setContentType(oboe::ContentType::Music)
            ->setDataCallback(this)
            ->setErrorCallback(this);
        return builder.openStream(outStream);
    };

    std::shared_ptr<oboe::AudioStream> newStream;
    oboe::Result result = tryOpen(oboe::SharingMode::Exclusive, newStream);
    if (result != oboe::Result::OK || !newStream) {
        LOGW("Exclusive Oboe stream open failed (%s), retrying with Shared",
             oboe::convertToText(result));
        newStream.reset();
        result = tryOpen(oboe::SharingMode::Shared, newStream);
        if (result != oboe::Result::OK || !newStream) {
            LOGE("Failed to open Oboe stream: %s", oboe::convertToText(result));
            return false;
        }
    }

    const int32_t burst = std::max<int32_t>(1, newStream->getFramesPerBurst());
    const int32_t desiredBuffer = burst * 2;
    const auto bufResult = newStream->setBufferSizeInFrames(desiredBuffer);
    const int32_t actualBuffer = bufResult ? bufResult.value() : newStream->getBufferSizeInFrames();

    // Watermark balances low latency (~33-60 ms) against jitter/underruns on 1x DAC pacing.
    const int32_t targetFill = std::clamp(burst * 4, 1600, 3200);
    targetFillFrames_.store(targetFill, std::memory_order_release);

    ring_.reset();
    clearRequested_.store(false, std::memory_order_release);
    needsReopen_.store(false, std::memory_order_release);
    stream_ = std::move(newStream);
    streamOpen_.store(true, std::memory_order_release);

    LOGI("Oboe stream opened: api=%s sharing=%s perf=%s rate=%d burst=%d buf=%d/%d targetFill=%d",
         oboe::convertToText(stream_->getAudioApi()),
         oboe::convertToText(stream_->getSharingMode()),
         oboe::convertToText(stream_->getPerformanceMode()),
         stream_->getSampleRate(),
         burst,
         actualBuffer,
         stream_->getBufferCapacityInFrames(),
         targetFill);
    return true;
}

void OboeAudioOutput::closeStreamLocked() {
    streamOpen_.store(false, std::memory_order_release);
    if (stream_) {
        stream_->requestStop();
        stream_->close();
        stream_.reset();
    }
    ring_.reset();
    clearRequested_.store(false, std::memory_order_release);
}

bool OboeAudioOutput::start() {
    active_.store(true, std::memory_order_release);
    std::lock_guard<std::mutex> lock(streamMutex_);
    if (!stream_ || needsReopen_.load(std::memory_order_acquire)) {
        if (!openStreamLocked()) {
            return false;
        }
    }

    const oboe::StreamState state = stream_->getState();
    if (state == oboe::StreamState::Starting || state == oboe::StreamState::Started) {
        return true;
    }

    const oboe::Result result = stream_->requestStart();
    if (result != oboe::Result::OK) {
        LOGW("Oboe requestStart failed (%s), reopening stream", oboe::convertToText(result));
        if (!openStreamLocked()) {
            return false;
        }
        const oboe::Result retry = stream_->requestStart();
        if (retry != oboe::Result::OK) {
            LOGE("Oboe requestStart retry failed: %s", oboe::convertToText(retry));
            return false;
        }
    }
    return true;
}

void OboeAudioOutput::pause() {
    active_.store(false, std::memory_order_release);
    clearRequested_.store(true, std::memory_order_release);
    std::lock_guard<std::mutex> lock(streamMutex_);
    if (!stream_) {
        ring_.reset();
        clearRequested_.store(false, std::memory_order_release);
        return;
    }

    const oboe::StreamState state = stream_->getState();
    if (state == oboe::StreamState::Starting || state == oboe::StreamState::Started) {
        stream_->requestPause();
        oboe::StreamState nextState = state;
        stream_->waitForStateChange(state, &nextState, 50 * 1000000LL);
        stream_->requestFlush();
        if (nextState == oboe::StreamState::Paused ||
            nextState == oboe::StreamState::Flushed ||
            nextState == oboe::StreamState::Stopped ||
            nextState == oboe::StreamState::Closed) {
            ring_.reset();
            clearRequested_.store(false, std::memory_order_release);
        }
    } else if (state != oboe::StreamState::Closing) {
        ring_.reset();
        clearRequested_.store(false, std::memory_order_release);
    }
}

void OboeAudioOutput::close() {
    active_.store(false, std::memory_order_release);
    std::lock_guard<std::mutex> lock(streamMutex_);
    closeStreamLocked();
}

void OboeAudioOutput::setMuted(bool muted) {
    const bool prev = muted_.exchange(muted, std::memory_order_acq_rel);
    if (muted && !prev) {
        clear();
    }
}

void OboeAudioOutput::clear() {
    clearRequested_.store(true, std::memory_order_release);
}

bool OboeAudioOutput::writeFrames(const int16_t* samples, int frames, bool blocking) {
    if (muted_.load(std::memory_order_acquire) || !active_.load(std::memory_order_acquire)) {
        return false;
    }

    if (needsReopen_.load(std::memory_order_acquire) || !streamOpen_.load(std::memory_order_acquire)) {
        if (!start()) {
            return false;
        }
    }

    if (!samples || frames <= 0) {
        return streamOpen_.load(std::memory_order_acquire) &&
               active_.load(std::memory_order_acquire);
    }

    const int32_t targetFill = targetFillFrames_.load(std::memory_order_acquire);
    size_t writtenTotal = 0;
    const size_t total = static_cast<size_t>(frames);

    if (blocking) {
        const auto deadline = std::chrono::steady_clock::now() + std::chrono::milliseconds(60);
        while (writtenTotal < total &&
               active_.load(std::memory_order_acquire) &&
               !muted_.load(std::memory_order_acquire) &&
               !needsReopen_.load(std::memory_order_acquire)) {
            const size_t avail = ring_.available();
            const size_t remaining = total - writtenTotal;
            if (avail < static_cast<size_t>(targetFill)) {
                const size_t w = ring_.write(samples + writtenTotal * 2, remaining);
                writtenTotal += w;
                if (writtenTotal >= total) break;
            }
            if (std::chrono::steady_clock::now() >= deadline) {
                // Safety valve: don't stall emulation forever if the audio route hangs.
                ring_.write(samples + writtenTotal * 2, total - writtenTotal);
                return false;
            }
            std::this_thread::sleep_for(std::chrono::microseconds(500));
        }
        return active_.load(std::memory_order_acquire) &&
               !muted_.load(std::memory_order_acquire) &&
               !needsReopen_.load(std::memory_order_acquire);
    }

    // Non-blocking path (Fast-Forward): write whatever fits without stalling.
    ring_.write(samples, total);
    return false;
}

oboe::DataCallbackResult OboeAudioOutput::onAudioReady(
    oboe::AudioStream* /*stream*/,
    void* audioData,
    int32_t numFrames
) {
    auto* out = static_cast<int16_t*>(audioData);
    if (numFrames <= 0) {
        return oboe::DataCallbackResult::Continue;
    }

    if (clearRequested_.exchange(false, std::memory_order_acq_rel)) {
        ring_.consumerClear();
    }

    if (muted_.load(std::memory_order_acquire)) {
        std::memset(out, 0, static_cast<size_t>(numFrames) * kChannels * sizeof(int16_t));
        ring_.consumerClear();
        return oboe::DataCallbackResult::Continue;
    }

    const size_t read = ring_.read(out, static_cast<size_t>(numFrames));
    if (read < static_cast<size_t>(numFrames)) {
        std::memset(
            out + read * kChannels,
            0,
            (static_cast<size_t>(numFrames) - read) * kChannels * sizeof(int16_t)
        );
    }
    return oboe::DataCallbackResult::Continue;
}

void OboeAudioOutput::onErrorAfterClose(
    oboe::AudioStream* /*stream*/,
    oboe::Result error
) {
    LOGW("Oboe stream error after close (%s); scheduling reopen", oboe::convertToText(error));
    needsReopen_.store(true, std::memory_order_release);
}
