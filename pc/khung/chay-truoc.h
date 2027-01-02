/*
 * Chạy trước: bớt độ trễ nằm trong chính game (V217 mục 13). Chỉ khung.c dùng tệp này.
 *
 * Game đọc nút ở lượt này nhưng thường một tới ba lượt sau hình mới đổi. Khi nút đổi, quay về đầu N lượt trước, chạy lại N lượt đó với nút mới mà
 * không đưa hình và tiếng ra, rồi chạy tiếp lượt này: hình đáp sớm hơn N lượt, còn thời gian trong game vẫn đi đều. Nút không đổi thì mỗi lượt chỉ
 * tốn thêm một lần chép trạng thái. Cách này giống "preemptive frames" của RetroArch; khác ở chỗ N tự tìm ra cho từng game, người chơi không phải dò.
 *
 * Tìm N: lúc nút vừa đổi, chạy thử vài lượt với nút cũ rồi với nút mới từ cùng một trạng thái, xem hai bên khác hình từ lượt thứ mấy. Lấy số nhỏ nhất
 * đã thấy, để không bao giờ bỏ qua hình nào của game.
 * Tự tắt khi lõi không quay lại được y như cũ (kiểm ngay đầu ván), trạng thái quá nặng, hoặc máy chạy không kịp.
 */
enum { AHEAD_MOST = 4, AHEAD_LOOK = AHEAD_MOST + 1, AHEAD_STATE_MOST = 2 << 20 };

typedef struct { uint16_t buttons[PADS]; int16_t axes[PADS][6], x, y; bool touching; } Held;
/** Nút của lượt đang chạy, đứng yên suốt lượt. */
static Held held;
static uint64_t looked; /* dấu của hình vừa vẽ khi RUN_LOOKED */

static struct {
  void *states[AHEAD_MOST], *probe; /* states[lượt % AHEAD_MOST]: trạng thái ngay trước lượt đó */
  size_t size;
  bool on, checked;
  int depth, kept;     /* N, và số trạng thái liền nhau đang có */
  long turn, starts;
  Held last;
  int seen[AHEAD_LOOK + 1], presses; /* seen[k]: bao nhiêu lần game đáp sau k lượt */
  double run, copy;    /* một lượt lõi, một lần chép trạng thái: bao lâu */
  long back, slow;
  const char *why;     /* lý do tắt */
} ahead = {.on = true, .depth = 1};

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
  ahead.copy += (now() - t - ahead.copy) * 0.1;
  return ok;
}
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
  if (!core.unserialize(ahead.probe, ahead.size)) return false;
  for (int i = 1; i < AHEAD_LOOK; i++) core_turn(RUN_SILENT);
  look_on(h, 1, &b);
  return core.unserialize(ahead.probe, ahead.size) && a[AHEAD_LOOK - 1] == b;
}
/** Nút vừa đổi từ [old] sang [new]: sau mấy lượt thì hình khác đi? */
static void ahead_measure(const Held *old, const Held *new) {
  uint64_t a[AHEAD_LOOK], b[AHEAD_LOOK];
  if (!state_take(ahead.probe)) return;
  look_on(old, AHEAD_LOOK, a);
  if (!core.unserialize(ahead.probe, ahead.size)) { ahead_off("không quay lại được"); return; }
  look_on(new, AHEAD_LOOK, b);
  if (!core.unserialize(ahead.probe, ahead.size)) { ahead_off("không quay lại được"); return; }
  int k = 0;
  while (k < AHEAD_LOOK && a[k] == b[k]) k++;
  if (k < AHEAD_LOOK) { /* nút này game không dùng lúc này thì không tính */
    ahead.seen[k]++;
    int least = 0;
    while (least < AHEAD_LOOK && !ahead.seen[least]) least++;
    ahead.depth = least > AHEAD_MOST ? AHEAD_MOST : least;
  }
}
static bool ahead_open(void) {
  if (option("truoc") && !atoi(option("truoc"))) { ahead_off("người chơi tắt"); return false; }
  if (option("tay_cam")) { ahead_off("game Java có luồng riêng"); return false; }
  ahead.size = core.serialize_size();
  if (!ahead.size) { ahead_off("lõi không có ô lưu"); return false; }
  if (ahead.size > AHEAD_STATE_MOST) { ahead_off("trạng thái quá nặng"); return false; }
  for (int i = 0; i < AHEAD_MOST; i++) ahead.states[i] = have(calloc(1, ahead.size));
  ahead.probe = have(calloc(1, ahead.size));
  return true;
}
/** Chạy một lượt có hình và tiếng với nút [now_held]. */
static void ahead_turn(const Held *new) {
  bool changed = memcmp(new, &ahead.last, sizeof *new) != 0;
  if (ahead.on && !ahead.size) ahead_open();
  if (ahead.on && core.serialize_size() != ahead.size) ahead_off("trạng thái đổi cỡ");
  ahead.starts++;
  if (ahead.on && (ahead.starts == 30 || ahead.starts == 300 || ahead.starts == 1500)) { /* màn đầu hay đứng yên nên kiểm thêm lúc đã vào game */
    ahead.checked = true;
    if (ahead.run * AHEAD_LOOK * 2 > pace.period) ahead_off("máy không đủ nhanh");
    else if (!ahead_repeats(&ahead.last)) ahead_off("không quay lại được y như cũ");
  }
  if (ahead.on && ahead.checked) {
    if (changed && ahead.run * AHEAD_LOOK * 2 < pace.period * 0.6 && (ahead.presses++ < 24 || ahead.presses % 8 == 0)) ahead_measure(&ahead.last, new);
    int n = ahead.depth < ahead.kept ? ahead.depth : ahead.kept;
    if (changed && n && ahead.on) {
      held = *new;
      if (!core.unserialize(ahead.states[(ahead.turn - n) % AHEAD_MOST], ahead.size)) ahead_off("không quay lại được");
      for (int i = n; i > 0 && ahead.on; i--) {
        if (i < n && !state_take(ahead.states[(ahead.turn - i) % AHEAD_MOST])) ahead_off("không quay lại được");
        core_turn(RUN_SILENT);
      }
      ahead.back++;
    }
    if (ahead.on && !state_take(ahead.states[ahead.turn % AHEAD_MOST])) ahead_off("không quay lại được");
    ahead.turn++;
    if (ahead.kept < AHEAD_MOST) ahead.kept++;
    /* Chép trạng thái quá một phần mười lượt, hay chạy lại không kịp trong nửa lượt, thì thôi: hình đều quan trọng hơn. */
    if (ahead.copy > pace.period * 0.1 || ahead.run * (ahead.depth + 1) > pace.period * 0.5) { if (++ahead.slow > 60) ahead_off("máy không đủ nhanh"); }
    else ahead.slow = 0;
  }
  held = ahead.last = *new;
  double t = now();
  core_turn(RUN_SHOWN);
  ahead.run += (now() - t - ahead.run) * 0.05;
}
static void ahead_report(void) {
  if (!ahead.on) { fprintf(stderr, "[khung] không chạy trước: %s\n", ahead.why); return; }
  fprintf(stderr, "[khung] chạy trước %d lượt, %ld lần quay lại, trạng thái %zu KB chép mất %.3f ms; game đáp sau", ahead.depth, ahead.back, ahead.size >> 10, ahead.copy * 1000);
  for (int k = 0; k <= AHEAD_LOOK; k++) if (ahead.seen[k]) fprintf(stderr, " %d lượt: %d lần;", k, ahead.seen[k]);
  fputc('\n', stderr);
}
