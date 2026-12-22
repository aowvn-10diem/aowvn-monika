#!/usr/bin/env python3
"""#783: kiểm phần chấm điểm của citra-emulator.py bằng dữ liệu giả, không cần máy ảo."""
import importlib.util
from pathlib import Path
import struct
import unittest

spec = importlib.util.spec_from_file_location("emu", Path(__file__).with_name("citra-emulator.py"))
m = importlib.util.module_from_spec(spec)
spec.loader.exec_module(m)

GOOD = {"firstFrameSec": 40, "aliveSec": 75, "coreMapped": True, "rendered": True,
        "coreUnchanged": True, "errors": []}


def screen(width, height, pixel, header=16):
    body = bytearray()
    for y in range(height):
        for x in range(width):
            body += bytes(pixel(x, y)) + b"\xff"
    return struct.pack("<II", width, height) + b"\0" * (header - 8) + bytes(body)


class CitraEmulatorTest(unittest.TestCase):
    def test_pass_needs_every_signal_for_sixty_seconds(self):
        self.assertTrue(m.passed(GOOD))
        for key, value in (("firstFrameSec", None), ("aliveSec", 59), ("coreMapped", False),
                           ("rendered", False), ("coreUnchanged", False), ("errors", ["Fatal signal 11"])):
            self.assertFalse(m.passed({**GOOD, key: value}), key)

    def test_verdict_uses_buildbot_as_control(self):
        bad = {**GOOD, "aliveSec": 0}
        self.assertEqual("ĐẠT", m.verdict({"source": GOOD, "buildbot": GOOD}))
        self.assertTrue(m.verdict({"source": GOOD, "buildbot": bad}).startswith("ĐẠT (đối chứng"))
        self.assertTrue(m.verdict({"source": bad, "buildbot": GOOD}).startswith("LỖI"))
        self.assertTrue(m.verdict({"source": bad, "buildbot": bad}).startswith("KHÔNG KẾT LUẬN"))

    def test_frame_stats_reads_game_area_only(self):
        flat_game = screen(48, 100, lambda x, y: (x * 5 % 256, y, 0) if y >= 40 else (0, 0, 0))
        self.assertEqual(1, m.frame_stats(flat_game)[0])
        for header in (12, 16):
            colors, frame = m.frame_stats(screen(48, 100, lambda x, y: (x * 5 % 256, y * 6 % 256, 0), header))
            self.assertGreaterEqual(colors, 12)
            self.assertEqual(64, len(frame))
        self.assertEqual((0, ""), m.frame_stats(b""))
        self.assertEqual((0, ""), m.frame_stats(struct.pack("<II", 100, 100) + b"\0" * 20))

    def test_log_filter_drops_core_output_and_keeps_crashes(self):
        log = "\n".join(["I/MonikaGame: loading-dismissed core=citra", "I/libretrodroid: Loading Secret Title",
                         "F/libc    : Fatal signal 11 (SIGSEGV)", "F/DEBUG(  12): backtrace:",
                         "E/AndroidRuntime(  12): FATAL EXCEPTION: main"])
        lines = m.filter_log(log)
        self.assertEqual(4, len(lines))
        self.assertFalse(any("Secret" in line for line in lines))
        self.assertEqual(2, len(m.errors_in(lines)))


if __name__ == "__main__":
    unittest.main()
