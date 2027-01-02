// Tách bản vá xdelta (VCDIFF, RFC 3284) cho game lớn: đọc hai tệp theo từng khúc, không nạp cả tệp vào bộ nhớ.
// Cách làm giống HDiffPatch chế độ luồng: ghi chữ ký từng khối của bản gốc, rồi lăn mã băm trên bản mới để tìm khối đã dời chỗ.
// App Android và Monika PC ghép xdelta theo luồng sẵn nên game cỡ nào cũng ghép được, không cần app mới.
import { GhepError, adler32, crc32Update, CODE_COPY, addressCache } from './ghep-core.mjs';

const WINDOW = 8 * 1024 * 1024; // cỡ cửa sổ của xdelta3; app giữ một cửa sổ trong RAM
const MAX_BLOCKS = 12 * 1024 * 1024; // số khối ghi nhớ, bảng tối đa 128 MB
const MIN_RUN = 24; // đoạn trùng ngắn hơn thì chép thẳng dữ liệu còn rẻ hơn ghi lệnh
const STRONG = 256; // đoạn trùng từ cỡ này là chắc đang đi đúng chỗ, khỏi tìm khối dời chỗ
const MIN_FILL = 32;
const FIRST_READ = 256 * 1024;
const M1 = 0x01000193, M2 = 0x5BD1E995;

const readBlob = async (file, from, to) => new Uint8Array(await file.slice(from, to).arrayBuffer());

function output(size) {
  let buf = new Uint8Array(size);
  let len = 0;
  const need = (n) => {
    if (len + n <= buf.length) return;
    const next = new Uint8Array(Math.max(buf.length * 2, len + n));
    next.set(buf.subarray(0, len));
    buf = next;
  };
  return {
    get length() { return len; },
    clear() { len = 0; },
    push(b) { need(1); buf[len++] = b; },
    set(a) { need(a.length); buf.set(a, len); len += a.length; },
    /** Số nguyên VCDIFF: 7 bit mỗi byte, byte cao trước. */
    int(n) {
      const size = intSize(n);
      need(size);
      for (let i = size - 1; i >= 0; i--) { buf[len + i] = (n % 128) | (i === size - 1 ? 0 : 0x80); n = Math.floor(n / 128); }
      len += size;
    },
    view() { return buf.subarray(0, len); },
  };
}
const intSize = (n) => { let s = 1; while (n >= 128) { n = Math.floor(n / 128); s++; } return s; };

/** Cỡ khối nhỏ nhất mà mọi khối của bản gốc còn nhớ được. Game 20 GB: 2048 byte, đúng bằng một sector đĩa. */
export function blockSize(size) {
  let b = 64;
  while (size / b > MAX_BLOCKS) b *= 2;
  return b;
}

/** Đọc bản gốc một lượt: CRC32 và bảng chữ ký khối. */
async function scanSource(src, onProgress) {
  const block = blockSize(src.size);
  const blocks = Math.floor(src.size / block);
  const bits = Math.max(10, Math.ceil(Math.log2(blocks * 1.4 + 1)));
  const table = new Uint32Array(2 << bits); // mỗi ô: số thứ tự khối + 1, chữ ký
  const mask = (1 << bits) - 1, shift = 32 - bits;
  let crc = 0;
  for (let pos = 0; pos < src.size; pos += WINDOW) {
    const data = await readBlob(src, pos, Math.min(src.size, pos + WINDOW));
    crc = crc32Update(crc, data);
    addBlocks(data, block, pos / block, table, mask, shift);
    onProgress(Math.min(1, (pos + data.length) / src.size));
  }
  return { crc, block, table, mask, shift };
}

function addBlocks(data, block, first, table, mask, shift) {
  const count = Math.floor(data.length / block);
  for (let b = 0, p = 0; b < count; b++) {
    const head = data[p];
    let h1 = 0, h2 = 0, mixed = 0;
    for (const end = p + block; p < end; p++) {
      const x = data[p];
      mixed |= x ^ head;
      h1 = (Math.imul(h1, M1) + x) | 0;
      h2 = (Math.imul(h2, M2) + x) | 0;
    }
    if (!mixed) continue; // khối đệm một giá trị: lệnh RUN lo
    h2 >>>= 0;
    let i = Math.imul(h1, 0x9E3779B1) >>> shift;
    while (table[2 * i] && table[2 * i + 1] !== h2) i = (i + 1) & mask;
    if (!table[2 * i]) { table[2 * i] = first + b + 1; table[2 * i + 1] = h2; }
  }
}

/** Số byte giống nhau liên tiếp của a[i…] và b[j…], tối đa max. i và j cùng số dư khi chia 4. */
function sameLength(a, a32, i, b, b32, j, max) {
  let n = 0;
  while (n < max && (i + n) & 3) { if (a[i + n] !== b[j + n]) return n; n++; }
  let x = (i + n) >> 2, y = (j + n) >> 2;
  const end = x + ((max - n) >> 2);
  const start = x;
  while (x + 4 <= end && a32[x] === b32[y] && a32[x + 1] === b32[y + 1] && a32[x + 2] === b32[y + 2] && a32[x + 3] === b32[y + 3]) { x += 4; y += 4; }
  while (x < end && a32[x] === b32[y]) { x++; y++; }
  n += (x - start) * 4;
  while (n < max && a[i + n] === b[j + n]) n++;
  return n;
}

const words = (a) => new Int32Array(a.buffer, a.byteOffset, a.length >> 2);

/**
 * Tách bản vá biến `src` thành `dst` (File hoặc Blob). Trả { patch, crc32, changed } với crc32 là mã của bản gốc, changed = false khi hai tệp giống hệt nhau.
 * Dữ liệu mới vượt `maxPatch` byte thì dừng ngay: bản vá như vậy không gửi được, hoặc hai tệp không cùng một bản game.
 */
export async function createXdelta(src, dst, onProgress = () => {}, { maxPatch = Infinity, tooBig = 'Hai tệp khác nhau quá nhiều.' } = {}) {
  const sign = await scanSource(src, (p) => onProgress(p * 0.5));
  const { block, table, mask, shift } = sign;
  let drop1 = 1, drop2 = 1; // trọng số của byte rời khỏi khối đang lăn
  for (let i = 1; i < block; i++) { drop1 = Math.imul(drop1, M1); drop2 = Math.imul(drop2, M2); }

  const parts = [new Uint8Array([0xD6, 0xC3, 0xC4, 0, 0])];
  let total = 5;
  const data = output(1 << 16), inst = output(1 << 16), addr = output(1 << 16);
  let changed = src.size !== dst.size;
  let shiftBy = 0; // vị trí trong bản gốc − vị trí trong bản mới của đoạn đang theo

  for (let base = 0; base < dst.size; base += WINDOW) {
    const now = await readBlob(dst, base, Math.min(dst.size, base + WINDOW));
    const now32 = words(now);
    const n = now.length;
    // Các đoạn chép từ bản gốc (from >= 0) và đoạn lặp một byte (from = -1). Khoảng hở giữa các đoạn là dữ liệu mới.
    const at = [], len = [], from = [];
    const add = (t, size, s) => {
      const k = at.length - 1;
      if (k >= 0 && s >= 0 && from[k] >= 0 && at[k] + len[k] === t && from[k] + len[k] === s) len[k] += size;
      else { at.push(t); len.push(size); from.push(s); }
    };

    let old = new Uint8Array(0), old32 = words(old), oldAt = 0, span = WINDOW; // old[i] ứng với now[i + oldAt]
    /** Nạp bản gốc quanh vị trí t của cửa sổ theo độ lệch hiện tại. */
    const load = async (t) => {
      let start = t & ~3; // cùng số dư với now để so 4 byte một lần
      const lowest = -(base + shiftBy);
      if (start < lowest) start = Math.ceil(lowest / 4) * 4;
      const from0 = base + start + shiftBy;
      old = start < n && from0 < src.size ? await readBlob(src, from0, Math.min(src.size, from0 + Math.min(span, n - start))) : new Uint8Array(0);
      old32 = words(old);
      oldAt = start;
      span = Math.min(WINDOW, span * 2);
    };
    await load(0);

    let t = 0, covered = 0, h1 = 0, h2 = 0, filled = 0;
    while (t < n) {
      // Quét đồng bộ tới khi cần đọc đĩa hoặc gặp khối dời chỗ.
      let hit = -1, needOld = false;
      while (t < n) {
        if (t >= covered) {
          const j = t - oldAt;
          if (j >= old.length && oldAt + old.length < n && base + shiftBy + oldAt + old.length < src.size) { needOld = true; break; }
          if (j >= 0 && j < old.length && now[t] === old[j]) {
            const same = sameLength(now, now32, t, old, old32, j, Math.min(n - t, old.length - j));
            if (same < MIN_RUN && j > 0 && j + same === old.length && t + same < n && base + shiftBy + t + same < src.size) { needOld = true; break; }
            if (same >= MIN_RUN || t + same === n) {
              add(t, same, base + t + shiftBy);
              if (same >= STRONG) { t += same; filled = 0; continue; }
              covered = t + same;
            }
          }
          if (t >= covered && t + MIN_FILL <= n && now[t] === now[t + 1] && now[t] === now[t + MIN_FILL - 1]) {
            let fill = 2;
            const x = now[t];
            while (t + fill < n && now[t + fill] === x) fill++;
            if (fill >= MIN_FILL) {
              add(t, fill, -1);
              if (fill >= STRONG) { t += fill; filled = 0; continue; }
              covered = t + fill;
            }
          }
        }
        const x = now[t];
        if (filled < block) {
          if (!filled) { h1 = 0; h2 = 0; }
          h1 = (Math.imul(h1, M1) + x) | 0;
          h2 = (Math.imul(h2, M2) + x) | 0;
          filled++;
        } else {
          const out = now[t - block];
          h1 = (Math.imul((h1 - Math.imul(out, drop1)) | 0, M1) + x) | 0;
          h2 = (Math.imul((h2 - Math.imul(out, drop2)) | 0, M2) + x) | 0;
        }
        t++;
        if (filled === block) {
          const tag = h2 >>> 0;
          let i = Math.imul(h1, 0x9E3779B1) >>> shift;
          while (table[2 * i] && table[2 * i + 1] !== tag) i = (i + 1) & mask;
          if (table[2 * i]) { hit = table[2 * i] - 1; break; }
        }
      }
      if (needOld) { await load(t); continue; }
      if (hit < 0) continue;

      // Đoạn vừa lăn đã được chép gần hết theo độ lệch cũ thì đổi chỗ không lợi gì, chỉ tốn lượt đọc đĩa.
      let fresh = block;
      for (let k = at.length - 1; k >= 0 && at[k] + len[k] > t - block; k--) fresh -= Math.min(t, at[k] + len[k]) - Math.max(t - block, at[k]);
      if (fresh < 16) { filled = 0; continue; }

      // Khối now[t − block, t) có vẻ là khối `hit` của bản gốc. Theo độ lệch đó, so thật từng byte rồi nới về trước.
      const begin = t - block;
      const before = { shiftBy, old, old32, oldAt, span };
      shiftBy = hit * block - (base + begin);
      if (shiftBy === before.shiftBy) { filled = 0; continue; }
      span = Math.max(FIRST_READ, block * 2);
      await load(Math.max(0, begin - 65536));
      const j = begin - oldAt;
      if (j < 0 || j + block > old.length || sameLength(now, now32, begin, old, old32, j, block) < block) {
        ({ shiftBy, old, old32, oldAt, span } = before);
        continue;
      }
      let start = begin;
      while (start > 0 && start - 1 - oldAt >= 0 && now[start - 1] === old[start - 1 - oldAt]) start--;
      while (at.length && at[at.length - 1] >= start) { at.pop(); len.pop(); from.pop(); }
      const k = at.length - 1;
      if (k >= 0 && at[k] + len[k] > start) len[k] = start - at[k];
      const same = sameLength(now, now32, start, old, old32, start - oldAt, Math.min(n - start, old.length - (start - oldAt)));
      add(start, same, base + start + shiftBy);
      t = start + same;
      covered = t;
      filled = 0;
    }

    if (at.length !== 1 || from[0] !== base || len[0] !== n) changed = true;
    encodeWindow(now, at, len, from, data, inst, addr);
    const head = windowHead(now, at.lo, at.hi, data, inst, addr);
    for (const part of [head, data.view(), inst.view(), addr.view()]) { parts.push(part.slice()); total += part.length; }
    if (total > maxPatch) throw new GhepError(tooBig);
    onProgress(0.5 + 0.5 * Math.min(1, (base + n) / dst.size));
  }

  const patch = new Uint8Array(total);
  let p = 0;
  for (const part of parts) { patch.set(part, p); p += part.length; }
  return { patch, crc32: sign.crc, changed };
}

/** Đổi danh sách đoạn thành lệnh VCDIFF. Ghi khoảng bản gốc được dùng vào at.lo, at.hi. */
function encodeWindow(now, at, len, from, data, inst, addr) {
  data.clear(); inst.clear(); addr.clear();
  let lo = Infinity, hi = 0;
  for (let i = 0; i < at.length; i++) if (from[i] >= 0) { lo = Math.min(lo, from[i]); hi = Math.max(hi, from[i] + len[i]); }
  if (!hi) lo = 0;
  at.lo = lo;
  at.hi = hi;
  const cache = addressCache();
  const literal = (a, b) => {
    if (b <= a) return;
    if (b - a <= 17) inst.push(1 + b - a);
    else { inst.push(1); inst.int(b - a); }
    data.set(now.subarray(a, b));
  };
  let t = 0;
  for (let i = 0; i < at.length; i++) {
    literal(t, at[i]);
    if (from[i] < 0) {
      inst.push(0);
      inst.int(len[i]);
      data.push(now[at[i]]);
    } else {
      const { mode, value } = cache.encode(from[i] - lo, hi - lo + at[i], intSize);
      const small = len[i] >= 4 && len[i] <= 18;
      inst.push(CODE_COPY + mode * 16 + (small ? len[i] - 3 : 0));
      if (!small) inst.int(len[i]);
      if (mode >= 6) addr.push(value); else addr.int(value);
    }
    t = at[i] + len[i];
  }
  literal(t, now.length);
}

function windowHead(now, lo, hi, data, inst, addr) {
  const head = output(64);
  head.push(hi ? 5 : 4); // 1: lấy từ bản gốc, 4: có Adler-32 (phần mở rộng của xdelta3)
  if (hi) { head.int(hi - lo); head.int(lo); }
  const sizes = [now.length, data.length, inst.length, addr.length];
  head.int(sizes.reduce((s, x) => s + intSize(x), 0) + 1 + 4 + data.length + inst.length + addr.length);
  head.int(sizes[0]);
  head.push(0);
  for (const s of sizes.slice(1)) head.int(s);
  const sum = adler32(now);
  for (const s of [24, 16, 8, 0]) head.push((sum >>> s) & 255);
  return head.view();
}
