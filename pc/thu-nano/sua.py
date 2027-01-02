"""Thêm chỗ sửa thử vào dung-nano.py của nhánh chính."""
p = "m/pc/dong-goi/dung-nano.py"; s = open(p, encoding="utf-8").read()
them = r'''    # Chờ game vẽ xong lượt này rồi mới đưa hình ra (nhiều nhất 4 ms, game ngủ thì thôi ngay): bản gốc luôn đưa hình của lượt trước nên phím trễ thêm một lượt.
    (CONG, "static void lr_sleep_ms(void *ud, nj_u4 ms)\n{", "static unsigned long long vm_ngu_toi;\nstatic void lr_sleep_ms(void *ud, nj_u4 ms)\n{"),
    (CONG, "            lr_cond_broadcast(&s->cond);\n#endif\n            lr_cond_wait(&s->cond, &s->lock);\n#if NJ_LIBRETRO_HW\n            s->hw.parked = 0;\n#endif\n        }\n        lr_mutex_unlock(&s->lock);\n        return;\n    }\n\n    /* Teardown",
     "#endif\n            vm_ngu_toi = target;\n            lr_cond_broadcast(&s->cond);\n            lr_cond_wait(&s->cond, &s->lock);\n            vm_ngu_toi = 0;\n#if NJ_LIBRETRO_HW\n            s->hw.parked = 0;\n#endif\n        }\n        lr_mutex_unlock(&s->lock);\n        return;\n    }\n\n    /* Teardown"),
    (CONG, "    lr_cond_broadcast(&s->cond);\n#if NJ_LIBRETRO_HW\n    if (hw_active) {\n        lr_mutex_unlock(&s->lock);", "    lr_cond_broadcast(&s->cond);\n    for (int cho = 0; cho < 4 && !s->fastforward && s->posted <= s->consumed && vm_ngu_toi <= lr_virtual_ms(s); cho++) {\n        (void)lr_cond_wait_ms(&s->cond, &s->lock, 1u);\n    }\n#if NJ_LIBRETRO_HW\n    if (hw_active) {\n        lr_mutex_unlock(&s->lock);"),
'''
assert s.count("]\nCUA_WINDOWS") == 1
open(p, "w", encoding="utf-8").write(s.replace("]\nCUA_WINDOWS", them + "]\nCUA_WINDOWS"))
