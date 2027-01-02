"""Thêm chỗ sửa thử vào dung-nano.py của nhánh chính."""
p = "m/pc/dong-goi/dung-nano.py"; s = open(p, encoding="utf-8").read()
them = r'''    # Đồng hồ của game đi đều từng lượt 1/60 giây, phần lệch với giờ thật bù dần. Bản gốc cộng thẳng giờ đo được, lệch vài phần nghìn giây là game lúc vẽ sớm lúc vẽ muộn một lượt.
    (CONG, "        lr_advance_clock(s, delta);\n        scaled =", "        if (!ff && delta > 8667ull && delta < 24667ull) {\n            static int64_t lech_us;\n            lech_us += (int64_t)delta - 16667;\n            delta = (uint64_t)(16667 + lech_us / 32);\n            lech_us -= lech_us / 32;\n        }\n        lr_advance_clock(s, delta);\n        scaled ="),
'''
assert s.count("]\nCUA_WINDOWS") == 1
open(p, "w", encoding="utf-8").write(s.replace("]\nCUA_WINDOWS", them + "]\nCUA_WINDOWS"))
