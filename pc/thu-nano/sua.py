"""Ghi lại từng việc của máy ảo để tìm chỗ hình ra muộn."""
p = "m/pc/dong-goi/dung-nano.py"; s = open(p, encoding="utf-8").read()
them = r'''    (CONG, "static unsigned long long vm_ngu_toi;", "static unsigned long long vm_ngu_toi;\nstatic char vet[400000]; static size_t vet_n;\n#define VET(...) do { if (lr_virtual_ms(s) > 3000 && vet_n < sizeof vet - 100) vet_n += (size_t)snprintf(vet + vet_n, 100, __VA_ARGS__); } while (0)"),
    (CONG, "        unsigned long long target = lr_virtual_ms(s) + ms;\n", "        unsigned long long target = lr_virtual_ms(s) + ms;\n        VET(\" ngu%u\", (unsigned)ms);\n"),
    (CONG, "        unsigned long long target = lr_virtual_ms(s) + 1;\n", "        unsigned long long target = lr_virtual_ms(s) + 1;\n        VET(\" cho\");\n"),
    (CONG, "    s->posted++;\n    lr_cond_broadcast(&s->cond);\n    lr_mutex_unlock(&s->lock);", "    s->posted++;\n    VET(\" HINH%02x\", ((unsigned char *)s->front)[2]);\n    lr_cond_broadcast(&s->cond);\n    lr_mutex_unlock(&s->lock);"),
    (CONG, "        lr_advance_clock(s, delta);\n        scaled =", "        lr_advance_clock(s, delta);\n        VET(\"\\n%llu:\", lr_virtual_ms(s));\n        if (vet_n > sizeof vet - 300) { fputs(vet, stderr); fflush(stderr); vet_n = 0; vet[0] = 0; }\n        scaled ="),
    (CONG, "    if (s->posted > s->consumed) {\n        if (s->front", "    VET(\" >%s\", s->posted > s->consumed ? \"ra\" : \"-\");\n    if (s->posted > s->consumed) {\n        if (s->front"),
    (CONG, "RETRO_API void retro_deinit(void)\n{", "RETRO_API void retro_deinit(void)\n{\n    fputs(vet, stderr);"),
'''
assert s.count("]\nCUA_WINDOWS") == 1
open(p, "w", encoding="utf-8").write(s.replace("]\nCUA_WINDOWS", them + "]\nCUA_WINDOWS"))
