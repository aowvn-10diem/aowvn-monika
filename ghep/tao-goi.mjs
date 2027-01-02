// Trang tạo gói: .monikapatch để chia sẻ, và monika-pack.json để làm Monika Pack. Không gửi tệp nào đi.
import {
  buildPackage, hashRomFile, extOf, guessRegion, GhepError, MAX_PATCH_BYTES, MAX_ROM_BYTES,
} from './ghep-core.mjs';

const $ = (id) => document.getElementById(id);
const el = (tag, text, cls) => { const e = document.createElement(tag); e.textContent = text; if (cls) e.className = cls; return e; };
let urls = [];

// Danh sách hệ máy lấy từ cấu hình app đã công bố trên chính trang này.
let systems = [];
try {
  const res = await fetch('../config.json', { cache: 'no-cache' });
  systems = (await res.json()).systems.filter((s) => s.extensions?.length && s.runner !== 'apk');
} catch {
  $('result').replaceChildren(el('div', 'Không tải được danh sách hệ máy. Hãy tải lại trang.', 'msg bad'));
}
$('system').replaceChildren(new Option('Chọn hệ máy', ''), ...systems.map((s) => new Option(s.name || s.id, s.id)));

$('rom').addEventListener('change', () => {
  const file = $('rom').files[0];
  const found = file && systems.find((s) => s.extensions.some((e) => e.toLowerCase() === extOf(file.name)));
  if (found) $('system').value = found.id;
  if (file) $('region').value = guessRegion(file.name);
});

$('addRom').addEventListener('click', () => {
  const block = $('otherRom').content.firstElementChild.cloneNode(true);
  block.querySelector('[data-remove]').addEventListener('click', () => block.remove());
  block.querySelector('[data-rom]').addEventListener('change', (ev) => {
    const file = ev.target.files[0];
    if (file) block.querySelector('[data-region]').value = guessRegion(file.name);
  });
  $('others').append(block);
});

const bytesOf = async (file) => new Uint8Array(await file.arrayBuffer());

/** Các khối "Bản game khác" → dữ liệu cho buildPackage. */
async function readOthers() {
  const out = [];
  for (const block of $('others').children) {
    const patchFile = block.querySelector('[data-patch]').files[0];
    const romFile = block.querySelector('[data-rom]').files[0];
    if (!patchFile || !romFile) throw new GhepError('Mỗi bản game khác cần đủ tệp bản vá và tệp game gốc.');
    if (patchFile.size > MAX_PATCH_BYTES) throw new GhepError('Tệp bản vá quá lớn (tối đa 256 MB).');
    out.push({
      patch: await bytesOf(patchFile),
      rom: await hashRomFile(romFile),
      romBytes: romFile.size <= MAX_ROM_BYTES ? await bytesOf(romFile) : null,
      patchUrl: block.querySelector('[data-url]').value,
      region: block.querySelector('[data-region]').value,
    });
  }
  return out;
}

function link(text, data, name, type) {
  const url = URL.createObjectURL(new Blob([data], { type }));
  urls.push(url);
  const a = el('a', text, 'button');
  a.href = url;
  a.download = name;
  return a;
}

$('form').addEventListener('submit', async (ev) => {
  ev.preventDefault();
  const box = $('result');
  urls.forEach((u) => URL.revokeObjectURL(u));
  urls = [];
  $('make').disabled = true;
  box.replaceChildren(el('div', 'Đang kiểm tệp…', 'msg'));
  try {
    const patchFile = $('patch').files[0];
    const romFile = $('rom').files[0];
    if (!patchFile || !romFile) throw new GhepError('Hãy chọn đủ tệp bản vá và tệp game gốc.');
    if (patchFile.size > MAX_PATCH_BYTES) throw new GhepError('Tệp bản vá quá lớn (tối đa 256 MB).');
    const rom = await hashRomFile(romFile);
    const made = await buildPackage({
      patch: new Uint8Array(await patchFile.arrayBuffer()),
      rom,
      romBytes: romFile.size <= MAX_ROM_BYTES ? new Uint8Array(await romFile.arrayBuffer()) : null,
      romFile, // game lớn: ghép thử theo luồng
      game: $('game').value,
      system: $('system').value,
      version: $('version').value,
      patchUrl: $('url').value,
      region: $('region').value,
      others: await readOthers(),
    });
    box.replaceChildren(el('div', 'Đã tạo gói.', 'msg ok'), ...made.warnings.map((w) => el('div', w, 'msg')));
    box.append(link('Tải gói .monikapatch', made.zip, `${made.id}.monikapatch`, 'application/octet-stream'));
    if (made.packEntry) {
      // Một dòng để dán thẳng vào ô nhập của lệnh "Tạo Monika Pack".
      const json = JSON.stringify({ formatVersion: made.packVersion, patches: [made.packEntry] });
      const area = document.createElement('textarea');
      area.readOnly = true;
      area.value = json;
      const copy = el('button', 'Sao chép nội dung Pack');
      copy.type = 'button';
      copy.addEventListener('click', async () => {
        try { await navigator.clipboard.writeText(json); copy.textContent = 'Đã sao chép'; } catch { area.select(); }
      });
      const label = el('label', 'Nội dung Monika Pack');
      label.htmlFor = area.id = 'packJson';
      box.append(label, area, copy, document.createTextNode(' '), link('Tải monika-pack.json', json, 'monika-pack.json', 'application/json'));
    }
  } catch (e) {
    box.replaceChildren(el('div', e instanceof GhepError ? e.message : 'Không tạo được gói. Hãy kiểm lại tệp.', 'msg bad'));
  } finally {
    $('make').disabled = false;
  }
});
