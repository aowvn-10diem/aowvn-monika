// Chạy: node --test ghep/test/
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { randomBytes } from 'node:crypto';
import { crc32 as zlibCrc } from 'node:zlib';
import { applyPatch, applyXdeltaStream, crc32, openPackage, GhepError, MAX_ROM_BYTES } from '../ghep-core.mjs';
import { blockSize, createXdelta } from '../tao-xdelta.mjs';
import { createBps } from '../tao-bps.mjs';
import { preparePatch, send } from '../tao-trang-core.mjs';

const cat = (...p) => new Uint8Array(Buffer.concat(p));
const noise = (n) => new Uint8Array(randomBytes(n));
const same = (a, b, name) => assert.equal(Buffer.compare(Buffer.from(a), Buffer.from(b)), 0, name);
const blob = (a) => new Blob([a]);

/** Ghép theo luồng và ghép trong bộ nhớ phải ra cùng một tệp. */
async function check(a, b, name) {
  const made = await createXdelta(blob(a), blob(b));
  assert.equal(made.crc32, crc32(a), name);
  const out = [];
  const info = await applyXdeltaStream(blob(a), made.patch, async (x) => out.push(x));
  same(cat(...out), b, `${name}: theo luồng`);
  same(applyPatch(a, made.patch, 'XDELTA'), b, `${name}: trong bộ nhớ`);
  assert.deepEqual(info, { size: b.length, checked: true });
  return made;
}

test('CRC32 tính 16 byte một lần khớp với zlib', () => {
  for (const n of [0, 1, 15, 16, 17, 1000, 65537]) { const a = noise(n); assert.equal(crc32(a), zlibCrc(a)); }
});

test('sửa chỗ nhỏ, chèn, cắt, dời khối, đệm: ghép lại đúng từng byte, bản vá nhỏ', async () => {
  const a = noise(700000);
  const edited = a.slice();
  for (let i = 1000; i < a.length; i += 50000) edited.set(noise(20), i);
  const cases = {
    'sửa chỗ nhỏ': [edited, 1500],
    'chèn làm xê dịch': [cat(a.subarray(0, 100001), noise(3333), a.subarray(100001)), 3600],
    'cắt bớt': [cat(a.subarray(0, 300000), a.subarray(355555)), 200],
    'đổi chỗ hai nửa': [cat(a.subarray(350000), a.subarray(0, 350000)), 400],
    'đệm thêm 0xFF': [cat(a, new Uint8Array(500000).fill(255)), 200],
    'thêm khối chép lại': [cat(a, a.subarray(1234, 200000)), 300],
  };
  for (const [name, [b, limit]] of Object.entries(cases)) {
    const made = await check(a, b, name);
    assert.ok(made.changed && made.patch.length < limit, `${name}: ${made.patch.length} byte`);
  }
});

test('tệp tí hon, toàn số 0, khác hẳn nhau vẫn ghép đúng', async () => {
  const zero = new Uint8Array(100000);
  await check(noise(1), noise(3), 'tí hon');
  await check(zero, cat(zero, noise(50), zero), 'số 0');
  await check(noise(90000), noise(80000), 'khác hẳn');
  const a = noise(5000);
  assert.equal((await check(a, a, 'giống hệt')).changed, false);
});

test('qua ranh giới cửa sổ 8 MB', async () => {
  const a = noise(9 * 1024 * 1024);
  const b = cat(a.subarray(0, 8388600), noise(40), a.subarray(8388600));
  assert.ok((await check(a, b, 'ranh giới')).patch.length < 400);
});

test('quá trần thì dừng; game khác bản thì ghép báo sai chứ không ra tệp hỏng', async () => {
  const a = noise(300000), b = a.slice();
  b.set(noise(100), 5000);
  await assert.rejects(createXdelta(blob(a), blob(noise(300000)), undefined, { maxPatch: 1000, tooBig: 'quá trần' }), /quá trần/);
  const { patch } = await createXdelta(blob(a), blob(b));
  await assert.rejects(applyXdeltaStream(blob(noise(300000)), patch), GhepError);
  await assert.rejects(applyXdeltaStream(blob(a.subarray(0, 1000)), patch), /không đúng bản/);
});

test('cỡ khối: game 20 GB dùng khối đúng một sector đĩa', () => {
  assert.equal(blockSize(20 * 1024 ** 3), 2048);
  assert.equal(blockSize(300 * 1024 ** 2), 64);
});

/** Tệp giả `size` byte, nội dung tính theo vị trí nên không tốn bộ nhớ; `edits`: [[vị trí, dữ liệu]]. */
function bigFile(name, size, edits = []) {
  const tile = Uint32Array.from({ length: 1 << 18 }, (_, i) => Math.imul(i + 1, 0x9E3779B1) ^ (i >>> 3));
  const read = (from, to) => {
    const out = new Uint8Array(Math.max(0, Math.min(to, size) - from));
    const bytes = new Uint8Array(tile.buffer);
    for (let p = 0; p < out.length;) {
      const at = (from + p) % bytes.length, n = Math.min(bytes.length - at, out.length - p);
      out.set(bytes.subarray(at, at + n), p);
      const k = Math.floor((from + p) / bytes.length) & 255; // mỗi khúc 1 MB khác nhau một chút
      for (let i = p + ((61 - (at % 61)) % 61); i < p + n; i += 61) out[i] ^= k;
      p += n;
    }
    for (const [at, data] of edits) for (let i = Math.max(0, from - at); i < data.length && at + i < to; i++) if (at + i >= from) out[at + i - from] = data[i];
    return out.buffer;
  };
  return { name, size, slice: (from, to = size) => ({ arrayBuffer: async () => read(from, Math.min(to, size)) }) };
}

const meta = { game: 'Trò Lớn', system: 'psp', version: '1.0', region: '' };

test('game hơn 256 MB: tách xdelta, ghép thử, gửi đi chỉ có bản vá', async () => {
  const size = MAX_ROM_BYTES + 5 * 1024 * 1024 + 7;
  const original = bigFile('Tro Lon (USA).iso', size);
  const translated = bigFile('viet.iso', size + 4096, [[1000, noise(500)], [200000000, noise(70000)]]);
  const steps = [];
  const prepared = await preparePatch({ original, second: translated }, (t) => steps.push(t));
  const calls = [];
  const sent = await send(async (method, path, body) => { calls.push({ path, body }); return { sha: 'c'.repeat(40) }; }, prepared, meta, (t) => steps.push(t));
  assert.deepEqual(sent.warnings, []);
  const pack = await openPackage(new Uint8Array(Buffer.from(calls[0].body.content, 'base64')));
  assert.equal(pack.manifest.patchFormat, 'XDELTA');
  assert.ok(pack.patch.length < 90000, `${pack.patch.length}`);
  const [source] = pack.manifest.sources;
  assert.equal(source.size, size);
  assert.equal(source.sha1, null);
  const entry = JSON.parse(calls.at(-1).body.inputs.goi).patches[0];
  assert.deepEqual([entry.romCrc32, entry.romSha1, entry.romSize], [source.crc32, '', size]);
  assert.ok(steps.includes('Đang tách bản vá… 100%') && steps.includes('Đang ghép thử… 100%'));
});

test('game hơn 256 MB kèm bản vá có sẵn: BPS bị từ chối kèm cách làm, xdelta sai bản thì báo', async () => {
  const original = bigFile('a.iso', MAX_ROM_BYTES + 1);
  const small = noise(3000);
  const bps = new File([await createBps(small, noise(3000))], 'a.bps');
  await assert.rejects(preparePatch({ original, second: bps }), /game đã Việt hóa thay cho bản vá/);
  const { patch } = await createXdelta(blob(small), blob(cat(small, noise(9))));
  const prepared = await preparePatch({ original, second: new File([patch], 'a.xdelta') });
  await assert.rejects(send(async () => assert.fail('không được gửi gì'), prepared, meta), GhepError);
});

test('game hơn 20 GB: báo rõ', async () => {
  await assert.rejects(preparePatch({ original: bigFile('a.iso', 21 * 1024 ** 3), second: bigFile('b.iso', 21 * 1024 ** 3) }), /20 GB/);
});

test('gói lớn gửi thành nhiều phần, rớt mạng thì gửi lại phần đó', async () => {
  const fresh = noise(70000);
  const original = bigFile('a.iso', MAX_ROM_BYTES + 4096);
  const second = bigFile('b.iso', MAX_ROM_BYTES + 4096, [[5000, fresh]]);
  const prepared = await preparePatch({ original, second });
  const parts = [], other = [];
  let drop = true;
  const sent = await send(async (method, path, body) => {
    if (path !== '/git/blobs') { other.push({ path, body }); return { sha: 'c'.repeat(40) }; }
    if (drop) { drop = false; throw Object.assign(new GhepError('mạng'), { retry: true }); }
    parts.push(Buffer.from(body.content, 'base64'));
    return { sha: `s${parts.length}` };
  }, prepared, meta, undefined, 65536);
  assert.equal(sent.name, 'tro-lon');
  assert.equal(parts.length, 2);
  assert.deepEqual(other[0].body.tree.map((t) => t.path.split('/').pop()), ['ban-va.monikapatch.001', 'ban-va.monikapatch.002']);
  assert.equal(other.at(-1).body.inputs.so_phan, '2');
  const pack = await openPackage(new Uint8Array(Buffer.concat(parts)));
  assert.ok(pack.patch.length > fresh.length);
});
