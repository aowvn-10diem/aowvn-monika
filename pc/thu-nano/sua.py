"""Mở thêm vài mức nhịp để thử."""
p = "m/pc/dong-goi/dung-nano.py"; s = open(p, encoding="utf-8").read()
them = r'''    (CONG, '    { "60",  "60 fps (modern)"             },\n', '    { "60",  "60 fps (modern)"             },\n    { "62", "62" }, { "64", "64" }, { "75", "75" }, { "90", "90" }, { "120", "120" },\n'),
'''
assert s.count("]\nCUA_WINDOWS") == 1
open(p, "w", encoding="utf-8").write(s.replace("]\nCUA_WINDOWS", them + "]\nCUA_WINDOWS"))
