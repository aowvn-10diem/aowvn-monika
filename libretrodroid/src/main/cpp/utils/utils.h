/*
 *     Copyright (C) 2019  Filippo Scognamiglio
 *
 *     This program is free software: you can redistribute it and/or modify
 *     it under the terms of the GNU General Public License as published by
 *     the Free Software Foundation, either version 3 of the License, or
 *     (at your option) any later version.
 *
 *     This program is distributed in the hope that it will be useful,
 *     but WITHOUT ANY WARRANTY; without even the implied warranty of
 *     MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 *     GNU General Public License for more details.
 *
 *     You should have received a copy of the GNU General Public License
 *     along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

#ifndef LIBRETRODROID_UTILS_H
#define LIBRETRODROID_UTILS_H

#include <cstddef>
#include <cstdio>
#include <memory>
#include <string>

namespace libretrodroid {

class Utils {
public:
    struct ReadResult {
        size_t size;
        char* data;
    };

    // Aow Monika: nội dung ROM đưa cho lõi lúc nạp. ROM lớn được ánh xạ thẳng từ tệp: hệ điều hành tự bỏ các trang đã đọc khi
    // thiếu RAM, nên lúc lõi chép ROM máy chỉ cần RAM cho một bản thay vì hai (NDS 512 MB từng cần tới 1 GB).
    class GameData {
    public:
        explicit GameData(const std::string& filePath);
        ~GameData();
        GameData(const GameData&) = delete;
        GameData& operator=(const GameData&) = delete;

        const void* data() const { return mapped != nullptr ? mapped : owned.get(); }
        size_t size() const { return length; }

    private:
        static constexpr size_t MAP_FROM = 16u << 20;
        void* mapped = nullptr;
        std::unique_ptr<char[]> owned;
        size_t length = 0;
    };

    static ReadResult readFileAsBytes(const std::string &filePath);
    static ReadResult readFileAsBytes(const int fileDescriptor);

    static const char* cloneToCString(const std::string &input);

    static size_t getFileSize(FILE* file);
};

}

#endif //LIBRETRODROID_UTILS_H
