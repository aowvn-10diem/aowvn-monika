/*
 * Test native của libretrodroid chạy trên máy tính, không cần Android: dùng đúng mã trong src/main/cpp, chỉ thay GL, loa và lõi bằng bản giả.
 * Mỗi ca chạy trong một tiến trình riêng (chay.sh) để một ca sập không che ca khác.
 */
#include <atomic>
#include <chrono>
#include <cstdio>
#include <cstdlib>
#include <dlfcn.h>
#include <fstream>
#include <functional>
#include <map>
#include <thread>
#include <unistd.h>
#include <vector>

#include "gia.h"
#include "libretrodroid.h"
#include "environment.h"
#include <android/input.h>
#include <android/keycodes.h>

using namespace libretrodroid;
using namespace std::chrono_literals;

static int failures = 0;
#define DUNG(dk, ...) do { if (!(dk)) { failures++; fprintf(stderr, "  HỎNG %s:%d %s — ", __FILE__, __LINE__, #dk); fprintf(stderr, __VA_ARGS__); fputc('\n', stderr); } } while (0)

static gia::CoreControl& loi() { return *gia::monika_core_control(); }
static LibretroDroid& may() { return LibretroDroid::getInstance(); }
static std::string soPath;

static std::string tepRom(size_t size) {
    std::string path = "/tmp/monika-rom-" + std::to_string(getpid()) + ".bin";
    std::vector<char> block(1 << 20);
    std::ofstream out(path, std::ios::binary);
    for (size_t done = 0; done < size; done += block.size()) {
        for (size_t i = 0; i < block.size(); i++) block[i] = (char) (done / 7 + i * 13);
        out.write(block.data(), std::min(block.size(), size - done));
    }
    return path;
}

static void mo(float hz = 60, size_t romSize = 4096, bool lowLatency = false) {
    may().create(3, soPath, "/tmp", "/tmp", {}, ShaderManager::Config { ShaderManager::Type::SHADER_DEFAULT }, hz, lowLatency, false, false, true, std::nullopt, "vi");
    std::string rom = tepRom(romSize);
    may().loadGameFromPath(rom);
    unlink(rom.c_str());
    may().onSurfaceCreated();
    may().onSurfaceChanged(720, 480);
    may().resume();
}

/** Một khung hình của màn 60 Hz: lõi chạy một lượt, loa lấy đúng lượng tiếng của 1/60 giây. */
static void khung(int n, int32_t loaLay = 800) {
    std::vector<int16_t> out(loaLay * 2 + 2);
    for (int i = 0; i < n; i++) {
        may().step();
        gia::pull(loaLay, out.data());
    }
}

// ---- Văng ----

static void loa_khong_mo_duoc() {
    gia::speaker.failOpen = true;
    mo();
    for (int i = 0; i < 5; i++) may().step();
    may().setFrameSpeed(2);
    may().pause();
    may().resume();
    DUNG(loi().runs == 5, "game phải chạy tiếp không tiếng, đã chạy %d lượt", loi().runs);
}

static void rut_tai_nghe_luc_dang_choi() {
    mo();
    std::atomic<bool> xong { false };
    std::thread android([&] { for (int i = 0; i < 200; i++) gia::unplug(); xong = true; });
    while (!xong) may().step();
    android.join();
    DUNG(gia::speaker.opened > 200, "loa phải được mở lại, mới mở %d lần", gia::speaker.opened);
}

static void tua_4x_tan_so_cao_khong_tran() {
    loi().sampleRate = 131072; // mGBA trả mức này khi game chỉnh SOUNDBIAS
    mo();
    may().setFrameSpeed(4);
    std::vector<int16_t> out(8192 * 2);
    for (int i = 0; i < 20; i++) { may().step(); gia::pull(gia::speaker.framesPerCallback, out.data()); }
    // Loa bluetooth xin một cụm lớn.
    gia::pull(8192, out.data());
}

static void loa_xin_cuc_it_mau() {
    loi().sampleRate = 11025;
    mo();
    int16_t out[4];
    for (int i = 0; i < 200; i++) { if (i % 50 == 0) may().step(); gia::pull(1, out); }
}

static void bam_phim_luc_ra_nen() {
    mo();
    std::atomic<bool> xong { false };
    std::thread ui([&] { for (int i = 0; i < 400; i++) { may().pause(); may().resume(); } xong = true; });
    while (!xong) {
        may().onKeyEvent(0, AKEY_EVENT_ACTION_DOWN, AKEYCODE_BUTTON_A);
        may().onMotionEvent(0, Input::MOTION_SOURCE_DPAD, 1, 0);
        may().onTouchEvent(0.5, 0.5);
        may().onKeyEvent(0, AKEY_EVENT_ACTION_UP, AKEYCODE_BUTTON_A);
    }
    ui.join();
}

// ---- Tiếng ----

static void tieng_gui_tung_mau_van_nghe_duoc() {
    loi().singleSamples = true;
    mo();
    khung(30);
    std::vector<int16_t> out(1600);
    may().step();
    gia::pull(800, out.data());
    int co = 0;
    for (int16_t v : out) co += v != 0;
    DUNG(co > 1000, "tiếng gửi bằng retro_audio_sample phải ra loa, chỉ %d/1600 mẫu khác 0", co);
}

static void doi_tan_so_giua_game() {
    loi().sampleRate = 65536;
    mo();
    khung(120);
    loi().newSampleRate = 32768;
    khung(120);
    auto truoc = may().audio->getMissingSamples();
    khung(300);
    auto hut = may().audio->getMissingSamples() - truoc;
    DUNG(hut < 3000, "sau khi lõi đổi tần số, loa vẫn hút theo tần số cũ: hụt %llu mẫu trong 5 giây", hut);
}

static void doi_toc_do_khung_giua_game() {
    mo(120);
    may().step();
    loi().newFps = 50;
    may().step();
    may().step();
    DUNG(std::abs(may().fpsSync->getFrameMicros() - 20000) < 50, "game chuyển sang 50 Hz mà nhịp vẫn %lld µs", may().fpsSync->getFrameMicros());
}

static void lo_choi_du_nhanh_thi_khong_hut_tieng() {
    mo();
    khung(600);
    DUNG(may().audio->getMissingSamples() < 200, "máy chạy đủ 60 khung mà vẫn hụt %llu mẫu", may().audio->getMissingSamples());
}

static void bao_muc_dem_am_thanh_cho_loi() {
    loi().wantBufferStatus = true;
    mo();
    DUNG(loi().bufferStatusAccepted, "lõi xin theo dõi bộ đệm âm thanh để tự bỏ khung thì phải được nhận");
    khung(60);
    DUNG(loi().statusCalls >= 59, "phải báo trước mỗi khung, mới báo %d lần", loi().statusCalls);
    DUNG(loi().lastActive && !loi().lastUnderrun && loi().lastOccupancy >= 25 && loi().lastOccupancy <= 75,
         "chạy đủ nhanh: active=%d underrun=%d mức=%u", loi().lastActive, loi().lastUnderrun, loi().lastOccupancy);
    std::vector<int16_t> out(1600);
    for (int i = 0; i < 12; i++) gia::pull(800, out.data()); // lõi chậm: loa hút cạn
    may().step();
    DUNG(loi().lastUnderrun && loi().lastOccupancy < 25, "bộ đệm cạn phải báo để lõi bỏ khung: underrun=%d mức=%u", loi().lastUnderrun, loi().lastOccupancy);
    may().setFrameSpeed(3);
    may().step();
    DUNG(!loi().lastActive, "đang tua nhanh thì bộ đệm không nói lên tốc độ máy, phải báo active=false");
    DUNG(!loi().lastUnderrun, "loa chưa chạy hoặc đang tua mà báo hụt thì lõi PS1 giữ cờ bỏ hình mãi, game không lật hình đứng im");
}

static void loi_xin_dem_dai_hon() {
    mo(60, 4096, true);
    auto truoc = may().audio->fifoBuffer->getBufferCapacityInFrames();
    loi().minimumLatencyMs = 96;
    may().step();
    may().step();
    DUNG(loi().latencyAccepted, "phải nhận SET_MINIMUM_AUDIO_LATENCY");
    auto sau = may().audio->fifoBuffer->getBufferCapacityInFrames();
    double ms = sau / 2.0 / 2.0 / 44100 * 1000; // hai kênh, mức giữ trung bình là nửa bộ đệm
    DUNG(sau > truoc && ms >= 90, "bộ đệm phải dài ra theo yêu cầu: %u → %u (giữ trung bình %.0f ms)", truoc, sau, ms);
}

// ---- Mượt ----

static void tua_nhanh_chi_ve_khung_cuoi() {
    for (bool hw : { false, true }) {
        loi() = {};
        loi().hw = hw;
        mo();
        may().step();
        may().setFrameSpeed(4);
        gia::gl.clearCounts();
        int ve = loi().rendered, chay = loi().runs;
        may().step();
        DUNG(loi().runs - chay == 4, "tua 4x phải chạy 4 khung, chạy %d", loi().runs - chay);
        DUNG(loi().rendered - ve == 1, "hw=%d: lõi chỉ cần vẽ khung cuối, đã vẽ %d", hw, loi().rendered - ve);
        DUNG(gia::gl.draws == 1, "hw=%d: màn chỉ hiện một khung mà vẽ %d", hw, gia::gl.draws);
        may().destroy();
    }
}

static void tua_nhanh_khong_mat_hinh_khi_khung_cuoi_trung() {
    for (bool hw : { false, true }) {
        loi() = {};
        loi().hw = hw;
        loi().ignoreVideoEnable = true;
        loi().dupeEvery = 4;
        loi().runs = 1; // hình mới rơi vào khung thứ ba trong mỗi lượt bốn khung, khung cuối báo trùng
        mo();
        may().setFrameSpeed(4);
        gia::gl.clearCounts();
        for (int i = 0; i < 5; i++) may().step();
        DUNG(gia::gl.draws == 5, "hw=%d: mỗi lượt đều có hình mới mà chỉ lên màn %d/5", hw, gia::gl.draws);
        may().destroy();
    }
}

static void may_120hz_qua_cham_khong_mat_nua_so_hinh() {
    loi().workUs = 25000;
    mo(120);
    for (int i = 0; i < 10; i++) may().step();
    int truoc = loi().runs;
    for (int i = 0; i < 10; i++) may().step();
    DUNG(loi().runs - truoc <= 11, "máy quá tải trên màn 120 Hz: %d khung trong 10 lượt vẽ, tức gần nửa số khung không lên màn", loi().runs - truoc);
}

static void man_60hz_lech_nhe_khong_thua_khung() {
    FPSSync nhip(59.94, 60);
    TimePoint t = std::chrono::steady_clock::now();
    nhip.reset();
    nhip.lastFrame = t;
    int thua = 0;
    for (int i = 0; i < 60 * 600; i++) { // 10 phút ở 59,8 Hz thật, máy báo 60; cứ 5 giây trễ một khung rồi hàng đợi trả lại
        double ms = 1000 / 59.8;
        if (i % 300 == 100) ms *= 1.9;
        if (i % 300 == 101) ms *= 0.1;
        t += std::chrono::microseconds((long) (ms * 1000));
        thua += nhip.advanceWithVSync(t) - 1;
    }
    DUNG(thua == 0, "chạy thừa %d khung trong 10 phút, mỗi khung thừa là một lần giật", thua);
}

static void man_tu_len_120hz_khong_lam_game_chay_gap_doi() {
    mo(60); // lúc mở game máy báo 60 Hz, chạm vào màn thì máy tự lên 120 Hz mà không báo
    auto batDau = std::chrono::steady_clock::now();
    for (int i = 0; i < 240; i++) { may().step(); std::this_thread::sleep_until(batDau + (i + 1) * 8333us); }
    double giay = std::chrono::duration<double>(std::chrono::steady_clock::now() - batDau).count();
    DUNG(loi().runs / giay < 75, "game 60 khung/giây đang chạy %.0f khung/giây", loi().runs / giay);
    may().setRefreshRate(60);
    DUNG(may().fpsSync->useVSync, "màn về 60 Hz thì khớp vsync lại");
    may().setRefreshRate(120);
    DUNG(!may().fpsSync->useVSync, "màn 120 Hz thì chạy theo đồng hồ");
}

static void khung_khung_thi_duoi_kip() {
    mo();
    for (int i = 0; i < 20; i++) { khung(1); std::this_thread::sleep_for(16ms); }
    std::this_thread::sleep_for(40ms); // Android chen ngang hơn hai khung
    int truoc = loi().runs;
    for (int i = 0; i < 6; i++) { may().step(); std::this_thread::sleep_for(16ms); }
    DUNG(loi().runs - truoc >= 7, "khựng 40 ms thì game phải đuổi lại giờ thật, 6 lượt vẽ mới chạy %d khung", loi().runs - truoc);
    DUNG(loi().runs - truoc <= 9, "không được chạy vọt: %d khung trong 6 lượt", loi().runs - truoc);
}

static void man_len_hinh_cham_ma_loi_nhe_thi_giu_toc_do() {
    for (bool hw : { false, true }) {
        loi() = {};
        loi().hw = hw;
        mo();
        khung(20);
        auto batDau = std::chrono::steady_clock::now();
        int truoc = loi().runs;
        for (int i = 0; i < 100; i++) { may().step(); std::this_thread::sleep_until(batDau + (i + 1) * 28ms); } // đẩy hình lên màn mất 28 ms
        double tocDo = (loi().runs - truoc) / std::chrono::duration<double>(std::chrono::steady_clock::now() - batDau).count();
        if (hw) DUNG(tocDo < 42, "lõi vẽ bằng GPU thì chạy thêm khung là thêm việc cho GPU đang nghẽn: %.0f khung/giây", tocDo);
        else DUNG(tocDo > 55, "lõi còn dư sức mà game chỉ chạy %.0f khung/giây vì màn lên hình chậm", tocDo);
        may().destroy();
    }
}

static void may_qua_cham_thi_khong_chay_gap_doi() {
    loi().workUs = 25000; // lõi cần 25 ms cho khung 16,7 ms và không bỏ vẽ được
    mo();
    for (int i = 0; i < 10; i++) may().step();
    int truoc = loi().runs;
    for (int i = 0; i < 10; i++) may().step();
    DUNG(loi().runs - truoc == 10, "máy đã quá tải, chạy thêm khung chỉ làm hình giật hơn: %d khung trong 10 lượt", loi().runs - truoc);
}

// ---- RAM ----

static long anonKb() {
    std::ifstream f("/proc/self/status");
    for (std::string line; std::getline(f, line);) if (line.rfind("RssAnon:", 0) == 0) return std::stol(line.substr(8));
    return 0;
}

static void nap_rom_khong_nhan_doi_ram() {
    const size_t size = 96u << 20;
    long truoc = anonKb();
    mo(60, size);
    double lan = (loi().loadAnonKb - truoc) / 1024.0 / 96;
    DUNG(loi().loadedSize == size, "lõi nhận %zu byte", loi().loadedSize);
    uint64_t sum = 0;
    for (size_t done = 0; done < size; done++) sum = sum * 31 + (uint8_t) (char) (done / (1 << 20) * (1 << 20) / 7 + done % (1 << 20) * 13);
    DUNG(loi().loadedSum == sum, "nội dung ROM tới lõi bị sai");
    DUNG(lan < 1.3, "lúc nạp ROM 96 MB, RAM riêng tăng %.1f lần cỡ ROM (lõi chỉ cần 1 lần)", lan);
}

/** Lõi giữ hai bản ROM: sau khi nạp và sau khi chơi lại, RAM riêng không được còn bản nào, mà nội dung lõi đọc được phải y nguyên. */
static void nap_rom_loi_giu_ban_sao_khong_ton_ram() {
    const size_t size = 96u << 20;
    loi().keepRomCopies = true;
    may().create(3, soPath, "/tmp", "/tmp", {}, ShaderManager::Config { ShaderManager::Type::SHADER_DEFAULT }, 60, false, false, false, true, std::nullopt, "vi");
    std::string rom = tepRom(size);
    long truoc = anonKb();
    may().loadGameFromPath(rom);
    for (int lan = 0; lan < 2; lan++) {
        double con = (anonKb() - truoc) / 1024.0 / 96;
        DUNG(con < 0.1, "lần %d: lõi còn giữ %.2f lần cỡ ROM trong RAM riêng", lan, con);
        std::ifstream f(rom, std::ios::binary);
        std::vector<char> goc(1 << 20);
        bool giong = true;
        for (size_t at = 0; f.read(goc.data(), goc.size()); at += goc.size()) {
            giong &= memcmp(loi().kept[0] + at, goc.data(), goc.size()) == 0;
            if (at == 0) memset(goc.data() + 0x4000, 0xAB, 0x800);
            giong &= memcmp(loi().kept[1] + at, goc.data(), goc.size()) == 0;
        }
        DUNG(giong, "lần %d: nội dung ROM lõi đọc được đã đổi", lan);
        DUNG(loi().kept[1][size] == 0 && loi().kept[1][size * 2 - 1] == 0, "phần đệm sau ROM phải còn là số 0");
        loi().kept[0][50u << 20] ^= 0xFF; // lõi sửa ROM của nó: tệp người chơi không được đổi
        f.clear(); f.seekg(50u << 20);
        DUNG((uint8_t) f.get() == (uint8_t) ~loi().kept[0][50u << 20], "ghi vào bản của lõi làm đổi tệp game");
        loi().kept[0][50u << 20] ^= 0xFF;
        may().reset();
    }
    unlink(rom.c_str());
    may().destroy();
}

static void rom_rong_va_rom_mat() {
    mo(60, 0);
    DUNG(loi().loadedSize == 0, "ROM rỗng");
    may().destroy();
    may().create(3, soPath, "/tmp", "/tmp", {}, ShaderManager::Config { ShaderManager::Type::SHADER_DEFAULT }, 60, false, false, false, true, std::nullopt, "vi");
    bool nem = false;
    try { may().loadGameFromPath("/tmp/khong-co-tep-nay.gba"); } catch (const std::exception&) { nem = true; }
    DUNG(nem, "ROM không đọc được phải ném lỗi để app báo cho người chơi");
}

/** Nạp trước lõi ở luồng khác: dùng lại được ngay, và thoát game thì lõi vẫn bị gỡ hẳn như khi không nạp trước. */
static void nap_truoc_loi_khong_giu_loi_lai() {
    auto con = [] { void* h = dlopen(soPath.c_str(), RTLD_NOLOAD | RTLD_LAZY); if (h) dlclose(h); return h != nullptr; };
    std::thread nen([] { Core::preload(soPath); Core::preload("/tmp/khong-co-loi-nay.so"); });
    mo();
    nen.join();
    khung(5);
    DUNG(loi().runs >= 5, "nạp trước xong game phải chạy như thường");
    may().destroy();
    DUNG(!con(), "nạp trước tới muộn không được giữ lõi lại");
    Core::preload(soPath);
    DUNG(con(), "nạp trước phải đưa lõi vào bộ nhớ");
    mo();
    khung(2);
    may().destroy();
    DUNG(!con(), "thoát game mà lõi còn nằm trong bộ nhớ");

    // Lúc chờ đoán nhầm lõi: mở lõi khác thì lõi đoán nhầm phải được bỏ ra.
    std::string khac = "/tmp/loi-khac-" + std::to_string(getpid()) + ".so";
    { std::ifstream in(soPath, std::ios::binary); std::ofstream(khac, std::ios::binary) << in.rdbuf(); }
    Core::preload(khac);
    Core::preload(soPath);
    void* nham = dlopen(khac.c_str(), RTLD_NOLOAD | RTLD_LAZY);
    unlink(khac.c_str());
    DUNG(!nham, "lõi đoán nhầm còn chiếm bộ nhớ");
    mo();
    khung(2);
    may().destroy();
    DUNG(!con(), "thoát game mà lõi còn nằm trong bộ nhớ sau khi đoán nhầm");
}

// ---- Độ trễ ----

/** Chơi một quãng trên màn giả, trả số trung bình µs từ lúc đọc phím tới lúc hình lên màn (bỏ nửa giây đầu). */
static long long choiTrenMan(double hz, double giay, int workUs) {
    loi().workUs = workUs;
    mo(hz);
    gia::screen.start(hz);
    std::atomic<bool> xong { false };
    std::thread loa([&] { int16_t out[960]; while (!xong) { gia::pull(480, out); std::this_thread::sleep_for(10ms); } });
    auto dau = std::chrono::steady_clock::now();
    bool daBo = false;
    while (std::chrono::steady_clock::now() - dau < std::chrono::duration<double>(giay)) {
        may().step();
        gia::screen.swap();
        if (!daBo && std::chrono::steady_clock::now() - dau > 500ms) { may().presentTracker.take(); daBo = true; }
    }
    xong = true;
    loa.join();
    gia::screen.stop();
    return may().presentTracker.take().showUs;
}

static void man_60hz_khong_don_hinh() {
    long long us = choiTrenMan(60, 2, 2000);
    DUNG(us > 0 && us < 42000, "đọc phím tới hình lên màn %lld µs; một khung chờ quét và một khung quét là khoảng 33000", us);
    DUNG(loi().runs > 112 && loi().runs < 128, "game phải giữ 60 khung/giây, 2 giây chạy %d khung", loi().runs);
}

static void man_120hz_khong_giu_hinh_lai() {
    long long us = choiTrenMan(120, 2, 2000);
    DUNG(us > 0 && us < 21000, "đọc phím tới hình lên màn %lld µs; màn 120 Hz chỉ cần khoảng 15000", us);
    DUNG(loi().runs > 112 && loi().runs < 128, "game phải giữ 60 khung/giây, 2 giây chạy %d khung", loi().runs);
}

/** Bấm rồi nhả nhanh hơn một khung hình, lúc luồng vẽ đang chờ nhịp: game vẫn phải thấy phím đúng một khung. */
static void cham_nhanh_hon_mot_khung_khong_mat() {
    mo();
    may().step();
    may().onKeyEvent(0, AKEY_EVENT_ACTION_DOWN, AKEYCODE_BUTTON_A);
    may().onKeyEvent(0, AKEY_EVENT_ACTION_UP, AKEYCODE_BUTTON_A);
    may().onTouchEvent(0, 0);
    may().onTouchEvent(10, 10);
    may().step();
    DUNG(may().handleSetInputState(0, RETRO_DEVICE_JOYPAD, 0, RETRO_DEVICE_ID_JOYPAD_A) == 1, "khung đầu phải thấy phím A");
    may().step();
    DUNG(may().handleSetInputState(0, RETRO_DEVICE_JOYPAD, 0, RETRO_DEVICE_ID_JOYPAD_A) == 0, "khung sau phải thấy đã nhả");
    DUNG(may().handleSetInputState(0, RETRO_DEVICE_POINTER, 0, RETRO_DEVICE_ID_POINTER_PRESSED) == 1, "chạm phải tới game");
    may().step();
    DUNG(may().handleSetInputState(0, RETRO_DEVICE_POINTER, 0, RETRO_DEVICE_ID_POINTER_PRESSED) == 0, "rồi mới nhấc tay");
}

/** Game 30 hình/giây và màn chờ đứng yên: chỉ đưa lên màn hình thật sự mới, game vẫn đủ 60 khung/giây. */
static void hinh_khong_doi_thi_khong_dua_len_man() {
    loi().samePictureEvery = 2;
    mo();
    gia::screen.start(60);
    auto dau = std::chrono::steady_clock::now();
    int lan = 0;
    while (std::chrono::steady_clock::now() - dau < 2s) { may().stepUntilPicture(); gia::screen.swap(); lan++; }
    DUNG(lan > 50 && lan < 68, "2 giây game 30 hình/giây cần 60 lần đưa hình, thấy %d", lan);
    DUNG(loi().runs > 108 && loi().runs < 130, "game phải giữ 60 khung/giây, thấy %d khung trong 2 giây", loi().runs);
    loi().samePictureEvery = 1000000;
    int veTruoc = gia::gl.draws;
    lan = 0;
    dau = std::chrono::steady_clock::now();
    while (std::chrono::steady_clock::now() - dau < 1s) { may().stepUntilPicture(); gia::screen.swap(); lan++; }
    gia::screen.stop();
    DUNG(lan > 15 && lan < 26, "màn đứng yên 1 giây cần khoảng 20 lần, thấy %d", lan);
    DUNG(gia::gl.draws - veTruoc >= lan, "lần nào đưa lên cũng phải vẽ lại, không được đưa bộ đệm cũ");
}

int main(int argc, char** argv) {
    std::map<std::string, std::function<void()>> ca {
#define CA(t) { #t, t }
        CA(loa_khong_mo_duoc), CA(rut_tai_nghe_luc_dang_choi), CA(tua_4x_tan_so_cao_khong_tran), CA(loa_xin_cuc_it_mau), CA(bam_phim_luc_ra_nen),
        CA(tieng_gui_tung_mau_van_nghe_duoc), CA(doi_tan_so_giua_game), CA(doi_toc_do_khung_giua_game), CA(lo_choi_du_nhanh_thi_khong_hut_tieng),
        CA(bao_muc_dem_am_thanh_cho_loi), CA(loi_xin_dem_dai_hon), CA(tua_nhanh_chi_ve_khung_cuoi), CA(tua_nhanh_khong_mat_hinh_khi_khung_cuoi_trung),
        CA(may_120hz_qua_cham_khong_mat_nua_so_hinh), CA(man_60hz_lech_nhe_khong_thua_khung), CA(man_tu_len_120hz_khong_lam_game_chay_gap_doi),
        CA(khung_khung_thi_duoi_kip),
        CA(man_len_hinh_cham_ma_loi_nhe_thi_giu_toc_do),
        CA(may_qua_cham_thi_khong_chay_gap_doi), CA(nap_rom_khong_nhan_doi_ram), CA(nap_rom_loi_giu_ban_sao_khong_ton_ram), CA(rom_rong_va_rom_mat),
        CA(nap_truoc_loi_khong_giu_loi_lai), CA(man_60hz_khong_don_hinh), CA(man_120hz_khong_giu_hinh_lai),
        CA(cham_nhanh_hon_mot_khung_khong_mat), CA(hinh_khong_doi_thi_khong_dua_len_man),
    };
    if (argc < 3) { for (auto& [ten, _] : ca) puts(ten.c_str()); return 0; }
    soPath = argv[1];
    ca.at(argv[2])();
    return failures ? 1 : 0;
}
