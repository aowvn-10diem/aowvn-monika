// Giao diện trang ghép bản Việt hóa. Mọi chữ hiển thị đi qua textContent, không dùng innerHTML.
import {
  openPackage, applyPatch, patchFor, checkOutput, detectFormat, hashRomFile, matchRom, romForSource, extOf,
  GhepError, WEB_APPLY_FORMATS, MAX_PATCH_BYTES, MAX_ROM_BYTES,
} from './ghep-core.mjs';

const $ = (id) => document.getElementById(id);
const el = (tag, text, cls) => { const e = document.createElement(tag); e.textContent = text; if (cls) e.className = cls; return e; };
const msg = (target, text, cls = '') => target.replaceChildren(el('div', text, `msg ${cls}`));

let pack = null;    // { manifest, patch } hoặc { raw: true, name, patch, format }
let chosen = null;  // { file, source }: ROM đã kiểm, sẵn sàng ghép
let packRun = 0;    // bỏ kết quả cũ khi người dùng chọn tệp khác trong lúc đang đọc
let romRun = 0;
let resultUrl = null;

function reset() {
  chosen = null;
  $('apply').disabled = true;
  $('result').replaceChildren();
  if (resultUrl) URL.revokeObjectURL(resultUrl);
  resultUrl = null;
}

function showPackInfo(p) {
  const box = $('packInfo');
  box.replaceChildren();
  if (p.raw) {
    box.append(el('div', p.format === 'IPS' || p.format === 'XDELTA'
      ? `Tệp vá ${p.format} có thể không kiểm được game đúng hay sai. Hãy chắc bạn chọn đúng bản game mà người dịch ghi.`
      : 'Trang sẽ tự kiểm tệp game có đúng bản không khi ghép.', 'msg'));
    return;
  }
  const m = p.manifest;
  const dl = document.createElement('dl');
  const row = (k, v) => dl.append(el('dt', k), el('dd', v));
  row('Game', m.game);
  row('Hệ máy', m.system.toUpperCase());
  row('Bản Việt hóa', m.version);
  if (m.sources.length > 1) box.append(el('div', 'Có một trong các bản dưới đây là ghép được.', 'msg'));
  for (const s of m.sources) {
    row('Cần game', s.nameHint || '(người làm gói không ghi tên)');
    row('Mã kiểm tra', s.crc32 ? `CRC32 ${s.crc32}` : `SHA-1 ${s.sha1}`);
  }
  box.append(dl);
}

$('pack').addEventListener('change', async (ev) => {
  const run = ++packRun;
  ++romRun;
  pack = null;
  reset();
  $('rom').value = '';
  $('rom').disabled = true;
  $('romInfo').replaceChildren();
  $('packInfo').replaceChildren();
  const file = ev.target.files[0];
  if (!file) return;
  try {
    if (file.size > MAX_PATCH_BYTES) throw new GhepError('Tệp quá lớn (tối đa 256 MB). Hãy mở bằng app Monika.');
    const bytes = new Uint8Array(await file.arrayBuffer());
    let next;
    if (/\.monikapatch$/i.test(file.name)) {
      next = await openPackage(bytes);
      if (new Set(next.manifest.sources.map((s) => s.disc)).size > 1) throw new GhepError('Game nhiều đĩa: trang chưa hỗ trợ ghép.');
    } else {
      const format = detectFormat(bytes);
      if (!format) throw new GhepError('Đây không phải gói Việt hóa hay tệp vá mà trang nhận ra.');
      next = { raw: true, name: file.name, patch: bytes, format };
    }
    if (run !== packRun) return;
    const format = next.raw ? next.format : next.manifest.patchFormat;
    if (!WEB_APPLY_FORMATS.has(format)) throw new GhepError(`Trang web chưa ghép được loại ${format}. Hãy mở gói này bằng app Monika trên Android.`);
    pack = next;
    showPackInfo(pack);
    $('rom').disabled = false;
  } catch (e) {
    if (run !== packRun) return;
    msg($('packInfo'), e instanceof GhepError ? e.message : 'Không mở được tệp. Có thể tệp bị hỏng.', 'bad');
  }
});

$('rom').addEventListener('change', async (ev) => {
  const run = ++romRun;
  reset();
  $('romInfo').replaceChildren();
  const file = ev.target.files[0];
  if (!file || !pack) return;
  if (file.size > MAX_ROM_BYTES) { msg($('romInfo'), 'Tệp game lớn hơn 256 MB. Hãy ghép bằng app Monika trên Android hoặc Windows.', 'bad'); return; }
  msg($('romInfo'), 'Đang kiểm tệp game…');
  try {
    if (pack.raw) {
      chosen = { file, source: null };
      msg($('romInfo'), `Đã chọn ${file.name}.`, 'ok');
    } else {
      const rom = await hashRomFile(file);
      if (run !== romRun) return;
      const source = pack.manifest.sources.find((s) => matchRom(s, rom));
      if (!source) {
        msg($('romInfo'), `Tệp game này không đúng bản (CRC32 của bạn là ${rom.crc32}). Hãy chọn đúng bản game ghi ở bước 1.`, 'bad');
        return;
      }
      chosen = { file, source };
      msg($('romInfo'), `Đúng bản game: ${file.name}.`, 'ok');
    }
    $('apply').disabled = false;
  } catch (e) {
    if (run !== romRun) return;
    msg($('romInfo'), 'Không đọc được tệp game.', 'bad');
  }
});

$('apply').addEventListener('click', async () => {
  if (!pack || !chosen) return;
  const run = romRun;
  const { file, source } = chosen;
  $('apply').disabled = true;
  msg($('result'), 'Đang ghép…');
  try {
    const rom = new Uint8Array(await file.arrayBuffer());
    const out = applyPatch(romForSource(rom, source), pack.raw ? pack.patch : patchFor(pack, source), pack.raw ? pack.format : pack.manifest.patchFormat);
    if (!pack.raw) await checkOutput(pack.manifest, out);
    if (run !== romRun) return;
    const ext = extOf(file.name);
    const name = pack.raw ? `${file.name.replace(/\.[^.]*$/, '')} (Việt hóa)${ext ? '.' + ext : ''}` : pack.manifest.outputName;
    if (resultUrl) URL.revokeObjectURL(resultUrl);
    resultUrl = URL.createObjectURL(new Blob([out], { type: 'application/octet-stream' }));
    const a = el('a', 'Tải game đã Việt hóa', 'button');
    a.href = resultUrl;
    a.download = name;
    $('result').replaceChildren(el('div', `Ghép xong: ${name}. Tệp game gốc của bạn vẫn giữ nguyên.`, 'msg ok'), a);
  } catch (e) {
    if (run !== romRun) return;
    msg($('result'), e instanceof GhepError ? e.message : 'Ghép không được. Máy có thể không đủ bộ nhớ.', 'bad');
  } finally {
    if (run === romRun) $('apply').disabled = false;
  }
});
