// Chạy: node --test ghep/test/
import { test } from 'node:test';
import assert from 'node:assert/strict';
import {
  crc32, applyPatch, matchRom, parseManifest, openPackage, readPackage,
  hashRomFile, sha256Hex, GhepError, buildPackage, patchUrlProblem, romForSource, slug,
  adler32, deviceKind, guessRegion, patchFor, checkOutput, suspiciousPatch, MAX_PLAIN_PATCH,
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
/** Nối 3 mã CRC32 ở cuối bản vá BPS/UPS (mã thứ 3 tính trên chính bản vá). */
const seal = (body, src, dst) => {
  const head = cat([body, le32(src), le32(dst)]);
  return cat([head, le32(crc32(head))]);
};
const bpsReplace = (src, dst) => seal(cat([enc.encode('BPS1'), varint(src.length), varint(dst.length), varint(0), varint((dst.length - 1) * 4 + 1), dst]), crc32(src), crc32(dst));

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
  const out = applyPatch(src, seal(body, crc32(src), crc32(data)), 'BPS');
  assert.deepEqual([...out], [...data]);
});

test('BPS: CRC đích sai thì từ chối', () => {
  const data = enc.encode('VIETHOA!');
  const src = new Uint8Array(8);
  const body = cat([enc.encode('BPS1'), varint(8), varint(8), varint(0), varint(29), data]);
  assert.throws(() => applyPatch(src, seal(body, crc32(src), 0x12345678)), /kết quả sai/);
  assert.throws(() => applyPatch(src, seal(body, 0x12345678, crc32(data))), /không đúng bản/);
  const broken = seal(body, crc32(src), crc32(data));
  broken[broken.length - 13] ^= 1;
  assert.throws(() => applyPatch(src, broken), /bị hỏng/);
});

test('UPS: đảo bit theo hunk, footer CRC đúng', () => {
  const rom = Uint8Array.from([1, 2, 3, 4]);
  const dst = Uint8Array.from([1, 9, 3, 4]);
  const body = cat([enc.encode('UPS1'), varint(4), varint(4), varint(1), Uint8Array.from([11, 0])]);
  const out = applyPatch(rom, seal(body, crc32(rom), crc32(dst)), 'UPS');
  assert.deepEqual([...out], [...dst]);
});

test('Định dạng chưa hỗ trợ trên web báo rõ, không đoán', () => {
  const aps = enc.encode('APS10abc');
  assert.throws(() => applyPatch(new Uint8Array(4), aps), /chưa ghép được/);
});

test('UPS: byte kết thúc nằm ngay sau cuối tệp vẫn ghép được', () => {
  const rom = Uint8Array.from([1, 2, 3, 4]);
  const dst = Uint8Array.from([1, 2, 3, 9]);
  const body = cat([enc.encode('UPS1'), varint(4), varint(4), varint(3), Uint8Array.from([13, 0])]);
  assert.deepEqual([...applyPatch(rom, seal(body, crc32(rom), crc32(dst)), 'UPS')], [...dst]);
});

test('matchRom: mục headerless tính size sau khi bỏ header (giống app)', () => {
  const rom = { size: 1536, crc32: 'aaaaaaaa', headerless: { crc32: 'bbbbbbbb' } };
  assert.equal(matchRom({ crc32: 'bbbbbbbb', size: 1024, headerless: true }, rom), true);
  assert.equal(matchRom({ crc32: 'aaaaaaaa', size: 1024, headerless: true }, rom), false);
  assert.equal(matchRom({ crc32: 'bbbbbbbb', size: 1536, headerless: true }, rom), false);
  assert.equal(matchRom({ crc32: 'bbbbbbbb', size: 999 }, rom), false);
});

test('hashRomFile: có header SNES thì tính thêm biến thể bỏ 512 byte', async () => {
  const bytes = new Uint8Array(1536).fill(7);
  const file = new File([bytes], 'game.sfc');
  const info = await hashRomFile(file);
  assert.equal(info.size, 1536);
  assert.equal(info.crc32, crc32(bytes).toString(16).padStart(8, '0'));
  assert.equal(info.headerless.crc32, crc32(bytes.subarray(512)).toString(16).padStart(8, '0'));
  assert.equal((await hashRomFile(new File([bytes], 'game.gba'))).headerless, null);
  assert.equal(romForSource(bytes, { headerless: true }).length, 1024);
  assert.equal(romForSource(bytes, { headerless: false }).length, 1536);
});

test('patchUrlProblem: cùng danh sách nơi tải với app', () => {
  assert.equal(patchUrlProblem('https://github.com/aowvn-10diem/aowvn-monika-packs/releases/download/p/a.bps'), null);
  assert.equal(patchUrlProblem('https://aow.vn/tep/a.bps'), null);
  for (const bad of ['http://aow.vn/a.bps', 'https://github.com/ai-do/x/a.bps', 'https://pixeldrain.com/api/file/x',
    'https://aow.vn:443/a.bps', 'https://u@aow.vn/a.bps', 'https://github.com/aowvn-10diem/../x/a.bps', 'khong-phai-url']) {
    assert.ok(patchUrlProblem(bad), bad);
  }
});

const romFile = async (bytes, name) => ({ rom: await hashRomFile(new File([bytes], name)), romBytes: bytes });
const make = async (patch, bytes, name, extra = {}) => buildPackage({
  patch, ...(await romFile(bytes, name)), game: 'Đảo Thử', system: 'snes', version: '1.0', ...extra,
});

test('buildPackage: gói tạo ra mở lại được, khớp đúng ROM và ghép đúng', async () => {
  const src = new Uint8Array(2048).fill(5);
  const dst = new Uint8Array(2048).fill(6);
  const url = 'https://aow.vn/tep/dao-thu.bps';
  const made = await make(bpsReplace(src, dst), src, 'dao.sfc', { patchUrl: url });
  assert.match(made.id, /^dao-thu-vi-[0-9a-f]{8}$/);
  const { manifest, patch } = await openPackage(made.zip);
  assert.equal(manifest.outputName, 'Đảo Thử (Việt hóa).sfc');
  assert.equal(manifest.patchUrl, url);
  assert.equal(matchRom(manifest.sources[0], (await romFile(src, 'dao.sfc')).rom), true);
  assert.deepEqual([...applyPatch(src, patch, manifest.patchFormat)], [...dst]);
  assert.equal(made.packEntry.romSize, 2048);
  assert.equal(made.packEntry.patchUrl, url);
  assert.equal(made.packEntry.patchSha256, manifest.patchSha256);
});

test('buildPackage: chọn nhầm tệp nén thì không tạo gói', async () => {
  const src = new Uint8Array(1024).fill(5);
  for (const name of ['dao.zip', 'dao.RAR', 'dao.7z']) {
    await assert.rejects(make(bpsReplace(src, src), src, name), /tệp nén/);
  }
});

test('buildPackage: bản nước đã chọn nằm trong mục Pack; đoán từ tên tệp', async () => {
  const src = new Uint8Array(1024).fill(5);
  const url = 'https://aow.vn/a.bps';
  assert.equal((await make(bpsReplace(src, src), src, 'dao.sfc', { patchUrl: url, region: 'USA' })).packEntry.romRegion, 'USA');
  assert.equal('romRegion' in (await make(bpsReplace(src, src), src, 'dao.sfc', { patchUrl: url })).packEntry, false);
  assert.equal(guessRegion('Game (Europe) (Rev 1).nds'), 'Europe');
  assert.equal(guessRegion('game usa.nds'), '');
});

test('buildPackage: link ngoài danh sách của app chỉ vào Pack, không vào .monikapatch', async () => {
  const src = new Uint8Array(1024).fill(5);
  const link = 'https://pixeldrain.com/u/AbC123';
  const made = await make(bpsReplace(src, src), src, 'dao.sfc', { patchUrl: link });
  assert.equal(made.packEntry.patchUrl, link);
  assert.equal('patchUrl' in made.manifest, false);
  await assert.rejects(make(bpsReplace(src, src), src, 'dao.sfc', { patchUrl: 'http://aow.vn/a.bps' }), /https/);
});

test('buildPackage: sai ROM thì không tạo gói', async () => {
  const src = new Uint8Array(1024).fill(5);
  await assert.rejects(make(bpsReplace(src, src), new Uint8Array(1024), 'khac.sfc'), /không đúng bản/);
});

test('buildPackage: bản vá làm cho ROM không header thì ghi headerless, không làm Pack', async () => {
  const bare = new Uint8Array(1024).fill(5);
  const headered = cat([new Uint8Array(512), bare]);
  const made = await make(bpsReplace(bare, new Uint8Array(1024).fill(6)), headered, 'dao.smc', { patchUrl: 'https://aow.vn/a.bps' });
  assert.equal(made.manifest.sources[0].headerless, true);
  assert.equal(made.manifest.sources[0].size, 1024);
  assert.equal(matchRom(made.manifest.sources[0], (await romFile(headered, 'dao.smc')).rom), true);
  assert.equal(made.packEntry, null);
  assert.match(made.warnings.join(' '), /header/);
});

test('buildPackage: đường dẫn có dấu cách và [ ] được mã hóa để app đọc được', async () => {
  const src = new Uint8Array(1024).fill(5);
  const made = await make(bpsReplace(src, src), src, 'dao.sfc', { patchUrl: 'https://raw.githubusercontent.com/aowvn-10diem/x/main/Game [T-Vi].bps' });
  assert.equal(made.packEntry.patchUrl, 'https://raw.githubusercontent.com/aowvn-10diem/x/main/Game%20%5BT-Vi%5D.bps');
  assert.ok(patchUrlProblem('https://aow.vn/Game [T-Vi].bps'));
  assert.ok(patchUrlProblem('https://aow.vn/a%zz'));
});

test('buildPackage: tên dài chữ nhiều byte vẫn trong 255 byte, id không trùng giữa các game', async () => {
  const src = new Uint8Array(1024).fill(5);
  const other = new Uint8Array(1024).fill(9);
  const game = 'ゲ'.repeat(90);
  const a = await make(bpsReplace(src, src), src, 'dao.sfc', { game });
  const b = await make(bpsReplace(other, other), other, 'dao.sfc', { game });
  assert.ok(new TextEncoder().encode(a.manifest.outputName + '.part').length <= 255);
  assert.notEqual(a.id, b.id);
});

test('openPackage: tên bản vá có dấu cách và tiếng Việt mở được như app', async () => {
  const patch = cat([enc.encode('PATCH'), enc.encode('EOF')]);
  const manifest = validManifest(await sha256Hex(patch), { patchFile: 'bản vá.ips', patchFormat: 'IPS' });
  const zip = makeZip([
    { name: 'manifest.json', data: enc.encode(JSON.stringify(manifest)) },
    { name: 'bản vá.ips', data: patch },
  ]);
  assert.equal((await openPackage(zip)).manifest.patchFile, 'bản vá.ips');
});

test('slug: bỏ dấu tiếng Việt', () => {
  assert.equal(slug('  Đảo Kho Báu: 2!  '), 'dao-kho-bau-2');
});

test('parseManifest: từ chối thiếu trường, hash sai; bỏ đường dẫn lạ', () => {
  assert.throws(() => parseManifest({ formatVersion: 1 }), GhepError);
  const sha = '0'.repeat(64);
  assert.throws(() => parseManifest(validManifest(sha, { sources: [{ crc32: 'xyz' }] })), GhepError);
  // Đường dẫn app không tải được thì bỏ qua, gói vẫn mở.
  assert.equal(parseManifest(validManifest(sha, { patchUrl: 'https://evil.example/p.bps' })).patchUrl, null);
  assert.equal(parseManifest(validManifest(sha, { patchUrl: 'http://aow.vn/p.bps' })).patchUrl, null);
  assert.equal(parseManifest(validManifest(sha, { patchUrl: 'https://aow.vn/p.bps' })).patchUrl, 'https://aow.vn/p.bps');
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

// Dữ liệu tất định; bản vá dưới đây do xdelta3 3.0.11 tạo từ đúng dữ liệu này (-S none).
const mau = () => {
  let x = 7;
  const src = Uint8Array.from({ length: 4096 }, () => { x = (x * 1103515245 + 12345) % 2147483648; return (x >>> 16) & 255; });
  const dst = new Uint8Array(6000);
  dst.set(src.subarray(0, 1000));
  dst.fill(0x41, 1000, 1400);
  dst.set(enc.encode('Việt hóa '.repeat(40)), 1400);
  dst.set(src.subarray(1000, 4096), 2000);
  dst.set(dst.subarray(2000, 2904), 5096);
  return { src, dst };
};
const XDELTA3 = Uint8Array.from(Buffer.from('1sPEAAQJZHN0Ly9zcmMvBaAAADCucAAOEgZTLN5kQVZp4buHdCBow7NhIAATh2gAgxANI4NUAHgTmBhDhwgADIdohFg=', 'base64'));

test('xdelta: ghép bản vá do xdelta3 tạo (ADD, RUN, COPY từ ROM và từ đích)', () => {
  const { src, dst } = mau();
  assert.deepEqual(applyPatch(src, XDELTA3, 'XDELTA'), dst);
});

test('xdelta: sai ROM, tệp cụt, nén thêm đều báo lỗi, không trả kết quả sai', () => {
  const { src } = mau();
  const other = Uint8Array.from(src);
  other[10] ^= 1;
  assert.throws(() => applyPatch(other, XDELTA3), /kết quả sai/);
  assert.throws(() => applyPatch(src.subarray(0, 100), XDELTA3), /không đúng bản/);
  assert.throws(() => applyPatch(src, XDELTA3.subarray(0, XDELTA3.length - 3)), /bị hỏng/);
  // Một cửa sổ có Delta_Indicator khác 0 (dữ liệu nén thứ cấp).
  const nen = Uint8Array.from([0xD6, 0xC3, 0xC4, 0x00, 0x01, 0x02, 0x00, 0x05, 0x00, 0x07, 0x00, 0x00, 0x00]);
  assert.throws(() => applyPatch(src, nen), /nén thêm/);
});

test('adler32 và nhận thiết bị cho trang một link', () => {
  assert.equal(adler32(enc.encode('Wikipedia')), 0x11e60398);
  assert.equal(deviceKind('Mozilla/5.0 (Linux; Android 14; K) Chrome/130 Mobile'), 'android');
  assert.equal(deviceKind('Mozilla/5.0 (iPhone; CPU iPhone OS 17_0 like Mac OS X)'), 'ios');
  assert.equal(deviceKind('Mozilla/5.0 (Windows NT 10.0; Win64; x64)'), 'pc');
});

test('gói nhiều bản ROM: mỗi bản dùng đúng tệp vá, ra cùng một kết quả', async () => {
  const target = Uint8Array.from({ length: 64 }, (_, i) => i);
  const roms = [10, 20].map((spot) => { const r = target.slice(); r[spot] = 0x7f; return r; });
  const patches = roms.map((r) => bpsReplace(r, target));
  const hashed = await Promise.all(roms.map((r, i) => hashRomFile(new File([r], `Game ${i}.gba`))));
  const base = { patch: patches[0], rom: hashed[0], romBytes: roms[0], game: 'Thử', system: 'gba', version: '1.0', patchUrl: 'https://aow.vn/a.bps' };
  const made = await buildPackage({ ...base, others: [{ patch: patches[1], rom: hashed[1], romBytes: roms[1], patchUrl: 'https://aow.vn/b.bps', region: 'Europe' }] });
  assert.equal(made.packVersion, 2);
  assert.equal(made.packEntry.otherRoms.length, 1);
  const pack = await openPackage(made.zip);
  assert.equal(pack.manifest.formatVersion, 2);
  for (let i = 0; i < 2; i++) {
    const source = pack.manifest.sources.find((x) => matchRom(x, hashed[i]));
    const out = applyPatch(roms[i], patchFor(pack, source), pack.manifest.patchFormat);
    await checkOutput(pack.manifest, out);
    assert.deepEqual(out, target);
  }
  await assert.rejects(checkOutput(pack.manifest, roms[0]), GhepError);
  const other = target.slice(); other[0] = 9;
  await assert.rejects(buildPackage({ ...base, others: [{ patch: bpsReplace(roms[1], other), rom: hashed[1], romBytes: roms[1] }] }), /kết quả khác/);
  assert.equal(suspiciousPatch(MAX_PLAIN_PATCH + 1, 1024), true);
  assert.equal(suspiciousPatch(MAX_PLAIN_PATCH, 1024), false);
});
