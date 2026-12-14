// Lõi ghép bản Việt hóa chạy trong trình duyệt (và Node khi test).
// Không mạng, không upload: mọi việc đọc, băm và ghép đều diễn ra trên máy người dùng.
// Đặc tả: docs/dac-ta/GHEP-PATCH.md (nhánh haiku/ghep-patch-g0). Không dùng thư viện ngoài.

export const MAX_MANIFEST_BYTES = 64 * 1024;
export const MAX_PATCH_BYTES = 256 * 1024 * 1024;
export const MAX_SHA1_BYTES = 256 * 1024 * 1024;
const MAX_SOURCES = 16;
const FORMATS = new Set(['IPS', 'BPS', 'UPS', 'XDELTA', 'PPF', 'APS', 'RUP']);
// Trên web hiện chỉ áp được 3 định dạng này. Các định dạng khác báo "chưa hỗ trợ", không đoán.
export const WEB_APPLY_FORMATS = new Set(['IPS', 'BPS', 'UPS']);

export class GhepError extends Error {}

const fail = (msg) => { throw new GhepError(msg); };

// ---------- CRC32 & hash ----------
const CRC_TABLE = (() => {
  const t = new Uint32Array(256);
  for (let n = 0; n < 256; n++) {
    let c = n;
    for (let k = 0; k < 8; k++) c = c & 1 ? 0xEDB88320 ^ (c >>> 1) : c >>> 1;
    t[n] = c >>> 0;
  }
  return t;
})();

export function crc32Update(crc, bytes) {
  let c = crc ^ 0xFFFFFFFF;
  for (let i = 0; i < bytes.length; i++) c = CRC_TABLE[(c ^ bytes[i]) & 0xFF] ^ (c >>> 8);
  return (c ^ 0xFFFFFFFF) >>> 0;
}

export function crc32(bytes) { return crc32Update(0, bytes); }

const hex = (buf) => [...new Uint8Array(buf)].map((b) => b.toString(16).padStart(2, '0')).join('');

export async function sha1Hex(bytes) {
  return hex(await globalThis.crypto.subtle.digest('SHA-1', bytes));
}

export async function sha256Hex(bytes) {
  return hex(await globalThis.crypto.subtle.digest('SHA-256', bytes));
}

// Số bỏ đầu ROM theo hệ máy: SNES có header 512 byte khi size % 1024 == 512; NES iNES có 16 byte bắt đầu bằng "NES\x1A".
export function headerSkip(system, size, first) {
  if (system === 'snes' && size % 1024 === 512) return 512;
  if (system === 'nes' && first.length >= 4 && first[0] === 0x4E && first[1] === 0x45 && first[2] === 0x53 && first[3] === 0x1A) return 16;
  return 0;
}

/**
 * Băm một tệp ROM theo luồng (không nạp cả tệp vào RAM cho CRC32).
 * Trả về { name, size, crc32, sha1, headerless } với headerless = null nếu không có header cần bỏ.
 */
export async function hashRomFile(file, system, onProgress = () => {}) {
  const CHUNK = 8 * 1024 * 1024;
  const size = file.size;
  const first = new Uint8Array(await file.slice(0, 16).arrayBuffer());
  const skip = headerSkip(system, size, first);

  const crcFrom = async (start) => {
    let crc = 0;
    for (let off = start; off < size; off += CHUNK) {
      crc = crc32Update(crc, new Uint8Array(await file.slice(off, Math.min(size, off + CHUNK)).arrayBuffer()));
      onProgress(Math.round(((off + CHUNK) / Math.max(1, size)) * 100));
    }
    return crc;
  };

  const full = { crc32: (await crcFrom(0)).toString(16).padStart(8, '0'), sha1: null };
  const headerless = skip ? { crc32: (await crcFrom(skip)).toString(16).padStart(8, '0'), sha1: null } : null;

  if (size <= MAX_SHA1_BYTES) {
    full.sha1 = await sha1Hex(new Uint8Array(await file.arrayBuffer()));
    if (headerless) headerless.sha1 = await sha1Hex(new Uint8Array(await file.slice(skip).arrayBuffer()));
  }
  return { name: file.name, size, ...full, headerless };
}

// ---------- Khớp ----------
/** Một ROM khớp một nguồn khi hash (đúng biến thể headerless) và size khớp; cần ít nhất crc32 hoặc sha1. */
export function matchRom(source, rom) {
  if (!source.crc32 && !source.sha1) return false;
  if (source.size != null && rom.size !== source.size) return false;
  const v = source.headerless ? rom.headerless : rom;
  if (!v) return false;
  if (source.crc32 && v.crc32 !== source.crc32) return false;
  if (source.sha1 && v.sha1 !== source.sha1) return false;
  return true;
}

// ---------- Manifest ----------
const HEX8 = /^[0-9a-f]{8}$/;
const HEX40 = /^[0-9a-f]{40}$/;
const HEX64 = /^[0-9a-f]{64}$/;
const SAFE_NAME = /^[A-Za-z0-9][A-Za-z0-9._-]{0,127}$/;

/** Kiểm và chuẩn hóa manifest. Ném GhepError bằng tiếng Việt khi sai. */
export function parseManifest(raw, { downloadHosts = [] } = {}) {
  if (!raw || typeof raw !== 'object' || Array.isArray(raw)) fail('Manifest không đúng định dạng.');
  if (raw.formatVersion !== 1) fail('Gói này cần phiên bản Monika mới hơn để mở.');
  const str = (k, max = 256) => {
    if (typeof raw[k] !== 'string' || !raw[k].trim() || raw[k].length > max) fail(`Manifest thiếu hoặc sai trường "${k}".`);
    return raw[k];
  };
  const id = str('id');
  const game = str('game');
  const system = str('system', 32).toLowerCase();
  const patchFormat = str('patchFormat', 16).toUpperCase();
  if (!FORMATS.has(patchFormat)) fail(`Định dạng bản vá "${patchFormat}" không được hỗ trợ.`);
  const patchFile = str('patchFile', 128);
  if (!SAFE_NAME.test(patchFile)) fail('Tên tệp bản vá trong manifest không hợp lệ.');
  const patchSha256 = str('patchSha256', 64).toLowerCase();
  if (!HEX64.test(patchSha256)) fail('patchSha256 phải là 64 ký tự hex.');
  const outputName = str('outputName', 160);
  const version = str('version', 32);

  if (!Array.isArray(raw.sources) || raw.sources.length < 1 || raw.sources.length > MAX_SOURCES) {
    fail('Manifest cần từ 1 đến 16 nguồn ROM.');
  }
  const sources = raw.sources.map((s) => {
    if (!s || typeof s !== 'object') fail('Nguồn ROM trong manifest sai định dạng.');
    const crc = s.crc32 == null ? null : String(s.crc32).toLowerCase();
    const sha = s.sha1 == null ? null : String(s.sha1).toLowerCase();
    if (crc && !HEX8.test(crc)) fail('crc32 phải đúng 8 ký tự hex.');
    if (sha && !HEX40.test(sha)) fail('sha1 phải đúng 40 ký tự hex.');
    if (!crc && !sha) fail('Mỗi nguồn ROM cần crc32 hoặc sha1.');
    const size = s.size == null ? null : Number(s.size);
    if (size != null && (!Number.isInteger(size) || size <= 0)) fail('size của ROM không hợp lệ.');
    return {
      crc32: crc,
      sha1: sha,
      size,
      headerless: s.headerless === true,
      disc: Number.isInteger(s.disc) ? s.disc : 1,
      nameHint: typeof s.nameHint === 'string' ? s.nameHint.slice(0, 160) : '',
    };
  });

  let patchUrl = null;
  if (raw.patchUrl != null) {
    let u;
    try { u = new URL(String(raw.patchUrl)); } catch { fail('patchUrl không hợp lệ.'); }
    if (u.protocol !== 'https:' || !downloadHosts.includes(u.hostname)) fail('patchUrl không thuộc danh sách máy chủ được phép.');
    patchUrl = u.href;
  }
  return { formatVersion: 1, id, game, system, patchFormat, patchFile, patchSha256, version, outputName, sources, patchUrl };
}

// ---------- Đọc zip (chỉ 2 mục, không giải nén tùy tiện) ----------
async function inflateRaw(data, limit) {
  const stream = new Blob([data]).stream().pipeThrough(new DecompressionStream('deflate-raw'));
  const reader = stream.getReader();
  const parts = [];
  let got = 0;
  for (;;) {
    const { done, value } = await reader.read();
    if (done) break;
    got += value.length;
    if (got > limit) { await reader.cancel(); fail('Gói quá lớn khi giải nén.'); }
    parts.push(value);
  }
  const out = new Uint8Array(got);
  let p = 0;
  for (const part of parts) { out.set(part, p); p += part.length; }
  return out;
}

/** Đọc đúng hai mục: manifest.json và tệp bản vá. Từ chối mọi thứ khác (zip slip, symlink, zip64, mã hóa). */
export async function readPackage(bytes) {
  const dv = new DataView(bytes.buffer, bytes.byteOffset, bytes.byteLength);
  let eocd = -1;
  for (let i = bytes.length - 22; i >= Math.max(0, bytes.length - 22 - 65557); i--) {
    if (dv.getUint32(i, true) === 0x06054b50) { eocd = i; break; }
  }
  if (eocd < 0) fail('Đây không phải gói .monikapatch hợp lệ.');
  const count = dv.getUint16(eocd + 10, true);
  const cdOff = dv.getUint32(eocd + 16, true);
  if (count !== 2 || cdOff === 0xFFFFFFFF) fail('Gói phải có đúng 2 mục: manifest.json và tệp bản vá.');

  const dec = new TextDecoder();
  const entries = new Map();
  let p = cdOff;
  for (let i = 0; i < count; i++) {
    if (dv.getUint32(p, true) !== 0x02014b50) fail('Mục lưu trữ trong gói bị hỏng.');
    const flags = dv.getUint16(p + 8, true);
    const method = dv.getUint16(p + 10, true);
    const csize = dv.getUint32(p + 20, true);
    const usize = dv.getUint32(p + 24, true);
    const nlen = dv.getUint16(p + 28, true);
    const xlen = dv.getUint16(p + 30, true);
    const clen = dv.getUint16(p + 32, true);
    const loff = dv.getUint32(p + 42, true);
    const name = dec.decode(bytes.subarray(p + 46, p + 46 + nlen));
    p += 46 + nlen + xlen + clen;
    if (flags & 1) fail('Gói có mật khẩu, Monika không mở.');
    if (csize === 0xFFFFFFFF || usize === 0xFFFFFFFF || loff === 0xFFFFFFFF) fail('Gói dạng zip64 chưa được hỗ trợ.');
    if (method !== 0 && method !== 8) fail('Gói dùng kiểu nén chưa được hỗ trợ.');
    if (name !== 'manifest.json' && !SAFE_NAME.test(name)) fail(`Tên mục không an toàn trong gói: "${name}".`);
    if (entries.has(name)) fail('Gói có mục trùng tên.');
    entries.set(name, { method, csize, usize, loff });
  }
  if (!entries.has('manifest.json')) fail('Gói thiếu manifest.json.');

  const read = async (name, limit) => {
    const e = entries.get(name);
    if (e.usize > limit) fail(`Mục "${name}" quá lớn.`);
    if (dv.getUint32(e.loff, true) !== 0x04034b50) fail('Mục lưu trữ trong gói bị hỏng.');
    const start = e.loff + 30 + dv.getUint16(e.loff + 26, true) + dv.getUint16(e.loff + 28, true);
    if (start + e.csize > bytes.length) fail('Gói bị cắt cụt.');
    const data = bytes.subarray(start, start + e.csize);
    const out = e.method === 0 ? data : await inflateRaw(data, e.usize);
    if (out.length !== e.usize) fail('Kích thước mục không khớp.');
    return out;
  };

  const manifestBytes = await read('manifest.json', MAX_MANIFEST_BYTES);
  return { entries, read, manifestBytes };
}

/**
 * Mở gói .monikapatch: đọc manifest, kiểm, giải nén bản vá và kiểm patchSha256.
 * Trả về { manifest, patch }.
 */
export async function openPackage(bytes, opts = {}) {
  const { entries, read, manifestBytes } = await readPackage(bytes);
  let raw;
  try { raw = JSON.parse(new TextDecoder('utf-8', { fatal: true }).decode(manifestBytes)); } catch { fail('manifest.json không phải JSON hợp lệ.'); }
  const manifest = parseManifest(raw, opts);
  if (!entries.has(manifest.patchFile)) fail('Gói thiếu tệp bản vá khai trong manifest.');
  if (manifest.patchFile === 'manifest.json') fail('Tên tệp bản vá không hợp lệ.');
  const patch = await read(manifest.patchFile, MAX_PATCH_BYTES);
  if ((await sha256Hex(patch)) !== manifest.patchSha256) fail('Bản vá không khớp chữ ký trong manifest. Gói có thể bị hỏng hoặc bị sửa.');
  return { manifest, patch };
}

// ---------- Áp bản vá (IPS, BPS, UPS) ----------
function detectFormat(patch) {
  const head = (n) => String.fromCharCode(...patch.subarray(0, n));
  if (head(5) === 'PATCH') return 'IPS';
  if (head(4) === 'BPS1') return 'BPS';
  if (head(4) === 'UPS1') return 'UPS';
  if (head(3) === 'PPF') return 'PPF';
  if (head(4) === 'APS1') return 'APS';
  if (head(6) === 'NINJA2') return 'RUP';
  if (patch[0] === 0xD6 && patch[1] === 0xC3 && patch[2] === 0xC4) return 'XDELTA';
  return null;
}

function reader(patch, end) {
  let pos = 0;
  return {
    get pos() { return pos; },
    set pos(v) { pos = v; },
    byte() { if (pos >= end) fail('Bản vá bị cắt cụt.'); return patch[pos++]; },
    bytes(n) { if (pos + n > end) fail('Bản vá bị cắt cụt.'); const r = patch.subarray(pos, pos + n); pos += n; return r; },
    varint() {
      let data = 0, shift = 1;
      for (;;) {
        const x = this.byte();
        data += (x & 0x7F) * shift;
        if (x & 0x80) break;
        shift *= 128;
        data += shift;
      }
      return data;
    },
  };
}

function applyIps(rom, patch) {
  const r = reader(patch, patch.length);
  r.pos = 5;
  let out = new Uint8Array(rom);
  let truncateTo = null;
  const grow = (n) => { if (n > out.length) { const o = new Uint8Array(n); o.set(out); out = o; } };
  for (;;) {
    if (r.pos + 3 <= patch.length && String.fromCharCode(...patch.subarray(r.pos, r.pos + 3)) === 'EOF') {
      r.pos += 3;
      if (r.pos + 3 <= patch.length) truncateTo = (patch[r.pos] << 16) | (patch[r.pos + 1] << 8) | patch[r.pos + 2];
      break;
    }
    const off = (r.byte() << 16) | (r.byte() << 8) | r.byte();
    const size = (r.byte() << 8) | r.byte();
    if (size === 0) {
      const count = (r.byte() << 8) | r.byte();
      const val = r.byte();
      grow(off + count);
      out.fill(val, off, off + count);
    } else {
      const data = r.bytes(size);
      grow(off + size);
      out.set(data, off);
    }
  }
  if (truncateTo != null && truncateTo < out.length) out = out.slice(0, truncateTo);
  return out;
}

function applyBps(rom, patch) {
  const end = patch.length - 12;
  const r = reader(patch, end);
  r.pos = 4;
  const srcSize = r.varint();
  const dstSize = r.varint();
  const metaSize = r.varint();
  r.pos += metaSize;
  if (srcSize !== rom.length) fail('ROM không đúng kích thước mà bản vá yêu cầu.');
  const out = new Uint8Array(dstSize);
  let outOff = 0, srcRel = 0, dstRel = 0;
  while (r.pos < end) {
    const data = r.varint();
    const action = data % 4;
    const len = Math.floor(data / 4) + 1;
    if (outOff + len > dstSize) fail('Bản vá ghi vượt quá kích thước đích.');
    if (action === 0) {
      for (let i = 0; i < len; i++) out[outOff + i] = rom[outOff + i];
    } else if (action === 1) {
      out.set(r.bytes(len), outOff);
    } else if (action === 2) {
      const d = r.varint();
      srcRel += (d % 2 ? -1 : 1) * Math.floor(d / 2);
      for (let i = 0; i < len; i++) out[outOff + i] = rom[srcRel + i];
      srcRel += len;
    } else {
      const d = r.varint();
      dstRel += (d % 2 ? -1 : 1) * Math.floor(d / 2);
      for (let i = 0; i < len; i++) out[outOff + i] = out[dstRel + i];
      dstRel += len;
    }
    outOff += len;
  }
  if (outOff !== dstSize) fail('Bản vá không ghi đủ dữ liệu.');
  const tail = patch.subarray(end);
  const le = (o) => (tail[o] | (tail[o + 1] << 8) | (tail[o + 2] << 16) | (tail[o + 3] << 24)) >>> 0;
  if (crc32(out) !== le(4)) fail('Kết quả ghép không khớp CRC của bản vá. Hãy kiểm ROM.');
  return out;
}

function applyUps(rom, patch) {
  const end = patch.length - 12;
  const r = reader(patch, end);
  r.pos = 4;
  const srcSize = r.varint();
  const dstSize = r.varint();
  if (srcSize !== rom.length) fail('ROM không đúng kích thước mà bản vá yêu cầu.');
  const out = new Uint8Array(dstSize);
  out.set(rom.subarray(0, Math.min(rom.length, dstSize)));
  let off = 0;
  while (r.pos < end) {
    off += r.varint();
    for (;;) {
      const x = r.byte();
      if (off >= dstSize) fail('Bản vá ghi vượt quá kích thước đích.');
      out[off] = (off < rom.length ? rom[off] : 0) ^ x;
      if (x === 0) break;
      off++;
    }
    off++;
  }
  const tail = patch.subarray(end);
  const le = (o) => (tail[o] | (tail[o + 1] << 8) | (tail[o + 2] << 16) | (tail[o + 3] << 24)) >>> 0;
  if (crc32(out) !== le(4)) fail('Kết quả ghép không khớp CRC của bản vá. Hãy kiểm ROM.');
  return out;
}

/** Áp bản vá. Định dạng ngoài IPS/BPS/UPS ném lỗi "chưa hỗ trợ" thay vì đoán. */
export function applyPatch(rom, patch, format) {
  const real = detectFormat(patch);
  if (!real) fail('Không nhận ra định dạng bản vá.');
  if (format && real !== format) fail(`Bản vá là ${real}, manifest ghi ${format}.`);
  if (real === 'IPS') return applyIps(rom, patch);
  if (real === 'BPS') return applyBps(rom, patch);
  if (real === 'UPS') return applyUps(rom, patch);
  fail(`Trình duyệt chưa hỗ trợ ghép ${real}. Hãy dùng Monika trên Android hoặc PC.`);
}
