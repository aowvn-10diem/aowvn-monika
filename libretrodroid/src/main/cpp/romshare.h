/*
 * Aow Monika: bỏ các bản sao ROM mà lõi giữ trong RAM.
 *
 * Nhiều lõi chép nguyên ROM vào bộ nhớ riêng rồi giữ tới hết ván (melonDS DS giữ hai bản: NDS 256 MB tốn hơn 500 MB).
 * Ngay sau khi nạp game, tìm các bản sao đó và thay từng trang GIỐNG HỆT tệp bằng ánh xạ riêng của chính tệp: lõi vẫn đọc, vẫn ghi
 * đúng địa chỉ cũ, nhưng trang chưa đọc không chiếm RAM và trang đã đọc hệ điều hành tự bỏ được khi thiếu RAM. Trang lõi đã sửa
 * (giải mã vùng bảo mật, đệm cho đủ cỡ) khác tệp nên giữ nguyên; ghi sau này chỉ sửa bản trong RAM, không đụng tệp người chơi.
 *
 * Chỉ nhận vùng nhớ mà lúc trả lại chắc chắn bị gỡ hẳn: vùng lõi tự mmap và vùng lớn của bộ cấp phát Scudo (Android 11 trở lên).
 * jemalloc (Android 10 trở xuống) giữ lại vùng đã trả và coi là toàn số 0, nên không đụng tới.
 */

#ifndef LIBRETRODROID_ROMSHARE_H
#define LIBRETRODROID_ROMSHARE_H

#include <algorithm>
#include <climits>
#include <cstdint>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <string>
#include <vector>

#include <fcntl.h>
#include <sys/mman.h>
#include <sys/stat.h>
#include <sys/uio.h>
#include <unistd.h>

namespace libretrodroid {

class RomShare {
public:
    /** ROM nhỏ hơn mức này không đáng công. */
    static constexpr size_t FROM = 8u << 20;

    /** Gọi khi lõi không chạy. Trả số byte RAM đã nhả; 0 khi không có gì để nhả hay không làm được. Không bao giờ ném lỗi. */
    static size_t share(const std::string& path) {
        if (!stableStorage(path)) return 0;
        int fd = open(path.c_str(), O_RDONLY | O_CLOEXEC);
        if (fd < 0) return 0;

        size_t freed = 0;
        struct stat info {};
        if (fstat(fd, &info) == 0 && S_ISREG(info.st_mode) && (size_t) info.st_size >= FROM) {
            size_t size = info.st_size;
            void* file = mmap(nullptr, size, PROT_READ, MAP_PRIVATE, fd, 0);
            if (file != MAP_FAILED) {
                freed = replaceCopies((const uint8_t*) file, size, fd);
                munmap(file, size);
            }
        }
        close(fd);
        return freed;
    }

private:
    struct Region { uintptr_t begin; uintptr_t end; };

    static constexpr size_t PROBE = 16;
    /** Đoạn giống nhau ngắn hơn thì bỏ qua, để không xé vùng nhớ thành quá nhiều mảnh (kernel giới hạn số vùng). */
    static constexpr size_t MIN_RUN = 64u << 10;
    static constexpr unsigned MAX_RUNS = 512;

    /** Thẻ nhớ, USB rút ra giữa ván thì đọc trang chưa nạp là sập; game ở đó giữ bản trong RAM như cũ. */
    static bool stableStorage(const std::string& path) {
        char real[PATH_MAX];
        if (realpath(path.c_str(), real) == nullptr) return false;
        std::string full = real;
        auto starts = [&](const char* prefix) { return full.rfind(prefix, 0) == 0; };
        return !starts("/mnt/") && (!starts("/storage/") || starts("/storage/emulated/"));
    }

    /** Vùng ghi được, không gắn tệp, đủ chứa cả ROM, thuộc loại bị gỡ hẳn khi trả lại. */
    static std::vector<Region> candidates(size_t size) {
        std::vector<Region> result;
        FILE* maps = fopen("/proc/self/maps", "re");
        if (maps == nullptr) return result;
        char line[PATH_MAX + 128];
        while (fgets(line, sizeof(line), maps) != nullptr) {
            unsigned long begin, end, inode;
            char perms[5] = {};
            int nameAt = 0;
            if (sscanf(line, "%lx-%lx %4s %*x %*s %lu %n", &begin, &end, perms, &inode, &nameAt) < 4) continue;
            if (strcmp(perms, "rw-p") != 0 || inode != 0) continue;
            // Vùng quá lớn là chỗ giữ sẵn địa chỉ, không phải bản sao ROM (bản đệm đủ lũy thừa 2 lớn nhất gần gấp đôi ROM, hai bản có thể nằm liền nhau).
            if (end - begin < size || end - begin > size * 4 + (64u << 20)) continue;
            const char* name = line + nameAt;
            bool unnamed = nameAt == 0 || *name == '\0' || *name == '\n';
            if (unnamed || strncmp(name, "[anon:scudo:secondary", 21) == 0) result.push_back({ begin, end });
        }
        fclose(maps);
        return result;
    }

    /**
     * Đọc PROBE byte đầu của từng trang qua kernel: luồng khác vừa gỡ vùng này thì chỉ báo lỗi chứ không sập.
     * Trả số trang đọc được tính từ đầu.
     */
    static size_t readHeads(uintptr_t at, size_t pages, size_t page, uint8_t* out) {
        static constexpr size_t BATCH = 512;
        size_t done = 0;
        while (done < pages) {
            size_t n = std::min(BATCH, pages - done);
            struct iovec local { out + done * PROBE, n * PROBE };
            struct iovec remote[BATCH];
            for (size_t i = 0; i < n; i++) remote[i] = { (void*) (at + (done + i) * page), PROBE };
            ssize_t got = process_vm_readv(getpid(), &local, 1, remote, n, 0);
            if (got <= 0) break;
            done += got / PROBE;
            if ((size_t) got < n * PROBE) break;
        }
        return done;
    }

    /** So một trang. Tự viết vì vùng đang dò có thể là bộ nhớ của người khác mà bản test bắt lỗi bộ nhớ không cho memcmp đụng tới. */
    __attribute__((no_sanitize("address", "thread")))
    static bool samePage(const uint8_t* a, const uint8_t* b, size_t page) {
        const uint64_t* x = (const uint64_t*) a;
        const uint64_t* y = (const uint64_t*) b;
        for (size_t i = 0; i < page / 8; i += 8) {
            uint64_t diff = 0;
            for (size_t k = 0; k < 8; k++) diff |= x[i + k] ^ y[i + k];
            if (diff != 0) return false;
        }
        return true;
    }

    static size_t replaceCopies(const uint8_t* file, size_t size, int fd) {
        size_t page = sysconf(_SC_PAGESIZE);
        size_t whole = size / page;

        // Trang làm dấu: bỏ phần đầu (lõi hay sửa), chọn trang có nội dung riêng và khác trang ngay trước nó.
        size_t mark = 0;
        for (size_t i = (1u << 20) / page; i < whole && mark == 0; i++) {
            const uint8_t* p = file + i * page;
            if (memcmp(p, p - page, PROBE) == 0) continue;
            for (size_t k = 1; k < PROBE; k++) if (p[k] != p[0]) { mark = i; break; }
        }
        if (mark == 0) return 0;

        size_t freed = 0;
        unsigned runs = 0;
        std::vector<uint8_t> heads;
        for (const Region& region : candidates(size)) {
            size_t pages = (region.end - region.begin) / page;
            heads.resize(pages * PROBE);
            size_t readable = readHeads(region.begin, pages, page, heads.data());
            for (size_t i = mark; i < readable && runs < MAX_RUNS; i++) {
                if (memcmp(&heads[i * PROBE], file + mark * page, PROBE) != 0) continue;
                uint8_t* copy = (uint8_t*) region.begin + (i - mark) * page;
                if (i - mark + whole > readable || !samePage(copy + mark * page, file + mark * page, page)) continue;
                freed += replaceOne(copy, file, whole, page, fd, runs);
                i += whole - mark;
            }
        }
        return freed;
    }

    static size_t replaceOne(uint8_t* copy, const uint8_t* file, size_t whole, size_t page, int fd, unsigned& runs) {
        size_t freed = 0;
        size_t start = 0;
        for (size_t i = 0; i <= whole; i++) {
            if (i < whole && samePage(copy + i * page, file + i * page, page)) continue;
            size_t length = (i - start) * page;
            if (length >= MIN_RUN && runs < MAX_RUNS) {
                void* now = mmap(copy + start * page, length, PROT_READ | PROT_WRITE, MAP_PRIVATE | MAP_FIXED, fd, (off_t) (start * page));
                if (now == MAP_FAILED) {
                    // Kernel có thể đã gỡ trang cũ trước khi báo lỗi: trả lại đúng nội dung bằng bản chép thường rồi thôi.
                    if (mmap(copy + start * page, length, PROT_READ | PROT_WRITE, MAP_PRIVATE | MAP_FIXED | MAP_ANONYMOUS, -1, 0) != MAP_FAILED) {
                        memcpy(copy + start * page, file + start * page, length);
                    }
                    break;
                }
                runs++;
                freed += length;
            }
            start = i + 1;
        }
        return freed;
    }
};

} //namespace libretrodroid

#endif //LIBRETRODROID_ROMSHARE_H
