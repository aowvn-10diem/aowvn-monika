// Phần Android giả cho test native: GL đếm đối tượng đang sống, loa giả bấm tay, lõi giả điều khiển được.
#pragma once
#include <atomic>
#include <cstddef>
#include <cstdint>
#include <string>

namespace gia {

struct Gl {
    int textures = 0, framebuffers = 0, renderbuffers = 0, programs = 0, shaders = 0;
    int uploads = 0;       // glTexSubImage2D
    int draws = 0;         // glDrawArrays
    void clearCounts() { uploads = draws = 0; }
};
extern Gl gl;
/** Lưu hình gần nhất lõi đưa lên (PPM), chỉ với lõi vẽ bằng CPU. */
void saveLastUpload(const char* path);

/** Loa giả: openManagedStream có thể hỏng; `pull` gọi hàm xin tiếng như luồng âm thanh của Android. */
struct Speaker {
    bool failOpen = false;
    int32_t sampleRate = 48000;
    int opened = 0;
    void* callback = nullptr;       // oboe::AudioStreamDataCallback*
    void* errorCallback = nullptr;  // oboe::AudioStreamErrorCallback*
    void* stream = nullptr;         // oboe::AudioStream* đang mở
    int32_t framesPerCallback = 0;
};
extern Speaker speaker;
void pull(int32_t frames, int16_t* out);
void unplug();

/**
 * Màn hình giả theo đúng cách Android xếp hình: mỗi nhịp quét lấy một hình trong hàng đợi, hàng đợi chứa tối đa hai hình, đầy thì
 * swap() đứng chờ. Hình được lấy ở nhịp nào thì lên màn ở nhịp kế. Luồng vẽ gọi step() rồi swap() như GLSurfaceView.
 */
struct Screen {
    void start(double hz);
    void stop();
    void swap();
    /** Chờ nhịp quét kế tiếp như Choreographer; sai nếu quá hạn. */
    bool waitTick(long& seen, int64_t timeoutUs);
    bool on = false;
    int presented = 0, repeated = 0; // hình mới lên màn; nhịp quét không có hình mới
};
extern Screen screen;

/** Lõi giả (loi-gia.cpp) đọc và ghi cấu trúc này qua ký hiệu chung. */
struct CoreControl {
    // Điều khiển
    double fps = 60, sampleRate = 44100;
    unsigned width = 256, height = 192;
    bool hw = false;
    bool needFullpath = false;
    bool wantBufferStatus = false;
    int geometryEvery = 0;          // đổi kích thước khung sau mỗi ngần này lượt (0 = không)
    double newSampleRate = 0;       // khác 0: lượt kế tiếp báo SET_SYSTEM_AV_INFO với tần số này
    double newFps = 0;
    unsigned minimumLatencyMs = 0;  // khác 0: lượt kế tiếp xin độ trễ âm thanh tối thiểu
    bool singleSamples = false;     // gửi tiếng bằng retro_audio_sample từng mẫu
    bool ignoreVideoEnable = false; // như PPSSPP, melonDS DS: không hỏi, khung nào cũng vẽ
    int dupeEvery = 0;              // như game 30 khung/giây: cứ ngần này lượt mới có hình mới, còn lại báo trùng (NULL)
    int samePictureEvery = 1;       // gửi hình ở mọi khung nhưng ngần này khung hình mới đổi một lần
    int workUs = 0;                 // giả lõi chạy nặng khi có vẽ
    bool keepRomCopies = false;     // như melonDS DS: giữ hai bản ROM trong vùng mmap riêng, bản hai sửa một trang và đệm thêm
    // Quan sát
    int runs = 0, rendered = 0, hiddenRuns = 0;
    bool bufferStatusAccepted = false, latencyAccepted = false;
    int statusCalls = 0;
    bool lastActive = false, lastUnderrun = false;
    unsigned lastOccupancy = 0;
    size_t loadedSize = 0;
    uint64_t loadedSum = 0;
    uint8_t* kept[2] = {};          // hai bản ROM lõi đang giữ
    long loadAnonKb = 0;            // RAM riêng của tiến trình lúc lõi đang nhận ROM
};
extern "C" CoreControl* monika_core_control();

extern std::string lastLog;

} // namespace gia
