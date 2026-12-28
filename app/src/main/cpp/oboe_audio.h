#ifndef MGBA_ANDROID_OBOE_AUDIO_H
#define MGBA_ANDROID_OBOE_AUDIO_H

#include <atomic>
#include <cstddef>
#include <cstdint>
#include <memory>
#include <mutex>

#include <oboe/Oboe.h>

/**
 * Lock-free single-producer / single-consumer ring buffer for interleaved
 * stereo PCM16 frames (1 frame = 2 int16_t samples).
 */
class SpscAudioRingBuffer {
public:
    static constexpr size_t kCapacityFrames = 8192; // Power of 2 (~170 ms at 48 kHz)
    static constexpr size_t kMask = kCapacityFrames - 1;

    size_t available() const noexcept {
        return writePos_.load(std::memory_order_acquire) -
               readPos_.load(std::memory_order_acquire);
    }

    size_t freeSpace() const noexcept {
        const size_t used = available();
        return used >= kCapacityFrames ? 0 : (kCapacityFrames - used);
    }

    // Called only by the emulation (producer) thread.
    size_t write(const int16_t* src, size_t frames) noexcept;

    // Called only by the Oboe audio callback (consumer) thread.
    size_t read(int16_t* dst, size_t frames) noexcept;

    // Called only by the consumer thread to drop queued audio without locks.
    void consumerClear() noexcept {
        readPos_.store(writePos_.load(std::memory_order_acquire), std::memory_order_release);
    }

    // Safe only when the stream is stopped/paused (no concurrent callback).
    void reset() noexcept {
        readPos_.store(0, std::memory_order_relaxed);
        writePos_.store(0, std::memory_order_relaxed);
    }

private:
    alignas(64) std::atomic<size_t> writePos_{0};
    alignas(64) std::atomic<size_t> readPos_{0};
    int16_t buffer_[kCapacityFrames * 2]{};
};

/**
 * Low-latency Oboe (AAudio) 48 kHz stereo PCM16 output fed through a lock-free
 * ring buffer. Provides optional watermark pacing on the producer thread so
 * 1x emulation stays locked to the hardware DAC clock (~59.7275 Hz) without
 * blocking during Fast-Forward or when muted.
 */
class OboeAudioOutput : public oboe::AudioStreamDataCallback,
                        public oboe::AudioStreamErrorCallback {
public:
    static constexpr int32_t kSampleRate = 48000;
    static constexpr int32_t kChannels = 2;

    OboeAudioOutput() = default;
    ~OboeAudioOutput() override;

    OboeAudioOutput(const OboeAudioOutput&) = delete;
    OboeAudioOutput& operator=(const OboeAudioOutput&) = delete;

    bool start();
    void pause();
    void close();

    void setMuted(bool muted);
    void clear();

    /**
     * Pushes interleaved stereo PCM16 frames to the lock-free ring buffer.
     * When blocking is true (unmuted 1x playback), waits until ring fill drops
     * to the target watermark so emulation speed locks to the DAC clock.
     * Returns true if DAC pacing was active, false if caller should pace monotonically.
     */
    bool writeFrames(const int16_t* samples, int frames, bool blocking);

    oboe::DataCallbackResult onAudioReady(
        oboe::AudioStream* stream,
        void* audioData,
        int32_t numFrames
    ) override;

    void onErrorAfterClose(
        oboe::AudioStream* stream,
        oboe::Result error
    ) override;

private:
    bool openStreamLocked();
    void closeStreamLocked();

    std::mutex streamMutex_;
    std::shared_ptr<oboe::AudioStream> stream_;

    SpscAudioRingBuffer ring_;
    std::atomic<bool> active_{false};
    std::atomic<bool> streamOpen_{false};
    std::atomic<bool> muted_{false};
    std::atomic<bool> clearRequested_{false};
    std::atomic<bool> needsReopen_{false};
    std::atomic<int32_t> targetFillFrames_{2400};
};

#endif // MGBA_ANDROID_OBOE_AUDIO_H
