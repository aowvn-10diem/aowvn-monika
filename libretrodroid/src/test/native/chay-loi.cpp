/*
 * Chạy một lõi libretro THẬT (bản dựng cho máy tính, chỉ lõi vẽ bằng CPU) qua đúng mã của libretrodroid, theo nhịp màn hình và loa giả.
 *   chay-loi <lõi.so> <rom> <giây> <Hz màn> <tốc độ tua> [khóa=giá trị ...]      biến HINH=<tệp.ppm>: lưu khung cuối
 * In các dòng "perf" như trên điện thoại. Dùng để so tùy chọn lõi và cách chia nhịp; số tuyệt đối là của máy tính, không phải điện thoại.
 */
#include <chrono>
#include <cstdio>
#include <fstream>
#include <iostream>
#include <thread>
#include <vector>

#include "gia.h"
#include "libretrodroid.h"

using namespace libretrodroid;

int main(int argc, char** argv) {
    if (argc < 6) return 2;
    std::vector<Variable> variables;
    for (int i = 6; i < argc; i++) {
        std::string s = argv[i];
        auto at = s.find('=');
        variables.push_back({ s.substr(0, at), s.substr(at + 1), "" });
    }
    double giay = atof(argv[3]), hz = atof(argv[4]);
    auto& m = LibretroDroid::getInstance();
    m.create(3, argv[1], ".", ".", variables, ShaderManager::Config { ShaderManager::Type::SHADER_DEFAULT }, hz, false, false, false, true, std::nullopt, "vi");
    m.loadGameFromPath(argv[2]);
    m.onSurfaceCreated();
    m.onSurfaceChanged(720, 480);
    m.resume();
    if (atoi(argv[5]) > 1) m.setFrameSpeed(atoi(argv[5]));
    std::atomic<bool> xong { false };
    auto dau = std::chrono::steady_clock::now();
    std::thread loa([&] {
        std::vector<int16_t> out(960);
        for (long i = 1; !xong; i++) { gia::pull(480, out.data()); std::this_thread::sleep_until(dau + std::chrono::milliseconds(10 * i)); }
    });
    auto quet = std::chrono::nanoseconds((long) (1e9 / hz));
    while (std::chrono::steady_clock::now() - dau < std::chrono::duration<double>(giay)) {
        m.step();
        if (gia::lastLog.rfind("perf ", 0) == 0) {
            static long truoc = 0; // hình MỚI lõi đưa lên; thấp hơn drawn nghĩa là lõi bỏ hình
            printf("%s new_images=%ld\n", gia::lastLog.c_str(), (long) gia::gl.uploads - truoc);
            truoc = gia::gl.uploads;
            gia::lastLog.clear();
        }
        auto now = std::chrono::steady_clock::now();
        std::this_thread::sleep_until(dau + ((now - dau) / quet + 1) * quet); // vsync kế tiếp
    }
    xong = true;
    loa.join();
    if (const char* path = getenv("HINH")) gia::saveLastUpload(path);
    fflush(stdout);
    _exit(0);
}
