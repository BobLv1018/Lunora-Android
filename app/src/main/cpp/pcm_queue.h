#pragma once

#include <algorithm>
#include <atomic>
#include <cstdint>
#include <cstring>
#include <vector>

namespace melox {
// SPSC, one decoder writer and one real-time output reader. Counters are in complete
// frames, even when a partial Media3 write straddles the end of the ring.
class PcmQueue {
public:
    const int rate, channels, capacity;
    explicit PcmQueue(int hz, int count, int frames)
        : rate(hz), channels(count), capacity(frames), data(frames * count) {}

    int write(const void *source, int frames) {
        const auto end = written.load(std::memory_order_relaxed);
        const int free = capacity - static_cast<int>(end - read.load(std::memory_order_acquire));
        const int n = std::min(frames, free);
        if (n <= 0) return 0;
        const int index = static_cast<int>(end % capacity);
        const int first = std::min(n, capacity - index);
        const int stride = channels * sizeof(int16_t);
        std::memcpy(data.data() + index * channels, source, first * stride);
        if (n > first) std::memcpy(data.data(), static_cast<const uint8_t *>(source) + first * stride, (n - first) * stride);
        written.store(end + n, std::memory_order_release);
        return n;
    }

    void render(int16_t *out, int frames) {
        const auto start = read.load(std::memory_order_relaxed);
        // A buffer has not played just because the application enqueued it. Acknowledge
        // the previous burst and never advance the Media3 clock on inserted silence.
        played.store(start, std::memory_order_release);
        const int n = std::min(frames, static_cast<int>(written.load(std::memory_order_acquire) - start));
        const float target = volume.load(std::memory_order_relaxed);
        const float step = 200.f / rate; // 5 ms full-scale gain ramp
        int index = static_cast<int>(start % capacity);
        for (int i = 0; i < n; ++i) {
            gain += std::max(-step, std::min(step, target - gain));
            for (int c = 0; c < channels; ++c) {
                out[i * channels + c] = static_cast<int16_t>(data[index * channels + c] * gain);
            }
            if (++index == capacity) index = 0;
        }
        read.store(start + n, std::memory_order_release);
        if (n < frames) {
            std::memset(out + n * channels, 0, (frames - n) * channels * sizeof(int16_t));
            gain = 0.f; // Fade back in after starvation instead of jumping from silence.
        }
    }

    // Only called after pausing and synchronously stopping callbacks.
    void reset() {
        written = 0;
        read = 0;
        played = 0;
        gain = 0.f;
    }

    std::atomic<float> volume{1.f};
    std::atomic<int64_t> played{0};
    std::atomic<int64_t> written{0};
private:
    std::atomic<int64_t> read{0};
    std::vector<int16_t> data;
    float gain = 0.f;
};
} // namespace melox
