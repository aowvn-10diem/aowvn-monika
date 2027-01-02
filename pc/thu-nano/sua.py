"""Thêm chỗ sửa thử vào dung-nano.py của nhánh chính. Đối số: dongho, hay dongho+deu."""
import sys
p = "m/pc/dong-goi/dung-nano.py"; s = open(p, encoding="utf-8").read()
DONG_HO = r'''    # Đồng hồ của bản gốc trên Windows chỉ nhích 15,6 ms một lần: cứ một phần tư giây game lại giật một lượt. Dùng đồng hồ đếm nhịp của Windows.
    (CONG, "    return (uint64_t)GetTickCount64() * 1000ull;", "    LARGE_INTEGER dem, moi_giay;\n    QueryPerformanceFrequency(&moi_giay);\n    QueryPerformanceCounter(&dem);\n    return (uint64_t)((double)dem.QuadPart / (double)moi_giay.QuadPart * 1e6);"),
'''
DEU = r'''    # Giờ của game đi đều từng lượt 1/60 giây, phần lệch với giờ thật bù dần.
    (CONG, "        lr_advance_clock(s, delta);\n        scaled =", "        if (!ff && delta > 8667ull && delta < 24667ull) {\n            static int64_t lech_us;\n            lech_us += (int64_t)delta - 16667;\n            delta = (uint64_t)(16667 + lech_us / 32);\n            lech_us -= lech_us / 32;\n        }\n        lr_advance_clock(s, delta);\n        scaled ="),
'''
assert s.count("]\nCUA_WINDOWS") == 1
open(p, "w", encoding="utf-8").write(s.replace("]\nCUA_WINDOWS", (DONG_HO if sys.argv[1] == "dongho" else DEU) + "]\nCUA_WINDOWS"))
