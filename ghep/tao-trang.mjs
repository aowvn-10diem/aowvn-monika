// Trang tạo trang ghép (dành cho chủ dự án). Mọi chữ hiển thị đi qua textContent, không dùng innerHTML.
import { GhepError } from './ghep-core.mjs';
import {
  REPO, github, guess, pageName, preparePatch, recentRuns, send, stepStates,
} from './tao-trang-core.mjs';

const KEY = 'monika-tao-trang-khoa';
const POLL = 15000;
const $ = (id) => document.getElementById(id);
const el = (tag, text, cls) => { const e = document.createElement(tag); e.textContent = text; if (cls) e.className = cls; return e; };
const msg = (target, text, cls = '') => target.replaceChildren(el('div', text, `msg ${cls}`));
const words = (e) => (e instanceof GhepError ? e.message : 'Có lỗi lạ. Hãy tải lại trang rồi thử lại.');
const pageUrl = (name) => new URL(`./tai.html?goi=${name}`, location.href).href;
const wait = (ms) => new Promise((r) => setTimeout(r, ms));

let api = null;
let watching = 0;

// GitHub điền sẵn tên, thời hạn và quyền của khóa từ đường dẫn này.
$('newToken').href = `https://github.com/settings/personal-access-tokens/new?${new URLSearchParams({
  name: 'Tao trang ghep Monika', target_name: REPO.split('/')[0], expires_in: '90', contents: 'write', actions: 'write',
})}`;

let systems = [];
try {
  systems = (await (await fetch('../config.json', { cache: 'no-cache' })).json()).systems.filter((s) => s.extensions?.length && s.runner !== 'apk');
} catch { msg($('result'), 'Không tải được danh sách hệ máy. Hãy tải lại trang.', 'bad'); }
$('system').replaceChildren(new Option('Chọn hệ máy', ''), ...systems.map((s) => new Option(s.name || s.id, s.id)));

function signedIn(on) {
  $('login').hidden = on;
  $('form').hidden = !on;
  $('logout').hidden = !on;
  if (!on) { $('recent').hidden = true; $('run').hidden = true; watching++; }
}

async function login(token) {
  api = github(token);
  const runs = await recentRuns(api);
  signedIn(true);
  showRuns(runs);
  const live = runs.find((r) => r.status !== 'completed');
  if (live) watch(live.commit, live.name);
}

$('loginForm').addEventListener('submit', async (ev) => {
  ev.preventDefault();
  const token = $('token').value.trim();
  msg($('loginInfo'), 'Đang kiểm khóa…');
  try {
    await login(token);
    ($('remember').checked ? localStorage : sessionStorage).setItem(KEY, token);
    $('token').value = '';
    $('loginInfo').replaceChildren();
  } catch (e) { msg($('loginInfo'), words(e), 'bad'); }
});
$('forget').addEventListener('click', () => { localStorage.removeItem(KEY); sessionStorage.removeItem(KEY); api = null; signedIn(false); });

function showRuns(runs) {
  $('recent').hidden = !runs.length;
  $('runs').replaceChildren(...runs.map((r) => {
    const li = document.createElement('li');
    const good = r.conclusion === 'success';
    const a = el('a', r.name);
    a.href = good ? pageUrl(r.name) : r.url;
    a.target = '_blank';
    a.rel = 'noreferrer';
    const state = r.status !== 'completed' ? 'đang dựng' : good ? 'xong' : 'lỗi';
    li.append(a, el('span', `${new Date(r.at).toLocaleString('vi-VN', { dateStyle: 'short', timeStyle: 'short' })}, ${state}`, 'muted'));
    return li;
  }));
}

for (const id of ['original', 'second']) {
  const input = $(id);
  const box = input.closest('.drop');
  for (const type of ['dragenter', 'dragover']) input.addEventListener(type, () => box.classList.add('over'));
  for (const type of ['dragleave', 'drop']) input.addEventListener(type, () => box.classList.remove('over'));
  input.addEventListener('change', () => {
    const file = input.files[0];
    box.classList.toggle('has', Boolean(file));
    $(`${id}Name`).textContent = file ? file.name : 'Chọn hoặc kéo tệp vào đây';
    if (file && id === 'original') {
      const found = guess(file, systems);
      $('game').value = found.game;
      $('region').value = found.region;
      if (found.system) $('system').value = found.system;
      nameChanged();
    }
  });
}

let checking = 0;
async function nameChanged() {
  const mine = ++checking;
  const name = pageName($('game').value.trim());
  $('replaceRow').hidden = true;
  $('replace').checked = false;
  $('link').textContent = name ? `Đường dẫn: ${pageUrl(name)}` : '';
  if (!name) return;
  const exists = await fetch(`./va/${name}/goi.json`, { cache: 'no-store' }).then((r) => r.ok, () => false);
  if (mine === checking) $('replaceRow').hidden = !exists;
}
$('game').addEventListener('input', nameChanged); // không dùng change: bố cục nhảy lúc rời ô làm trượt cú bấm nút

$('form').addEventListener('submit', async (ev) => {
  ev.preventDefault();
  const box = $('result');
  const progress = (t) => msg(box, t);
  $('make').disabled = true;
  try {
    if (!$('replaceRow').hidden && !$('replace').checked) throw new GhepError('Trang này đã có. Đánh dấu ô “Thay bằng bản mới”, hoặc đổi tên game.');
    const prepared = await preparePatch({ original: $('original').files[0], second: $('second').files[0] }, progress);
    const sent = await send(api, prepared, {
      game: $('game').value, system: $('system').value, version: $('version').value, region: $('region').value, replace: $('replace').checked,
    }, progress);
    box.replaceChildren(...sent.warnings.map((w) => el('div', w, 'msg')));
    watch(sent.commit, sent.name);
  } catch (e) {
    console.error(e);
    msg(box, words(e), 'bad');
  } finally {
    $('make').disabled = false;
  }
});

function drawSteps(jobs) {
  $('steps').replaceChildren(...stepStates(jobs).map(({ label, state }) => {
    const li = el('li', label);
    li.dataset.state = state;
    return li;
  }));
}

/** Theo dõi một lượt dựng tới khi trang mở được. Đóng trang rồi mở lại vẫn theo dõi tiếp. */
async function watch(commit, name) {
  const mine = ++watching;
  $('run').hidden = false;
  $('runTitle').textContent = `Đang tạo trang ${name}`;
  drawSteps([]);
  msg($('runInfo'), 'GitHub đang dựng app. Có thể đóng trang này, lượt dựng vẫn chạy tiếp.');
  $('run').scrollIntoView({ block: 'nearest' });
  let run = null;
  while (mine === watching) {
    try {
      const runs = await recentRuns(api);
      if (mine !== watching) return;
      showRuns(runs);
      run = runs.find((r) => r.commit === commit) || run;
      if (run) drawSteps((await api('GET', `/actions/runs/${run.id}/jobs?per_page=30`)).jobs);
      if (mine !== watching) return;
      if (run?.status === 'completed') break;
    } catch (e) {
      if (mine !== watching) return;
      msg($('runInfo'), `${words(e)} Trang sẽ tự kiểm lại.`, 'bad');
    }
    await wait(POLL);
  }
  if (mine !== watching) return;
  if (run.conclusion !== 'success') {
    const a = el('a', 'Xem lý do trên GitHub');
    a.href = run.url;
    a.target = '_blank';
    a.rel = 'noreferrer';
    $('runTitle').textContent = `Chưa tạo được trang ${name}`;
    $('runInfo').replaceChildren(el('div', 'Lượt dựng bị lỗi, trang cũ (nếu có) giữ nguyên.', 'msg bad'), a);
    return;
  }
  msg($('runInfo'), 'Đã đăng. Đang chờ trang hiện lên web, thường khoảng một phút…');
  for (let i = 0; i < 40 && mine === watching; i++) {
    const goi = await fetch(`./va/${name}/goi.json?luot=${run.id}-${i}`, { cache: 'no-store' }).then((r) => (r.ok ? r.json() : null), () => null);
    if (mine !== watching) return;
    if (goi && goi.luot >= run.id) { done(name, goi); return; }
    await wait(POLL);
  }
  if (mine === watching) msg($('runInfo'), 'Lượt dựng đã xong nhưng web chưa cập nhật. Hãy mở trang sau ít phút.');
}

function done(name, goi) {
  const url = pageUrl(name);
  const button = (text, href) => { const a = el('a', text, 'button'); a.href = href; a.target = '_blank'; a.rel = 'noreferrer'; return a; };
  const copy = el('button', 'Sao chép đường dẫn');
  copy.type = 'button';
  copy.addEventListener('click', async () => {
    try { await navigator.clipboard.writeText(url); copy.textContent = 'Đã sao chép'; } catch { copy.textContent = url; }
  });
  const share = el('div', '', 'share');
  share.append(copy, button('Mở trang', url));
  const files = el('p', 'Tệp trên Pixeldrain: ', 'muted');
  [['APK Android', goi.apk], ['Bản Windows', goi.pc]].forEach(([text, href], i) => {
    const a = el('a', text);
    a.href = href;
    a.target = '_blank';
    a.rel = 'noreferrer';
    if (i) files.append(' · ');
    files.append(a);
  });
  $('runTitle').textContent = `Trang ${goi.title} đã sẵn sàng`;
  $('runInfo').replaceChildren(el('div', url, 'msg ok'), share, files, el('p', 'Hãy cài thử APK và ghép thử một lần trước khi gửi người chơi.', 'muted'));
}

const saved = sessionStorage.getItem(KEY) || localStorage.getItem(KEY);
if (saved) login(saved).catch((e) => { signedIn(false); msg($('loginInfo'), words(e), 'bad'); });
