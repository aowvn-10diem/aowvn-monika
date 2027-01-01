// Tạo bản vá BPS từ game gốc và game đã Việt hóa: so khớp theo khối nên chịu được dữ liệu bị xê dịch.
import { crc32 } from './ghep-core.mjs';

const tick = () => new Promise((r) => setTimeout(r));
const BLOCK = 32;
const BASE = 0x01000193;

function output() {
  let buf = new Uint8Array(1 << 16);
  let len = 0;
  const need = (n) => {
    if (len + n <= buf.length) return;
    let size = buf.length * 2;
    while (size < len + n) size *= 2;
    const next = new Uint8Array(size);
    next.set(buf.subarray(0, len));
    buf = next;
  };
  return {
    push(b) { need(1); buf[len++] = b; },
    set(a) { need(a.length); buf.set(a, len); len += a.length; },
    num(n) {
      for (;;) {
        const x = n % 128;
        n = Math.floor(n / 128);
        if (n === 0) { this.push(0x80 | x); return; }
        this.push(x);
        n -= 1;
      }
    },
    u32(v) { this.push(v & 255); this.push((v >>> 8) & 255); this.push((v >>> 16) & 255); this.push((v >>> 24) & 255); },
    done() { return buf.slice(0, len); },
    view() { return buf.subarray(0, len); },
  };
}

export async function createBps(src, dst, onProgress = () => {}) {
  const out = output();
  out.set([0x42, 0x50, 0x53, 0x31]);
  out.num(src.length);
  out.num(dst.length);
  out.num(0);

  const bits = Math.min(22, Math.max(10, Math.ceil(Math.log2(src.length / BLOCK + 1)) + 2));
  const table = new Int32Array(1 << bits); // vị trí + 1
  const slot = (h) => Math.imul(h, 0x9E3779B1) >>> (32 - bits);
  const hashAt = (a, p) => { let h = 0; for (let i = 0; i < BLOCK; i++) h = (Math.imul(h, BASE) + a[p + i]) | 0; return h; };
  for (let p = 0; p + BLOCK <= src.length; p += BLOCK) {
    const s = slot(hashAt(src, p));
    if (!table[s]) table[s] = p + 1;
  }
  let drop = 1;
  for (let i = 0; i < BLOCK - 1; i++) drop = Math.imul(drop, BASE);

  let srcRel = 0, dstRel = 0;
  let t = 0, lit = 0, h = 0, hashed = -2, next = 0;
  const flush = (end) => {
    if (end > lit) { out.num((end - lit - 1) * 4 + 1); out.set(dst.subarray(lit, end)); }
  };
  const signed = (d) => out.num(Math.abs(d) * 2 + (d < 0 ? 1 : 0));

  while (t < dst.length) {
    if (t >= next) { next = t + 4 * 1024 * 1024; onProgress(t / dst.length); await tick(); }
    // 1. Trùng đúng vị trí (phổ biến nhất với ROM).
    let same = 0;
    while (t + same < dst.length && t + same < src.length && src[t + same] === dst[t + same]) same++;
    if (same >= 8 || (same > 0 && t + same === dst.length)) {
      flush(t);
      out.num((same - 1) * 4);
      t += same; lit = t; hashed = -2;
      continue;
    }
    // 2. Đoạn lặp một byte (phần đệm của ROM mở rộng).
    if (t > 0) {
      let run = 0;
      while (t + run < dst.length && dst[t + run] === dst[t - 1]) run++;
      if (run >= 32) {
        flush(t);
        out.num((run - 1) * 4 + 3);
        signed(t - 1 - dstRel);
        dstRel = t - 1 + run;
        t += run; lit = t; hashed = -2;
        continue;
      }
    }
    // 3. Tìm khối giống ở chỗ khác trong bản gốc.
    if (t + BLOCK <= dst.length) {
      h = hashed === t - 1 ? (Math.imul((h - Math.imul(dst[t - 1], drop)) | 0, BASE) + dst[t + BLOCK - 1]) | 0 : hashAt(dst, t);
      hashed = t;
      const found = table[slot(h)];
      if (found) {
        let s = found - 1;
        let n = 0;
        while (t + n < dst.length && s + n < src.length && src[s + n] === dst[t + n]) n++;
        if (n >= BLOCK) {
          let start = t;
          while (start > lit && s > 0 && src[s - 1] === dst[start - 1]) { s--; start--; n++; }
          flush(start);
          out.num((n - 1) * 4 + 2);
          signed(s - srcRel);
          srcRel = s + n;
          t = start + n; lit = t; hashed = -2;
          continue;
        }
      }
    }
    t++;
  }
  flush(dst.length);
  out.u32(crc32(src));
  out.u32(crc32(dst));
  out.u32(crc32(out.view()));
  onProgress(1);
  return out.done();
}
