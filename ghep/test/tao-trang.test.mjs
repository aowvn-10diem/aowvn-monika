// Chạy: node --test ghep/test/
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { randomBytes } from 'node:crypto';
import { applyPatch, openPackage, GhepError } from '../ghep-core.mjs';
import { createBps } from '../tao-bps.mjs';
import { gameName, github, guess, pageName, parseTitle, preparePatch, send, stepStates } from '../tao-trang-core.mjs';

const original = new Uint8Array(randomBytes(200000));
const translated = new Uint8Array(Buffer.concat([original.subarray(0, 5000), randomBytes(300), original.subarray(5000)]));
const file = (name, data) => new File([data], name);
const rom = file('Tro Thu (USA) (Rev 1).nds', original);
const meta = { game: 'Trò Thử', system: 'nds', version: '1.0', region: 'USA' };
const same = (a, b) => assert.equal(Buffer.compare(Buffer.from(a), Buffer.from(b)), 0);

function fakeGithub() {
  const calls = [];
  const api = async (method, path, body) => {
    calls.push({ method, path, body });
    return { sha: path === '/git/commits' ? 'c'.repeat(40) : `sha${calls.length}` };
  };
  return { api, calls };
}

test('tên game, tên trang, hệ máy và bản nước đoán từ tên tệp', () => {
  assert.equal(gameName('Tro Thu (USA) [b1].nds'), 'Tro Thu');
  assert.equal(pageName('Đảo Giấu Vàng 2'), 'dao-giau-vang-2');
  assert.equal(pageName('ポケモン'), '');
  assert.match(pageName('a '.repeat(90)), /^[a-z0-9-]{1,64}$/);
  assert.deepEqual(guess(rom, [{ id: 'nds', extensions: ['nds'] }]), { game: 'Tro Thu', region: 'USA', system: 'nds' });
});

test('game gốc + game đã Việt hóa: tách bản vá nhỏ, ghép lại đúng từng byte', async () => {
  const made = await preparePatch({ original: rom, second: file('viet.nds', translated) });
  assert.equal(made.fromRom, true);
  assert.ok(made.patch.length < 1000);
  same(applyPatch(original, made.patch, 'BPS'), translated);
});

test('thiếu game gốc, tệp nén, hai tệp giống nhau hoặc khác hẳn nhau: báo rõ và dừng', async () => {
  const second = file('viet.nds', translated);
  await assert.rejects(preparePatch({ second }), /Cần thêm game gốc/);
  await assert.rejects(preparePatch({ original: file('a.zip', original), second }), /đang nén/);
  await assert.rejects(preparePatch({ original: rom, second: file('viet.nds', original) }), /giống hệt/);
  await assert.rejects(preparePatch({ original: rom, second: file('khac.nds', randomBytes(200000)) }), /không cùng một bản game/);
});

test('gửi: chỉ có bản vá và gói lên mạng, nội dung Pack trỏ đúng commit', async () => {
  const patch = await createBps(original, translated);
  const prepared = await preparePatch({ original: rom, second: file('va.bps', patch) });
  assert.equal(prepared.fromRom, false);
  const { api, calls } = fakeGithub();
  const sent = await send(api, prepared, meta);
  assert.deepEqual([sent.name, sent.commit], ['tro-thu', 'c'.repeat(40)]);
  assert.deepEqual(calls.map((c) => c.path), ['/git/blobs', '/git/blobs', '/git/trees', '/git/commits', '/git/refs', '/actions/workflows/tao-trang-ghep.yml/dispatches']);
  same(Buffer.from(calls[0].body.content, 'base64'), patch);
  const pack = await openPackage(new Uint8Array(Buffer.from(calls[1].body.content, 'base64')));
  assert.ok(calls[1].body.content.length < 4000, 'gói không chứa game');
  assert.equal(pack.manifest.patchUrl, null);
  assert.deepEqual(calls[2].body.tree.map((t) => t.path), ['ghep/va/tro-thu/patch.bps', 'ghep/va/tro-thu/ban-va.monikapatch']);
  assert.equal(calls[4].body.ref, `refs/heads/goi/${'c'.repeat(40)}`);
  const { ref, inputs } = calls[5].body;
  assert.deepEqual([ref, inputs.thu_muc, inputs.commit, inputs.ghi_de], ['main', 'tro-thu', 'c'.repeat(40), 'false']);
  const entry = JSON.parse(inputs.goi).patches[0];
  assert.equal(entry.patchUrl, `https://raw.githubusercontent.com/aowvn-10diem/aowvn-monika/${'c'.repeat(40)}/ghep/va/tro-thu/patch.bps`);
  assert.deepEqual([entry.id, entry.patchSha256, entry.romSize, entry.romRegion], [pack.manifest.id, pack.manifest.patchSha256, 200000, 'USA']);
});

test('bản vá không hợp game gốc: không gửi gì', async () => {
  const patch = await createBps(original, translated);
  const prepared = await preparePatch({ original: file('khac.nds', randomBytes(200000)), second: file('va.bps', patch) });
  const { api, calls } = fakeGithub();
  await assert.rejects(send(api, prepared, meta), GhepError);
  assert.equal(calls.length, 0);
});

test('GitHub từ chối: câu báo dễ hiểu, không lộ khóa', async () => {
  for (const [status, words] of [[401, /hết hạn/], [403, /chưa đủ quyền/], [404, /chưa đủ quyền/], [500, /500/]]) {
    const api = github('bi-mat', async () => new Response('{}', { status }));
    await assert.rejects(api('GET', '/x'), (e) => e instanceof GhepError && words.test(e.message) && !e.message.includes('bi-mat'));
  }
});

test('đọc tên lượt và trạng thái từng bước', () => {
  assert.deepEqual(parseTitle(`Trang ghép: tro-thu (${'a'.repeat(40)})`), { name: 'tro-thu', commit: 'a'.repeat(40) });
  assert.equal(parseTitle('Khác'), null);
  const job = (name, status, conclusion = null) => ({ name, status, conclusion });
  const states = (jobs) => stepStates(jobs).map((s) => s.state);
  assert.deepEqual(states([]), ['cho', 'cho', 'cho', 'cho']);
  assert.deepEqual(states([job('Kiểm gói', 'completed', 'success'), job('Dựng app / va', 'completed', 'success'), job('Dựng app / pc', 'in_progress')]), ['xong', 'dang', 'dang', 'cho']);
  assert.deepEqual(states([job('Kiểm gói', 'completed', 'success'), job('Dựng app / va', 'completed', 'success'), job('Dựng app / pack', 'completed', 'success'),
    job('Dựng app / pc', 'completed', 'failure'), job('Đẩy Pixeldrain và đăng trang', 'completed', 'skipped')]), ['xong', 'xong', 'loi', 'cho']);
});
