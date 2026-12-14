// Chạy: node --test ghep/test/
import { test } from 'node:test';
import assert from 'node:assert/strict';
import {
  crc32, applyPatch, matchRom, parseManifest, openPackage, readPackage,
  hashRomFile, sha256Hex, GhepError,
} from '../ghep-core.mjs';

const enc = new TextEncoder();
const cat = (arrs) => {
  const out = new Uint8Array(arrs.reduce((n, a) => n + a.length, 0));
  let p = 0;
  for (const a of arrs) { out.set(a, p); p += a.length; }
  return out;
};

// Mã hóa varint kiểu BPS/UPS (ngược với giải mã trong lõi).
function varint(n) {
  const out = [];
  for (;;) {
    const x = n % 128;
    n = Math.floor(n / 128);
    if (n === 0) { out.push(0x80 | x); break; }
    out.push(x);
    n--;
  }
  return Uint8Array.from(out);
}

const le32 = (v) => Uint8Array.from([v & 255, (v >>> 8) & 255, (v >>> 16) & 255, (v >>> 24) & 255]);

// Zip tối giản, chỉ mục lưu trữ (method 0), để test từ chối và chấp nhận.
function makeZip(entries) {
  const locals = [];
  const cds = [];
  let off = 0;
  for (const { name, data } of entries) {
    const n = enc.encode(name);
    const lh = new Uint8Array(30 + n.length);
    const dv = new DataView(lh.buffer);
    dv.setUint32(0, 0x04034b50, true);
    dv.setUint16(4, 20, true);
    dv.setUint32(18, data.length, true);
    dv.setUint32(22, data.length, true);
    dv.setUint16(26, n.length, true);
    lh.set(n, 30);
    locals.push(lh, data);
    const cd = new Uint8Array(46 + n.length);
    const c = new DataView(cd.buffer);
    c.setUint32(0, 0x02014b50, true);
    c.setUint16(4, 20, true);
    c.setUint16(6, 20, true);
    c.setUint32(20, data.length, true);
    c.setUint32(24, data.length, true);
    c.setUint16(28, n.length, true);
    c.setUint32(42, off, true);
    cd.set(n, 46);
    cds.push(cd);
    off += lh.length + data.length;
  }
  const cdBytes = cat(cds);
  const eocd = new Uint8Array(22);
  const e = new DataView(eocd.buffer);
  e.setUint32(0, 0x06054b50, true);
  e.setUint16(8, entries.length, true);
  e.setUint16(10, entries.length, true);
  e.setUint32(12, cdBytes.length, true);
  e.setUint32(16, off, true);
  return cat([...locals, cdBytes, eocd]);
}

const validManifest = (patchSha256, extra = {}) => ({
  formatVersion: 1,
  id: 'aow-thu',
  game: 'Game thử',
  system: 'snes',
  patchFormat: 'BPS',
  patchFile: 'patch.bps',
  patchSha256,
  version: '1.0.0',
  outputName: 'Game thử (Việt hóa).sfc',
  sources: [{ crc32: '00000000', size: 8 }],
  ...extra,
});

test('CRC32 khớp giá trị chuẩn', () => {
  assert.equal(crc32(enc.encode('123456789')), 0xcbf43926);
});

test('IPS: ghi đè đoạn dữ liệu và xử lý EOF', () => {
  const rom = new Uint8Array(16);
  const patch = cat([
    enc.encode('PATCH'),
    Uint8Array.from([0, 0, 2, 0, 3, 1, 2, 3]),
    enc.encode('EOF'),
  ]);
  const out = applyPatch(rom, patch);
  assert.deepEqual([...out.subarray(2, 5)], [1, 2, 3]);
  assert.equal(out[0], 0);
});

test('BPS: TargetRead ghi toàn bộ dữ liệu, footer CRC đúng', () => {
  const data = enc.encode('VIETHOA!');
  const src = new Uint8Array(8);
  const command = varint((8 - 1) * 4 + 1); // TargetRead, độ dài 8
  const body = cat([enc.encode('BPS1'), varint(8), varint(8), varint(0), command, data]);
  const footer = cat([le32(crc32(src)), le32(crc32(data)), le32(0)]);
  const out = applyPatch(src, cat([body, footer]), 'BPS');
  assert.deepEqual([...out], [...data]);
});

test('BPS: CRC đích sai thì từ chối', () => {
  const data = enc.encode('VIETHOA!');
  const src = new Uint8Array(8);
  const body = cat([enc.encode('BPS1'), varint(8), varint(8), varint(0), varint(29), data]);
  const footer = cat([le32(0), le32(0x12345678), le32(0)]);
  assert.throws(() => applyPatch(src, cat([body, footer])), GhepError);
});

test('UPS: đảo bit theo hunk, footer CRC đúng', () => {
  const rom = Uint8Array.from([1, 2, 3, 4]);
  const dst = Uint8Array.from([1, 9, 3, 4]);
  const body = cat([enc.encode('UPS1'), varint(4), varint(4), varint(1), Uint8Array.from([11, 0])]);
  const footer = cat([le32(crc32(rom)), le32(crc32(dst)), le32(0)]);
  const out = applyPatch(rom, cat([body, footer]), 'UPS');
  assert.deepEqual([...out], [...dst]);
});

test('Định dạng chưa hỗ trợ trên web báo rõ, không đoán', () => {
  const xdelta = Uint8Array.from([0xD6, 0xC3, 0xC4, 0x00, 0, 0, 0, 0]);
  assert.throws(() => applyPatch(new Uint8Array(4), xdelta), /chưa hỗ trợ/);
});

test('matchRom: SNES có header 512 byte khớp theo biến thể headerless', () => {
  const rom = { size: 1536, crc32: 'aaaaaaaa', headerless: { crc32: 'bbbbbbbb' } };
  assert.equal(matchRom({ crc32: 'bbbbbbbb', size: 1536, headerless: true }, rom), true);
  assert.equal(matchRom({ crc32: 'aaaaaaaa', size: 1536, headerless: true }, rom), false);
  assert.equal(matchRom({ crc32: 'bbbbbbbb', size: 999 }, rom), false);
});

test('hashRomFile: có header SNES thì tính thêm biến thể bỏ 512 byte', async () => {
  const bytes = new Uint8Array(1536).fill(7);
  const file = new File([bytes], 'game.sfc');
  const info = await hashRomFile(file, 'snes');
  assert.equal(info.size, 1536);
  assert.equal(info.crc32, crc32(bytes).toString(16).padStart(8, '0'));
  assert.equal(info.headerless.crc32, crc32(bytes.subarray(512)).toString(16).padStart(8, '0'));
});

test('parseManifest: từ chối thiếu trường, hash sai, host ngoài danh sách', () => {
  assert.throws(() => parseManifest({ formatVersion: 1 }), GhepError);
  const sha = '0'.repeat(64);
  assert.throws(() => parseManifest(validManifest(sha, { sources: [{ crc32: 'xyz' }] })), GhepError);
  assert.throws(() => parseManifest(validManifest(sha, { patchUrl: 'https://evil.example/p.bps' }), { downloadHosts: ['ok.example'] }), GhepError);
  assert.throws(() => parseManifest(validManifest(sha, { patchUrl: 'http://ok.example/p.bps' }), { downloadHosts: ['ok.example'] }), GhepError);
  const m = parseManifest(validManifest(sha, { patchUrl: 'https://ok.example/p.bps' }), { downloadHosts: ['ok.example'] });
  assert.equal(m.patchUrl, 'https://ok.example/p.bps');
});

test('openPackage: gói đúng thì mở được và kiểm chữ ký bản vá', async () => {
  const patch = cat([enc.encode('PATCH'), enc.encode('EOF')]);
  const manifest = validManifest(await sha256Hex(patch));
  const zip = makeZip([
    { name: 'manifest.json', data: enc.encode(JSON.stringify(manifest)) },
    { name: 'patch.bps', data: patch },
  ]);
  const { manifest: m, patch: p } = await openPackage(zip);
  assert.equal(m.game, 'Game thử');
  assert.deepEqual([...p], [...patch]);
});

test('openPackage: bản vá bị sửa thì từ chối', async () => {
  const patch = enc.encode('PATCH');
  const manifest = validManifest('f'.repeat(64));
  const zip = makeZip([
    { name: 'manifest.json', data: enc.encode(JSON.stringify(manifest)) },
    { name: 'patch.bps', data: patch },
  ]);
  await assert.rejects(openPackage(zip), /không khớp chữ ký/);
});

test('readPackage: chặn zip slip (tên có ../ hoặc đường dẫn)', async () => {
  const zip = makeZip([
    { name: 'manifest.json', data: enc.encode('{}') },
    { name: '../evil.txt', data: enc.encode('x') },
  ]);
  await assert.rejects(readPackage(zip), /không an toàn/);
});

test('readPackage: gói có hơn 2 mục thì từ chối', async () => {
  const zip = makeZip([
    { name: 'manifest.json', data: enc.encode('{}') },
    { name: 'a.txt', data: enc.encode('x') },
    { name: 'b.txt', data: enc.encode('y') },
  ]);
  await assert.rejects(readPackage(zip), /đúng 2 mục/);
});
