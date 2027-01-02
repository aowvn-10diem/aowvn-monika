/*
 * Chạy trước: bớt độ trễ nằm trong chính game (V217 mục 13). Chỉ khung.c dùng tệp này.
 *
 * Game đọc nút ở lượt này nhưng thường một tới ba lượt sau hình mới đổi. Khi nút đổi, quay về đầu N lượt trước, chạy lại N lượt đó với nút mới mà
 * không đưa hình và tiếng ra, rồi chạy tiếp lượt này: hình đáp sớm hơn N lượt, còn thời gian trong game vẫn đi đều. Nút không đổi thì mỗi lượt chỉ
 * tốn thêm một lần chép trạng thái. Cách này giống "preemptive frames" của RetroArch; khác ở chỗ N tự tìm ra cho từng game, người chơi không phải dò.
 *
 * Tìm N: mỗi lần nút đổi, chạy thử vài lượt với nút cũ rồi với nút mới từ cùng một trạng thái, xem hai bên khác hình từ lượt thứ mấy. Cùng một game mà
 * nhảy, đi, mở menu mỗi thứ đáp một kiểu, nên N tính riêng cho từng lần bấm: hình đầu tiên có phản ứng là hình ra ngay, không bỏ qua hình nào.
 * Máy chỉ kịp chạy lại mà không kịp chạy thử thì dùng số hay gặp của game đó.
 * Tự tắt khi lõi không quay lại được y như cũ (kiểm ngay đầu ván), trạng thái quá nặng, hoặc máy chạy không kịp.
 */
enum { AHEAD_MOST = 4, AHEAD_LOOK = AHEAD_MOST + 1, AHEAD_STATE_MOST = 2 << 20 };

typedef struct { uint16_t buttons[PADS]; int16_t axes[PADS][6], x, y; bool touching; } Held;
/** Nút của lượt đang chạy, đứng yên suốt lượt. */
static Held held;
static uint64_t looked; /* dấu của hình vừa vẽ khi RUN_LOOKED */

static struct {
  void *states[AHEAD_MOST], *probe; /* states[lượt % AHEAD_MOST]: trạng thái ngay trước lượt đó */
  size_t size, save;   /* trạng thái của lõi, rồi tới vùng save của game */
  bool on, checked;
  int kept;            /* số trạng thái liền nhau đang có */
  long turn, starts, presses;
  Held last;
  int seen[AHEAD_LOOK + 1], resized; /* seen[k]: bao nhiêu lần game đáp sau k lượt; ô cuối: không thấy đáp */
  double run, copy;    /* một lượt lõi, một lần chép trạng thái: bao lâu */
  long back, gained, slow; /* số lần quay lại, tổng số lượt đã bớt */
  const char *why;     /* lý do tắt */
} ahead = {.on = true};

static void ahead_off(const char *why) { ahead.on = false; ahead.why = why; }
/** Trạng thái đã giữ không còn đúng: người chơi vừa tải ô lưu, chơi lại, đổi đĩa. */
static void ahead_forget(void) { ahead.kept = 0; }

static void look_at(const void *data, unsigned h, size_t pitch, size_t line) {
  uint64_t v = 1469598103934665603u;
  for (unsigned y = 0; y < h; y++) {
    const uint8_t *row = (const uint8_t *)data + y * pitch;
    size_t i = 0;
    for (uint64_t part; i + 8 <= line; i += 8) { memcpy(&part, row + i, 8); v = (v ^ part) * 1099511628211u; v ^= v >> 29; }
    for (; i < line; i++) v = (v ^ row[i]) * 1099511628211u;
  }
  looked = v;
}
static void core_turn(int kind) {
  run_kind = kind;
  if (frame_time.callback) frame_time.callback(speed > 1 ? frame_time.reference : (retro_usec_t)(pace.own * 1e6));
  core.run();
  run_kind = RUN_SHOWN;
}
static bool state_take(void *to) {
  double t = now();
  bool ok = core.serialize(to, ahead.size);
  if (ahead.save) memcpy((char *)to + ahead.size, core.get_memory_data(RETRO_MEMORY_SAVE_RAM), ahead.save);
  ahead.copy += (now() - t - ahead.copy) * 0.1;
  return ok;
}
/** Nhiều lõi không để vùng save trong trạng thái. Không trả nó về thì những lượt chạy thử, chạy lại sẽ ghi vào save thật của người chơi. */
static bool state_back(const void *from) {
  if (ahead.save) memcpy(core.get_memory_data(RETRO_MEMORY_SAVE_RAM), (const char *)from + ahead.size, ahead.save);
  return core.unserialize(from, ahead.size);
}
static size_t save_size(void) { return core.get_memory_data(RETRO_MEMORY_SAVE_RAM) ? core.get_memory_size(RETRO_MEMORY_SAVE_RAM) : 0; }
/** Chạy [n] lượt với nút [h] từ trạng thái hiện tại, ghi dấu từng hình. */
static void look_on(const Held *h, int n, uint64_t *marks) {
  held = *h;
  for (int i = 0; i < n; i++) { looked = 0; core_turn(RUN_LOOKED); marks[i] = looked; }
}
/** Từ cùng một chỗ, chạy thường và chạy không hình phải tới cùng một hình; không thì lõi này không quay lại được. */
static bool ahead_repeats(const Held *h) {
  uint64_t a[AHEAD_LOOK], b;
  if (!state_take(ahead.probe)) return false;
  look_on(h, AHEAD_LOOK, a);
  if (!state_back(ahead.probe)) return false;
  for (int i = 1; i < AHEAD_LOOK; i++) core_turn(RUN_SILENT);
  look_on(h, 1, &b);
  return state_back(ahead.probe) && a[AHEAD_LOOK - 1] == b;
}
/** N dùng khi không đo được lần bấm này: lớn nhất mà không quá một phần năm số lần game đáp sớm hơn thế. */
static int ahead_usual(void) {
  int all = 0, before = 0, n = 0;
  for (int k = 0; k < AHEAD_LOOK; k++) all += ahead.seen[k];
  if (!all) return 1;
  while (n < AHEAD_MOST && (before += ahead.seen[n]) * 5 <= all) n++;
  return n;
}
/** Nút vừa đổi từ [old] sang [new]: sau mấy lượt thì hình khác đi? */
static int ahead_measure(const Held *old, const Held *new) {
  uint64_t a[AHEAD_LOOK], b = 0;
  int k = 0;
  bool ok = state_take(ahead.probe);
  if (ok) look_on(old, AHEAD_LOOK, a);
  ok = ok && state_back(ahead.probe);
  for (; ok && k < AHEAD_LOOK; k++) { look_on(new, 1, &b); if (b != a[k]) break; }
  if (!ok || !state_back(ahead.probe)) { ahead_off("không quay lại được"); return 0; }
  ahead.seen[k]++;
  return k < AHEAD_LOOK ? k : ahead_usual(); /* lúc này game không đáp nút này, hoặc đáp chậm hơn mức xem tới */
}
static bool ahead_open(void) {
  if (option("truoc") && !atoi(option("truoc"))) { ahead_off("người chơi tắt"); return false; }
  if (option("tay_cam")) { ahead_off("game Java có luồng riêng"); return false; }
  ahead.size = core.serialize_size();
  if (!ahead.size) { ahead_off("lõi không có ô lưu"); return false; }
  ahead.save = save_size();
  if (ahead.size + ahead.save > AHEAD_STATE_MOST) { ahead_off("trạng thái quá nặng"); return false; }
  for (int i = 0; i < AHEAD_MOST; i++) { free(ahead.states[i]); ahead.states[i] = have(calloc(1, ahead.size + ahead.save)); }
  free(ahead.probe);
  ahead.probe = have(calloc(1, ahead.size + ahead.save));
  ahead_forget();
  return true;
}
/** Chạy một lượt có hình và tiếng với nút [now_held]. */
static void ahead_turn(const Held *new) {
  bool changed = memcmp(new, &ahead.last, sizeof *new) != 0;
  if (ahead.on && !ahead.size) ahead_open();
  /* Vài lõi nhận ra loại save của game sau khi chạy một lúc, trạng thái to thêm từ đó. */
  if (ahead.on && (core.serialize_size() != ahead.size || save_size() != ahead.save)) { if (++ahead.resized > 20) ahead_off("trạng thái đổi cỡ liên tục"); else ahead_open(); }
  ahead.starts++;
  if (ahead.on && (ahead.starts == 30 || ahead.starts == 300 || ahead.starts == 1500)) { /* màn đầu hay đứng yên nên kiểm thêm lúc đã vào game */
    ahead.checked = true;
    if (ahead.run * AHEAD_LOOK * 2 > pace.period) ahead_off("máy không đủ nhanh");
    else if (!ahead_repeats(&ahead.last)) ahead_off("không quay lại được y như cũ");
  }
  if (ahead.on && ahead.checked) {
    int n = 0;
    if (changed) {
      /* Mấy lần bấm đầu thì chịu tốn gần trọn một lượt để biết tính của game; đệm tiếng che được một lượt trễ vài mili giây. */
      double cost = ahead.run * (AHEAD_LOOK * 2 + AHEAD_MOST) + ahead.copy * AHEAD_MOST;
      n = cost < pace.period * (++ahead.presses <= 16 ? 0.9 : 0.5) ? ahead_measure(&ahead.last, new) : ahead_usual();
    }
    if (n > ahead.kept) n = ahead.kept;
    if (n && ahead.on) {
      held = *new;
      if (!state_back(ahead.states[(ahead.turn - n) % AHEAD_MOST])) ahead_off("không quay lại được");
      for (int i = n; i > 0 && ahead.on; i--) {
        if (i < n && !state_take(ahead.states[(ahead.turn - i) % AHEAD_MOST])) ahead_off("không quay lại được");
        core_turn(RUN_SILENT);
      }
      ahead.back++;
      ahead.gained += n;
    }
    if (ahead.on && !state_take(ahead.states[ahead.turn % AHEAD_MOST])) ahead_off("không quay lại được");
    ahead.turn++;
    if (ahead.kept < AHEAD_MOST) ahead.kept++;
    /* Chép trạng thái quá một phần mười lượt, hay chạy lại không kịp trong nửa lượt, thì thôi: hình đều quan trọng hơn. */
    if (ahead.copy > pace.period * 0.1 || ahead.run * 2 > pace.period * 0.5) { if (++ahead.slow > 60) ahead_off("máy không đủ nhanh"); }
    else ahead.slow = 0;
  }
  held = ahead.last = *new;
  double t = now();
  core_turn(RUN_SHOWN);
  ahead.run += (now() - t - ahead.run) * 0.05;
}
static void ahead_report(void) {
  if (!ahead.on) { fprintf(stderr, "[khung] không chạy trước: %s\n", ahead.why); return; }
  fprintf(stderr, "[khung] chạy trước: %ld lần bấm, mỗi lần bớt %.1f lượt; trạng thái %zu KB chép mất %.3f ms, một lượt %.3f ms; game đáp sau", ahead.back,
    ahead.back ? (double)ahead.gained / ahead.back : 0, ahead.size >> 10, ahead.copy * 1000, ahead.run * 1000);
  for (int k = 0; k <= AHEAD_LOOK; k++) if (ahead.seen[k]) fprintf(stderr, " %d%s lượt: %d lần;", k, k == AHEAD_LOOK ? "+" : "", ahead.seen[k]);
  fputc('\n', stderr);
}
