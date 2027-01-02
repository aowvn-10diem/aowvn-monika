// Lõi ghép bản Việt hóa chạy trong trình duyệt (và Node khi test).
// Không mạng, không upload: mọi việc đọc, băm và ghép đều diễn ra trên máy người dùng.
// Đặc tả: docs/dac-ta/GHEP-PATCH.md (nhánh main). Luật khớp ROM phải giống app (vn.aow.monika.patch).

export const MAX_MANIFEST_BYTES = 64 * 1024;
export const MAX_PATCH_BYTES = 256 * 1024 * 1024;
// Trên web, ROM được nạp cả vào bộ nhớ để ghép nên giới hạn như IPS/BPS/UPS trong app.
export const MAX_ROM_BYTES = 256 * 1024 * 1024;
const MAX_SOURCES = 16;
const FORMATS = new Set(['IPS', 'BPS', 'UPS', 'XDELTA', 'PPF', 'APS', 'RUP']);
// Trên web chỉ áp được các định dạng này. Các định dạng khác báo "chưa hỗ trợ", không đoán.
export const WEB_APPLY_FORMATS = new Set(['IPS', 'BPS', 'UPS', 'XDELTA']);

export class GhepError extends Error {}
/** Bản vá có thể vẫn đúng nhưng trang web không tự ghép được; app thì được. */
export class NeedsApp extends GhepError {}

const NOT_TRIED = 'Trang chưa ghép thử được loại bản vá này. Hãy thử bằng app Monika trước khi chia sẻ.';
const IN_MEMORY = new Set(['IPS', 'BPS', 'UPS']);
export const LARGE_FORMAT = (format) => `Game lớn hơn 256 MB thì app Monika không ghép được bản vá ${format}. Hãy chọn game đã Việt hóa thay cho bản vá, trang Tạo trang ghép sẽ tự tách bản vá mới.`;

/** Bản vá lớn bất thường (có thể chứa gần cả game): hơn 8 MB và hơn 50% cỡ ROM. Giống app và build-pack.py. */
export const MAX_PLAIN_PATCH = 8 * 1024 * 1024;
export const suspiciousPatch = (patchBytes, romSize) => patchBytes > MAX_PLAIN_PATCH && romSize > 0 && patchBytes > romSize / 2;
const TOO_BIG = 'Bản vá lớn bất thường (hơn 8 MB và hơn nửa game), có thể chứa gần cả game.';
const PATCHES = 'patches.bin';

const fail = (msg) => { throw new GhepError(msg); };

// ---------- CRC32 & hash ----------
// Mười sáu bảng để tính 16 byte một lần: nhanh gấp nhiều lần cách từng byte, cần cho game vài chục GB.
const CRC = (() => {
  const t = new Uint32Array(16 * 256);
  for (let n = 0; n < 256; n++) {
    let c = n;
    for (let k = 0; k < 8; k++) c = c & 1 ? 0xEDB88320 ^ (c >>> 1) : c >>> 1;
    t[n] = c >>> 0;
  }
  for (let k = 1; k < 16; k++) for (let n = 0; n < 256; n++) { const c = t[(k - 1) * 256 + n]; t[k * 256 + n] = (c >>> 8) ^ t[c & 0xFF]; }
  return t;
})();

export function crc32Update(crc, b) {
  let c = crc ^ 0xFFFFFFFF;
  let i = 0;
  for (const end = b.length - 15; i < end; i += 16) {
    c ^= b[i] | (b[i + 1] << 8) | (b[i + 2] << 16) | (b[i + 3] << 24);
    c = CRC[3840 + (c & 0xFF)] ^ CRC[3584 + ((c >>> 8) & 0xFF)] ^ CRC[3328 + ((c >>> 16) & 0xFF)] ^ CRC[3072 + (c >>> 24)]
      ^ CRC[2816 + b[i + 4]] ^ CRC[2560 + b[i + 5]] ^ CRC[2304 + b[i + 6]] ^ CRC[2048 + b[i + 7]]
      ^ CRC[1792 + b[i + 8]] ^ CRC[1536 + b[i + 9]] ^ CRC[1280 + b[i + 10]] ^ CRC[1024 + b[i + 11]]
      ^ CRC[768 + b[i + 12]] ^ CRC[512 + b[i + 13]] ^ CRC[256 + b[i + 14]] ^ CRC[b[i + 15]];
  }
  for (; i < b.length; i++) c = CRC[(c ^ b[i]) & 0xFF] ^ (c >>> 8);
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

// Phần đầu (header) không thuộc game, giống RomHash của app: NES iNES 16 byte; SNES 512 byte khi size % 1024 == 512.
const SNES_EXT = new Set(['smc', 'sfc', 'swc', 'fig']);
const ARCHIVE_EXT = new Set(['zip', 'rar', '7z']);
export const ROM_REGIONS = ['USA', 'Europe', 'Japan', 'UK'];
/** Đoán bản nước từ tên tệp kiểu No-Intro/Redump, ví dụ "Game (USA).nds". Không chắc thì để trống. */
export const guessRegion = (name) => ROM_REGIONS.find((r) => new RegExp(`\\(${r}\\)`, 'i').test(name)) || '';
export const extOf = (name) => { const i = name.lastIndexOf('.'); return i < 0 ? '' : name.slice(i + 1).toLowerCase(); };

export function headerSkip(name, size, first) {
  if (first.length >= 4 && first[0] === 0x4E && first[1] === 0x45 && first[2] === 0x53 && first[3] === 0x1A) return size >= 16 ? 16 : 0;
  if (SNES_EXT.has(extOf(name)) && size > 512 && size % 1024 === 512) return 512;
  return 0;
}

/**
 * Mã kiểm tra của một tệp ROM: { name, size, crc32, sha1, headerless } với headerless = null nếu không có header.
 * CRC32 đọc theo từng khối; SHA-1 cần cả tệp trong bộ nhớ nên tệp lớn hơn MAX_ROM_BYTES để sha1 = null.
 */
export async function hashRomFile(file, onProgress = () => {}) {
  const CHUNK = 8 * 1024 * 1024;
  const size = file.size;
  const first = new Uint8Array(await file.slice(0, 16).arrayBuffer());
  const skip = headerSkip(file.name, size, first);
  let full = 0, bare = 0;
  for (let off = 0; off < size; off += CHUNK) {
    const block = new Uint8Array(await file.slice(off, Math.min(size, off + CHUNK)).arrayBuffer());
    full = crc32Update(full, block);
    if (skip) bare = crc32Update(bare, off === 0 ? block.subarray(skip) : block);
    onProgress(Math.min(100, Math.round(((off + block.length) / size) * 100)));
  }
  const h8 = (v) => v.toString(16).padStart(8, '0');
  const all = size <= MAX_ROM_BYTES ? new Uint8Array(await file.arrayBuffer()) : null;
  return {
    name: file.name,
    size,
    crc32: h8(full),
    sha1: all ? await sha1Hex(all) : null,
    headerless: skip ? { crc32: h8(bare), sha1: all ? await sha1Hex(all.subarray(skip)) : null } : null,
  };
}

// ---------- Khớp ----------
const HEADER_SIZES = new Set([16, 512]);

/** Giống PatchMatcher của app: hash đúng theo biến thể headerless, size khớp (size của mục headerless là size đã bỏ header). */
export function matchRom(source, rom) {
  if (!source.crc32 && !source.sha1) return false;
  const v = source.headerless ? rom.headerless : rom;
  if (!v) return false;
  if (source.crc32 && v.crc32 !== source.crc32) return false;
  if (source.sha1 && v.sha1 !== source.sha1) return false;
  if (source.size == null) return true;
  return source.headerless ? HEADER_SIZES.has(rom.size - source.size) : rom.size === source.size;
}

/** Phần ROM đem ghép: bỏ header khi mục khớp khai headerless (giống GhepEngineImpl). */
export function romForSource(bytes, source) {
  if (!source || !source.headerless) return bytes;
  return bytes.subarray(bytes.length % 1024 === 512 ? 512 : 16);
}

// ---------- Manifest ----------
const HEX8 = /^[0-9a-f]{8}$/;
const HEX40 = /^[0-9a-f]{40}$/;
const HEX64 = /^[0-9a-f]{64}$/;
const utf8Length = (s) => new TextEncoder().encode(s).length;
/** Cùng luật với PatchPack.checkFileName của app. */
export const isFileName = (name) => name.trim() !== '' && !name.startsWith('.') && !name.endsWith('.part')
  && !/[\u0000-\u001f\u007f/\\:*?"<>|]/.test(name) && utf8Length(name) <= 255;

/** Kiểm và chuẩn hóa manifest. Ném GhepError bằng tiếng Việt khi sai. */
export function parseManifest(raw) {
  if (!raw || typeof raw !== 'object' || Array.isArray(raw)) fail('Manifest không đúng định dạng.');
  if (raw.formatVersion !== 1 && raw.formatVersion !== 2) fail('Gói này cần phiên bản Monika mới hơn để mở.');
  // Dạng 2 (V214): nhiều bản ROM, mỗi bản một đoạn vá trong patches.bin, cùng một kết quả.
  const multi = raw.formatVersion === 2;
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
  if (!isFileName(patchFile)) fail('Tên tệp bản vá trong manifest không hợp lệ.');
  const patchSha256 = str('patchSha256', 64).toLowerCase();
  if (!HEX64.test(patchSha256)) fail('patchSha256 phải là 64 ký tự hex.');
  const outputName = str('outputName');
  if (!isFileName(outputName)) fail('Tên tệp kết quả trong gói không hợp lệ.');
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
    let part = {};
    if (multi) {
      const { offset, length } = s;
      if (!Number.isInteger(offset) || !Number.isInteger(length) || offset < 0 || length <= 0
        || offset + length > MAX_PATCH_BYTES) fail('offset/length của bản vá không hợp lệ.');
      part = { offset, length };
    }
    return {
      ...part,
      crc32: crc,
      sha1: sha,
      size,
      headerless: s.headerless === true,
      disc: Number.isInteger(s.disc) ? s.disc : 1,
      nameHint: typeof s.nameHint === 'string' ? s.nameHint.slice(0, 160) : '',
    };
  });

  // Giống app: đường dẫn ngoài danh sách thì bỏ qua, không từ chối cả gói. Trang ghép không bao giờ tải gì.
  const patchUrl = typeof raw.patchUrl === 'string' && !patchUrlProblem(raw.patchUrl) ? raw.patchUrl : null;
  const out = { formatVersion: raw.formatVersion, id, game, system, patchFormat, patchFile, patchSha256, version, outputName, sources, patchUrl };
  if (!multi) return out;
  const outputSha1 = String(raw.outputSha1 ?? '').toLowerCase();
  if (!HEX40.test(outputSha1) || !Number.isInteger(raw.outputSize) || raw.outputSize <= 0) fail('Gói dạng 2 thiếu mã ROM kết quả.');
  if (patchFile !== PATCHES || sources.some((s) => s.disc !== 1)) fail('Gói dạng 2 không đúng định dạng.');
  if (sources.some((s) => suspiciousPatch(s.length, s.size || raw.outputSize))) fail(TOO_BIG);
  return { ...out, outputSha1, outputSize: raw.outputSize };
}

/** Tệp vá dùng cho ROM khớp `source`. */
export function patchFor(pack, source) {
  if (pack.manifest.formatVersion !== 2) return pack.patch;
  if (source.offset + source.length > pack.patch.length) fail('Gói hỏng: đoạn vá nằm ngoài tệp.');
  return pack.patch.subarray(source.offset, source.offset + source.length);
}

/** Gói dạng 2 ghim ROM kết quả: sai thì không đưa tệp cho người chơi. */
export async function checkOutput(manifest, out) {
  if (manifest.formatVersion !== 2) return;
  if (out.length !== manifest.outputSize || (await sha1Hex(out)) !== manifest.outputSha1) {
    fail('Ghép ra kết quả sai nên không tạo tệp. Hãy tải lại gói.');
  }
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
    if (!isFileName(name)) fail(`Tên mục không an toàn trong gói: "${name}".`);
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
export async function openPackage(bytes) {
  const { entries, read, manifestBytes } = await readPackage(bytes);
  let raw;
  try { raw = JSON.parse(new TextDecoder('utf-8', { fatal: true }).decode(manifestBytes)); } catch { fail('manifest.json không phải JSON hợp lệ.'); }
  const manifest = parseManifest(raw);
  if (!entries.has(manifest.patchFile)) fail('Gói thiếu tệp bản vá khai trong manifest.');
  if (manifest.patchFile === 'manifest.json') fail('Tên tệp bản vá không hợp lệ.');
  const patch = await read(manifest.patchFile, MAX_PATCH_BYTES);
  if ((await sha256Hex(patch)) !== manifest.patchSha256) fail('Bản vá không khớp chữ ký trong manifest. Gói có thể bị hỏng hoặc bị sửa.');
  return { manifest, patch };
}

// ---------- Áp bản vá (IPS, BPS, UPS, xdelta) ----------
export function detectFormat(patch) {
  const head = (n) => String.fromCharCode(...patch.subarray(0, n));
  if (head(5) === 'PATCH') return 'IPS';
  if (head(4) === 'BPS1') return 'BPS';
  if (head(4) === 'UPS1') return 'UPS';
  if (head(3) === 'PPF' && patch[3] >= 0x31 && patch[3] <= 0x33 && patch[4] === 0x30) return 'PPF';
  if (head(4) === 'APS1' || (head(5) === 'APS10')) return 'APS';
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
  if (truncateTo != null && truncateTo > 0 && truncateTo < out.length) out = out.slice(0, truncateTo);
  return out;
}

const WRONG_ROM = 'ROM này không đúng bản mà bản Việt hóa yêu cầu (sai kích thước hoặc mã CRC32).';

/** BPS/UPS kết thúc bằng 3 mã CRC32: ROM gốc, kết quả, chính bản vá. */
function footer(patch) {
  if (patch.length < 18) fail('Bản vá bị cắt cụt.');
  const at = (o) => new DataView(patch.buffer, patch.byteOffset, patch.byteLength).getUint32(patch.length - 12 + o, true);
  if (crc32(patch.subarray(0, patch.length - 4)) !== at(8)) fail('Tệp bản vá bị hỏng. Hãy tải lại.');
  return { src: at(0), dst: at(4) };
}

function applyBps(rom, patch) {
  const crcs = footer(patch);
  const end = patch.length - 12;
  const r = reader(patch, end);
  r.pos = 4;
  const srcSize = r.varint();
  const dstSize = r.varint();
  const metaSize = r.varint();
  r.pos += metaSize;
  if (srcSize !== rom.length || crc32(rom) !== crcs.src) fail(WRONG_ROM);
  if (dstSize > MAX_ROM_BYTES * 2) fail('Kết quả quá lớn để ghép trên trình duyệt.');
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
  if (crc32(out) !== crcs.dst) fail('Ghép xong nhưng kết quả sai. Hãy kiểm lại ROM.');
  return out;
}

function applyUps(rom, patch) {
  const crcs = footer(patch);
  const end = patch.length - 12;
  const r = reader(patch, end);
  r.pos = 4;
  const srcSize = r.varint();
  const dstSize = r.varint();
  if (srcSize !== rom.length || crc32(rom) !== crcs.src) fail(WRONG_ROM);
  if (dstSize > MAX_ROM_BYTES * 2) fail('Kết quả quá lớn để ghép trên trình duyệt.');
  const out = new Uint8Array(dstSize);
  out.set(rom.subarray(0, Math.min(rom.length, dstSize)));
  let off = 0;
  while (r.pos < end) {
    off += r.varint();
    for (;;) {
      const x = r.byte();
      // Byte 0 kết thúc đoạn có thể nằm ngay sau cuối tệp: bỏ qua thay vì báo lỗi (giống app).
      if (off < dstSize) out[off] ^= x;
      off++;
      if (x === 0) break;
    }
  }
  if (crc32(out) !== crcs.dst) fail('Ghép xong nhưng kết quả sai. Hãy kiểm lại ROM.');
  return out;
}

// ---------- xdelta (VCDIFF, RFC 3284) ----------
// Cùng luật với app (XdeltaPatcher.kt), trừ nén thứ cấp: trang web không giải, người chơi dùng app.
const MAX_VCDIFF_WINDOW = 64 * 1024 * 1024;
const [NOOP, ADD, RUN, COPY] = [0, 1, 2, 3];
const NEAR = 4, SAME = 3;
const XDELTA_BROKEN = 'Bản vá xdelta bị hỏng.';

/** Bảng mã mặc định (RFC 3284 mục 5.6): mỗi mục là [loại1, cỡ1, kiểu1, loại2, cỡ2, kiểu2]. */
const CODE_TABLE = (() => {
  const t = [];
  const add = (a, b = 0, c = 0, d = NOOP, e = 0, f = 0) => t.push([a, b, c, d, e, f]);
  add(RUN);
  for (let s = 0; s <= 17; s++) add(ADD, s);
  for (let m = 0; m <= 8; m++) { add(COPY, 0, m); for (let s = 4; s <= 18; s++) add(COPY, s, m); }
  for (let m = 0; m <= 5; m++) for (let a = 1; a <= 4; a++) for (let c = 4; c <= 6; c++) add(ADD, a, 0, COPY, c, m);
  for (let m = 6; m <= 8; m++) for (let a = 1; a <= 4; a++) add(ADD, a, 0, COPY, 4, m);
  for (let m = 0; m <= 8; m++) add(COPY, 4, m, ADD, 1, 0);
  return t;
})();

/** Mã lệnh COPY đầu tiên trong bảng; mỗi kiểu địa chỉ chiếm 16 mã. */
export const CODE_COPY = 19;

/** Bộ nhớ địa chỉ near/same (RFC 3284 mục 5.1) cho phía tạo bản vá: chọn cách ghi ngắn nhất. */
export function addressCache() {
  const near = new Array(NEAR).fill(0), same = new Array(SAME * 256).fill(0);
  let slot = 0;
  return {
    encode(a, here, size) {
      let mode = 0, value = a;
      const offer = (m, v) => { if (v >= 0 && size(v) < size(value)) { mode = m; value = v; } };
      offer(1, here - a);
      for (let i = 0; i < NEAR; i++) offer(2 + i, a - near[i]);
      const s = a % (SAME * 256);
      if (same[s] === a && size(value) > 1) { mode = 2 + NEAR + (s >> 8); value = s & 255; }
      near[slot] = a;
      slot = (slot + 1) % NEAR;
      same[s] = a;
      return { mode, value };
    },
  };
}

export function adler32(bytes) {
  let a = 1, b = 0;
  for (let i = 0; i < bytes.length;) {
    const end = Math.min(i + 5552, bytes.length);
    while (i < end) { a += bytes[i++]; b += a; }
    a %= 65521;
    b %= 65521;
  }
  return ((b << 16) | a) >>> 0;
}

function byteStream(buf) {
  return {
    pos: 0,
    get done() { return this.pos >= buf.length; },
    byte() { if (this.pos >= buf.length) fail(XDELTA_BROKEN); return buf[this.pos++]; },
    bytes(n) { if (n > buf.length - this.pos) fail(XDELTA_BROKEN); const r = buf.subarray(this.pos, this.pos + n); this.pos += n; return r; },
    int() {
      let v = 0;
      for (let i = 0; i < 9; i++) {
        const x = this.byte();
        v = v * 128 + (x & 0x7F);
        if (!(x & 0x80)) { if (!Number.isSafeInteger(v)) break; return v; }
      }
      return fail(XDELTA_BROKEN);
    },
  };
}

/** Đọc đầu từng cửa sổ (chưa ghép), để biết trước cỡ kết quả. */
function vcdiffWindows(patch, limit = MAX_ROM_BYTES * 2) {
  const p = byteStream(patch);
  const magic = p.bytes(4);
  if (magic[0] !== 0xD6 || magic[1] !== 0xC3 || magic[2] !== 0xC4 || magic[3] !== 0) fail('Không phải bản vá xdelta/VCDIFF.');
  const hdr = p.byte();
  if (hdr & 0x01) p.byte(); // Khai bộ nén thứ cấp nhưng cửa sổ không nén thì vẫn ghép được.
  if (hdr & 0x02) fail('Bản vá xdelta dùng bảng mã riêng: chưa hỗ trợ.');
  if (hdr & 0xF8) fail(XDELTA_BROKEN);
  if (hdr & 0x04) p.bytes(p.int());
  const windows = [];
  let total = 0;
  while (!p.done) {
    const ind = p.byte();
    if (ind & 0xF8 || (ind & 3) === 3) fail(XDELTA_BROKEN);
    const w = { fromTarget: (ind & 2) !== 0, segLen: 0, segPos: 0, adler: null, start: total };
    if (ind & 3) { w.segLen = p.int(); w.segPos = p.int(); }
    p.int(); // độ dài phần delta
    w.targetLen = p.int();
    if (w.targetLen > MAX_VCDIFF_WINDOW) fail('Bản vá xdelta có cửa sổ quá lớn.');
    const deltaInd = p.byte();
    if (deltaInd) throw new NeedsApp('Bản vá xdelta này có nén thêm, trang web chưa ghép được. Hãy mở bằng app Monika trên Android.');
    const dataLen = p.int(), instLen = p.int(), addrLen = p.int();
    if (ind & 4) { const c = p.bytes(4); w.adler = ((c[0] << 24) | (c[1] << 16) | (c[2] << 8) | c[3]) >>> 0; }
    w.data = p.bytes(dataLen);
    w.inst = p.bytes(instLen);
    w.addr = p.bytes(addrLen);
    total += w.targetLen;
    if (total > limit) fail('Kết quả quá lớn để ghép trên trình duyệt.');
    windows.push(w);
  }
  return { windows, total };
}

/**
 * Chạy lệnh của một cửa sổ vào `target`. `fetchSource(vị trí, t, cỡ)` chép đoạn lấy từ bản gốc.
 * target = null: chỉ đọc lệnh để biết cần những đoạn nào của bản gốc.
 */
function decodeWindow(w, target, fetchSource) {
  const { segLen, segPos, targetLen } = w;
  const data = byteStream(w.data), inst = byteStream(w.inst), addr = byteStream(w.addr);
  const near = new Array(NEAR).fill(0), same = new Array(SAME * 256).fill(0);
  let slot = 0, t = 0;
  const decodeAddr = (mode) => {
    const here = segLen + t;
    let a;
    if (mode === 0) a = addr.int();
    else if (mode === 1) a = here - addr.int();
    else if (mode < 2 + NEAR) a = near[mode - 2] + addr.int();
    else a = same[(mode - 2 - NEAR) * 256 + addr.byte()];
    if (!(a >= 0 && a < here)) fail(XDELTA_BROKEN);
    near[slot] = a;
    slot = (slot + 1) % NEAR;
    same[a % (SAME * 256)] = a;
    return a;
  };
  const exec = (type, size0, mode) => {
    if (type === NOOP) return;
    const n = size0 || inst.int();
    if (n > targetLen - t) fail(XDELTA_BROKEN);
    if (type === ADD) {
      const fresh = data.bytes(n);
      if (target) target.set(fresh, t);
      t += n;
    } else if (type === RUN) {
      const x = data.byte();
      if (target) target.fill(x, t, t + n);
      t += n;
    } else {
      let a = decodeAddr(mode), left = n;
      if (a < segLen) {
        const k = Math.min(left, segLen - a);
        fetchSource(segPos + a, t, k);
        t += k; a += k; left -= k;
      }
      if (!target) { t += left; return; }
      let s = a - segLen;
      while (left-- > 0) target[t++] = target[s++]; // được phép chồng lên vùng vừa ghi
    }
  };
  while (!inst.done) {
    const e = CODE_TABLE[inst.byte()];
    exec(e[0], e[1], e[2]);
    exec(e[3], e[4], e[5]);
  }
  if (t !== targetLen || !data.done || !addr.done) fail(XDELTA_BROKEN);
}

function applyVcdiff(rom, patch) {
  const { windows, total } = vcdiffWindows(patch);
  const out = new Uint8Array(total);
  for (const w of windows) {
    const target = out.subarray(w.start, w.start + w.targetLen);
    const from = w.fromTarget ? out.subarray(0, w.start) : rom;
    if (w.segLen && w.segPos + w.segLen > from.length) fail(WRONG_ROM);
    decodeWindow(w, target, (pos, t, n) => target.set(from.subarray(pos, pos + n), t));
    checkWindow(w, target);
  }
  return out;
}

function checkWindow(w, target) {
  if (w.adler != null && adler32(target) !== w.adler) fail('Ghép xong nhưng kết quả sai. Hãy kiểm lại ROM.');
}

const MAX_READ = 4 * 1024 * 1024;
const MAX_GAP = 64 * 1024;

/**
 * Ghép xdelta cho game lớn: đọc `file` theo đoạn, đưa từng khúc kết quả cho `write`, mỗi lúc chỉ giữ một cửa sổ trong bộ nhớ.
 * Trả { size, checked }: checked = false khi bản vá không kèm mã kiểm tra nên không biết chắc kết quả đúng.
 */
export async function applyXdeltaStream(file, patch, write = async () => {}, onProgress = () => {}) {
  const { windows, total } = vcdiffWindows(patch, Number.MAX_SAFE_INTEGER);
  for (const w of windows) {
    if (w.fromTarget) throw new NeedsApp('Trang web chưa ghép được bản vá xdelta kiểu này. Hãy mở bằng app Monika.');
    if (w.segLen && w.segPos + w.segLen > file.size) fail(WRONG_ROM);
  }
  for (const w of windows) {
    const wanted = [];
    decodeWindow(w, null, (pos, t, n) => wanted.push([pos, t, n]));
    const target = new Uint8Array(w.targetLen);
    wanted.sort((a, b) => a[0] - b[0]);
    for (let i = 0; i < wanted.length;) {
      // Gộp các đoạn gần nhau vào một lượt đọc.
      const from = wanted[i][0];
      let to = from + wanted[i][2], k = i + 1;
      while (k < wanted.length && wanted[k][0] <= to + MAX_GAP && Math.max(to, wanted[k][0] + wanted[k][2]) - from <= MAX_READ) { to = Math.max(to, wanted[k][0] + wanted[k][2]); k++; }
      const block = new Uint8Array(await file.slice(from, to).arrayBuffer());
      for (; i < k; i++) target.set(block.subarray(wanted[i][0] - from, wanted[i][0] - from + wanted[i][2]), wanted[i][1]);
    }
    decodeWindow(w, target, () => {});
    checkWindow(w, target);
    await write(target);
    onProgress((w.start + w.targetLen) / total);
  }
  return { size: total, checked: windows.every((w) => w.adler != null) };
}

/** Áp bản vá. Định dạng khác ném lỗi "chưa hỗ trợ" thay vì đoán. */
export function applyPatch(rom, patch, format) {
  const real = detectFormat(patch);
  if (!real) fail('Không nhận ra định dạng bản vá.');
  if (format && real !== format) fail(`Bản vá là ${real}, manifest ghi ${format}.`);
  if (real === 'IPS') return applyIps(rom, patch);
  if (real === 'BPS') return applyBps(rom, patch);
  if (real === 'UPS') return applyUps(rom, patch);
  if (real === 'XDELTA') return applyVcdiff(rom, patch);
  fail(`Trang web chưa ghép được loại ${real}. Hãy mở bằng app Monika trên Android.`);
}


// ---------- Tạo gói ----------
// Cùng luật với app (ALLOWED_DOWNLOAD_HOSTS + PatchEntry.safePatchUrl): app chỉ tải bản vá từ các nơi này.
const PATCH_HOSTS = {
  'github.com': '/aowvn-10diem/',
  'raw.githubusercontent.com': '/aowvn-10diem/',
  'codeload.github.com': '/aowvn-10diem/',
  'monika.aow.vn': '/',
  'aow.vn': '/',
  'www.aow.vn': '/',
};

const URI_ILLEGAL = /[\u0000-\u0020\u007f\[\]<>"{}|\\^`]|%(?![0-9A-Fa-f]{2})/;

/** Mã hóa khoảng trắng, [ ] và các ký tự tương tự (tên bản vá kiểu "Game [T-Vi].bps" rất hay gặp). */
export const encodeUrl = (url) => url.trim().replace(new RegExp(URI_ILLEGAL.source, 'g'), (c) => encodeURIComponent(c));

/** Trả về null nếu app tải được đường dẫn này, ngược lại là lời giải thích. */
export function patchUrlProblem(url) {
  // java.net.URI của app từ chối các ký tự này dù trình duyệt chấp nhận.
  if (URI_ILLEGAL.test(url)) return 'Đường dẫn có khoảng trắng hoặc ký tự app không đọc được.';
  let u;
  try { u = new URL(url); } catch { return 'Đường dẫn không hợp lệ.'; }
  // URL() tự bỏ cổng mặc định nên kiểm thêm trên chuỗi gốc: app từ chối mọi cổng ghi rõ.
  if (u.protocol !== 'https:' || u.username || u.password || u.port || /^https:\/\/[^/?#]*:\d/i.test(url)) return 'Đường dẫn phải bắt đầu bằng https:// và không kèm tài khoản hay cổng.';
  const prefix = PATCH_HOSTS[u.hostname];
  if (!prefix || !u.pathname.startsWith(prefix) || url.replace(/%2e/gi, '.').includes('..') || url.length > 2048) {
    return 'App chỉ tải bản vá từ GitHub của aowvn-10diem, aow.vn hoặc monika.aow.vn.';
  }
  return null;
}

/** Link để bước dựng gói tải tệp vá: https bất kỳ, không kèm tài khoản. */
export function linkProblem(url) {
  if (URI_ILLEGAL.test(url) || url.length > 2048) return 'Đường dẫn quá dài hoặc có ký tự không đọc được.';
  let u;
  try { u = new URL(url); } catch { return 'Đường dẫn không hợp lệ.'; }
  if (u.protocol !== 'https:' || u.username || u.password) return 'Đường dẫn phải bắt đầu bằng https:// và không kèm tài khoản.';
  return null;
}

export function slug(text) {
  return text.normalize('NFD').replace(/[\u0300-\u036f]/g, '').replace(/đ/g, 'd').replace(/Đ/g, 'D')
    .toLowerCase().replace(/[^a-z0-9]+/g, '-').replace(/^-+|-+$/g, '').slice(0, 100) || 'game';
}

/** Bỏ ký tự cấm và cắt theo byte UTF-8 (hệ tệp giới hạn 255 byte, còn phải chừa " (Việt hóa)", đuôi và ".part"). */
export function safeFileName(name, maxBytes = 180) {
  let out = '';
  let used = 0;
  for (const ch of name.replace(/[\u0000-\u001f\u007f/\\:*?"<>|]/g, '_').replace(/^\.+/, '')) {
    used += utf8Length(ch);
    if (used > maxBytes) break;
    out += ch;
  }
  return out.trim();
}

/** Nén một mục của gói; không nhỏ đi thì giữ nguyên. */
async function deflated(name, data) {
  const packed = new Uint8Array(await new Response(new Blob([data]).stream().pipeThrough(new CompressionStream('deflate-raw'))).arrayBuffer());
  return packed.length < data.length ? { name, data: packed, size: data.length, sum: crc32(data), method: 8 } : { name, data };
}

/** Zip cho gói 2 mục, app và trang ghép đều đọc được. Mục đã nén sẵn thì kèm size, sum (CRC32 của dữ liệu gốc) và method. */
export function makeZip(entries) {
  const enc = new TextEncoder();
  const locals = [];
  const central = [];
  let off = 0;
  for (const { name, data, size = data.length, sum = crc32(data), method = 0 } of entries) {
    const n = enc.encode(name);
    const lh = new Uint8Array(30 + n.length);
    const l = new DataView(lh.buffer);
    l.setUint32(0, 0x04034b50, true);
    l.setUint16(4, 20, true);
    l.setUint16(6, 0x0800, true);
    l.setUint16(8, method, true);
    l.setUint16(12, 0x21, true); // 1980-01-01: ngày hợp lệ, không lộ giờ máy người tạo
    l.setUint32(14, sum, true);
    l.setUint32(18, data.length, true);
    l.setUint32(22, size, true);
    l.setUint16(26, n.length, true);
    lh.set(n, 30);
    locals.push(lh, data);
    const cd = new Uint8Array(46 + n.length);
    const c = new DataView(cd.buffer);
    c.setUint32(0, 0x02014b50, true);
    c.setUint16(4, 20, true);
    c.setUint16(6, 20, true);
    c.setUint16(8, 0x0800, true);
    c.setUint16(10, method, true);
    c.setUint16(14, 0x21, true);
    c.setUint32(16, sum, true);
    c.setUint32(20, data.length, true);
    c.setUint32(24, size, true);
    c.setUint16(28, n.length, true);
    c.setUint32(42, off, true);
    cd.set(n, 46);
    central.push(cd);
    off += lh.length + data.length;
  }
  const cdSize = central.reduce((s, a) => s + a.length, 0);
  const end = new Uint8Array(22);
  const e = new DataView(end.buffer);
  e.setUint32(0, 0x06054b50, true);
  e.setUint16(8, entries.length, true);
  e.setUint16(10, entries.length, true);
  e.setUint32(12, cdSize, true);
  e.setUint32(16, off, true);
  const parts = [...locals, ...central, end];
  const out = new Uint8Array(off + cdSize + end.length);
  let p = 0;
  for (const part of parts) { out.set(part, p); p += part.length; }
  return out;
}

/**
 * Tạo gói từ bản vá + ROM gốc. `rom` là kết quả hashRomFile, `romBytes` null khi ROM quá lớn để nạp cả vào bộ nhớ;
 * khi đó đưa `romFile` để ghép thử theo luồng (chỉ xdelta), hoặc `tested` nếu bản vá vừa được tách từ chính hai tệp và đã ghép thử.
 * Trả về { id, manifest, zip, packEntry, warnings }; packEntry = null khi không làm được Monika Pack (lý do trong warnings).
 */
export async function buildPackage({ patch, rom, romBytes, romFile = null, tested = false, onProgress = () => {}, game, system, version, patchUrl = '', region = '', others = [] }) {
  const title = game.trim();
  if (!title || title.length > 200) fail('Hãy nhập tên game (tối đa 200 ký tự).');
  if (!system) fail('Hãy chọn hệ máy.');
  const ver = version.trim();
  if (!ver || ver.length > 32) fail('Hãy nhập phiên bản Việt hóa, ví dụ 1.0.');
  if (/[\u0000-\u001f]/.test(title + ver)) fail('Tên và phiên bản không được có ký tự lạ.');
  if (patch.length > MAX_PATCH_BYTES) fail('Tệp bản vá quá lớn (tối đa 256 MB).');
  // Chọn nhầm tệp nén thì mã kiểm tra là của tệp nén: gói làm ra không máy nào khớp.
  if (ARCHIVE_EXT.has(extOf(rom.name))) fail('Tệp game đang là tệp nén. Hãy giải nén rồi chọn đúng tệp game bên trong.');
  const format = detectFormat(patch);
  if (!format) fail('Không nhận ra loại tệp bản vá (cần IPS, BPS, UPS, xdelta, PPF, APS hoặc RUP).');

  // App ghép ba loại này trong RAM nên có trần; xdelta thì cỡ nào cũng được.
  if (rom.size > MAX_ROM_BYTES && IN_MEMORY.has(format)) fail(LARGE_FORMAT(format));

  const warnings = [];
  let headerless = false;
  let sure = tested;
  if (!romBytes && romFile && !tested && format === 'XDELTA') {
    try {
      sure = (await applyXdeltaStream(romFile, patch, undefined, onProgress)).checked;
    } catch (e) { if (!(e instanceof NeedsApp)) throw e; }
  }
  if (sure) {
    // Đã ghép thử với đúng game gốc, mã kiểm tra khớp.
  } else if (WEB_APPLY_FORMATS.has(format) && romBytes) {
    try {
      applyPatch(romBytes, patch, format);
    } catch (first) {
      if (first instanceof NeedsApp) warnings.push(NOT_TRIED);
      else {
        if (!rom.headerless) throw first;
        applyPatch(romForSource(romBytes, { headerless: true }), patch, format);
        headerless = true;
      }
    }
    // IPS không có mã kiểm tra: ghép "được" không có nghĩa là đúng ROM.
    if (format === 'IPS') warnings.push('Bản vá IPS không tự kiểm được ROM. Hãy ghép thử và chơi thử trước khi chia sẻ.');
  } else {
    warnings.push(NOT_TRIED);
  }

  const v = headerless ? rom.headerless : rom;
  const size = headerless ? rom.size - (rom.size % 1024 === 512 ? 512 : 16) : rom.size;
  // Kèm mã ROM: tên không có chữ Latin đều ra "game", mà app nhớ lời báo theo id@version.
  const id = `${slug(title)}-vi-${v.crc32}`;
  const patchFile = `patch.${format === 'XDELTA' ? 'xdelta' : format.toLowerCase()}`;
  const ext = extOf(rom.name);
  const outputName = `${safeFileName(title)} (Việt hóa)${ext ? '.' + ext : ''}`;
  // Pack: lượt dựng tải tệp vá rồi nhét vào gói nên link https nào cũng được; chỉ link app tải được mới vào .monikapatch.
  const url = patchUrl.trim() ? encodeUrl(patchUrl) : '';
  if (url) { const bad = linkProblem(url); if (bad) fail(bad); }
  const appUrl = url && !patchUrlProblem(url) ? url : '';

  if (suspiciousPatch(patch.length, size)) fail(TOO_BIG);
  if (others.length) {
    return buildMulti({
      patch, rom, romBytes, others, headerless, format, id, title, system, ver, outputName, url, region, warnings,
    });
  }
  const patchSha256 = await sha256Hex(patch);
  const source = { crc32: v.crc32, ...(v.sha1 ? { sha1: v.sha1 } : {}), size, ...(headerless ? { headerless: true } : {}), nameHint: rom.name.slice(0, 160) };
  const manifest = {
    formatVersion: 1, id, game: title, system, patchFormat: format, patchFile, patchSha256,
    version: ver, outputName, sources: [source], ...(appUrl ? { patchUrl: appUrl } : {}),
  };
  const zip = makeZip([
    { name: 'manifest.json', data: new TextEncoder().encode(JSON.stringify(manifest, null, 2)) },
    await deflated(patchFile, patch),
  ]);

  let packEntry = null;
  if (headerless) {
    warnings.push('Bản vá này làm cho ROM đã bỏ phần đầu (header), Monika Pack chưa hỗ trợ. Muốn làm Pack, hãy dùng ROM không có header.');
  } else if (url) {
    packEntry = { id, title, system, romCrc32: v.crc32, romSha1: v.sha1 || '', romSize: size, patchUrl: url, patchSha256, version: ver, ...(region ? { romRegion: region } : {}) };
  }
  return { id, manifest, zip, packEntry, packVersion: 1, warnings };
}

/** Nhiều bản ROM: ghép thử từng tệp vá, chỉ tạo gói khi mọi kết quả giống hệt nhau. */
async function buildMulti({ patch, rom, romBytes, others, headerless, format, id, title, system, ver, outputName, url, region, warnings }) {
  if (others.length >= MAX_SOURCES) fail(`Một gói nhận tối đa ${MAX_SOURCES} bản game.`);
  if (!WEB_APPLY_FORMATS.has(format) || !romBytes) fail('Gói nhiều bản chỉ làm được với IPS, BPS, UPS, xdelta và game tối đa 256 MB.');
  if (headerless) fail('Gói nhiều bản chưa hỗ trợ game có phần đầu (header). Hãy bỏ header trước.');
  const output = applyPatch(romBytes, patch, format);
  const outputSha1 = await sha1Hex(output);
  const list = [{ patch, rom, region, url }];
  for (const [i, other] of others.entries()) {
    const name = `Bản thêm thứ ${i + 1}`;
    if (ARCHIVE_EXT.has(extOf(other.rom.name))) fail(`${name}: tệp game đang là tệp nén. Hãy giải nén trước.`);
    if (detectFormat(other.patch) !== format) fail(`${name}: tệp vá phải cùng loại ${format} với bản đầu.`);
    if (!other.romBytes) fail(`${name}: game lớn hơn 256 MB, trang không ghép thử được.`);
    if ((await sha1Hex(applyPatch(other.romBytes, other.patch, format))) !== outputSha1) {
      fail(`${name}: ghép ra kết quả khác bản đầu. Mọi tệp vá phải ra cùng một ROM Việt hóa.`);
    }
    if (suspiciousPatch(other.patch.length, other.rom.size)) fail(`${name}: ${TOO_BIG}`);
    if (list.some((x) => x.rom.crc32 === other.rom.crc32)) fail(`${name}: trùng với một bản game đã chọn.`);
    const otherUrl = other.patchUrl?.trim() ? encodeUrl(other.patchUrl) : '';
    if (otherUrl) { const bad = linkProblem(otherUrl); if (bad) fail(`${name}: ${bad}`); }
    list.push({ patch: other.patch, rom: other.rom, region: other.region || '', url: otherUrl });
  }

  const blob = new Uint8Array(list.reduce((n, x) => n + x.patch.length, 0));
  if (blob.length > MAX_PATCH_BYTES) fail('Tổng các tệp vá quá lớn (tối đa 256 MB).');
  const sources = [];
  let offset = 0;
  for (const x of list) {
    blob.set(x.patch, offset);
    sources.push({ crc32: x.rom.crc32, sha1: x.rom.sha1, size: x.rom.size, nameHint: x.rom.name.slice(0, 160), offset, length: x.patch.length });
    offset += x.patch.length;
  }
  const manifest = {
    formatVersion: 2, id, game: title, system, patchFormat: format, patchFile: PATCHES, patchSha256: await sha256Hex(blob),
    version: ver, outputName, outputSha1, outputSize: output.length, sources,
  };
  const zip = makeZip([
    { name: 'manifest.json', data: new TextEncoder().encode(JSON.stringify(manifest, null, 2)) },
    { name: PATCHES, data: blob },
  ]);
  warnings.push('Gói nhiều bản cần app Monika mới hơn 0.8.30.');

  let packEntry = null;
  if (list.every((x) => x.url)) {
    const roms = await Promise.all(list.map(async (x) => ({
      romCrc32: x.rom.crc32, romSha1: x.rom.sha1 || '', romSize: x.rom.size, patchUrl: x.url,
      patchSha256: await sha256Hex(x.patch), ...(x.region ? { romRegion: x.region } : {}),
    })));
    const [first, ...rest] = roms;
    packEntry = { id, title, system, version: ver, ...first, outputSha1, outputSize: output.length, otherRoms: rest };
  } else if (list.some((x) => x.url)) {
    warnings.push('Muốn làm Monika Pack thì mỗi bản game cần một đường dẫn tải tệp vá.');
  }
  return { id, manifest, zip, packEntry, packVersion: 2, warnings };
}

// ---------- Trang một link (tai.html) ----------
/** Thiết bị đang mở trang: 'android' tải APK, 'ios' chưa hỗ trợ, còn lại ghép ngay trên trình duyệt. */
export function deviceKind(userAgent) {
  if (/Android/i.test(userAgent)) return 'android';
  if (/iPhone|iPad|iPod/i.test(userAgent)) return 'ios';
  return 'pc';
}
