// Giao diện trang ghép bản Việt hóa. Mọi chữ hiển thị đi qua textContent, không dùng innerHTML.
import {
  openPackage, applyPatch, hashRomFile, matchRom, GhepError, WEB_APPLY_FORMATS,
} from './ghep-core.mjs';

const $ = (id) => document.getElementById(id);
const el = (tag, text, cls) => { const e = document.createElement(tag); e.textContent = text; if (cls) e.className = cls; return e; };

let pack = null;   // { manifest, patch } hoặc { raw: true, name, bytes }
let rom = null;    // kết quả hashRomFile
let romMatched = null;

function showMsg(target, text, cls = 'msg') {
  target.replaceChildren(el('div', text, cls));
}

function showPackInfo(p) {
  const box = $('packInfo');
  box.replaceChildren();
  if (p.raw) {
    box.append(el('div', `Tệp bản vá rời: ${p.name}. Không có manifest nên không biết ROM đúng hash. Trang sẽ thử ghép và kiểm bằng CRC trong bản vá.`, 'msg'));
    return;
  }
  const m = p.manifest;
  const dl = document.createElement('dl');
  const row = (k, v) => { dl.append(el('dt', k), el('dd', v)); };
  row('Game', m.game);
  row('Hệ máy', m.system);
  row('Phiên bản', m.version);
  row('Định dạng', m.patchFormat);
  const src = m.sources[0];
  row('ROM cần có', src.nameHint || '(không ghi tên)');
  if (src.crc32) row('CRC32 cần khớp', src.crc32);
  if (src.sha1) row('SHA-1 cần khớp', src.sha1);
  if (src.size) row('Kích thước', `${src.size} byte`);
  box.append(dl);
  if (!WEB_APPLY_FORMATS.has(m.patchFormat)) {
    box.append(el('div', `Trình duyệt chưa ghép được ${m.patchFormat}. Hãy mở gói này bằng Monika trên Android hoặc PC.`, 'msg bad'));
  }
}

$('pack').addEventListener('change', async (ev) => {
  pack = null; rom = null; romMatched = null;
  $('rom').value = ''; $('rom').disabled = true; $('romInfo').replaceChildren(); $('apply').disabled = true; $('result').replaceChildren();
  const file = ev.target.files[0];
  if (!file) { $('packInfo').replaceChildren(); return; }
  try {
    if (/\.monikapatch$/i.test(file.name)) {
      pack = await openPackage(new Uint8Array(await file.arrayBuffer()));
    } else {
      pack = { raw: true, name: file.name, bytes: new Uint8Array(await file.arrayBuffer()) };
    }
    showPackInfo(pack);
    $('rom').disabled = false;
  } catch (e) {
    $('packInfo').replaceChildren();
    showMsg($('packInfo'), e instanceof GhepError ? e.message : 'Không mở được gói. Có thể tệp bị hỏng.', 'msg bad');
  }
});

$('rom').addEventListener('change', async (ev) => {
  rom = null; romMatched = null; $('apply').disabled = true; $('result').replaceChildren();
  const file = ev.target.files[0];
  if (!file || !pack) return;
  const system = pack.raw ? 'snes' : pack.manifest.system;
  showMsg($('romInfo'), 'Đang băm tệp ROM… (tệp lớn có thể mất vài chục giây)', 'msg');
  try {
    rom = await hashRomFile(file, system);
    const box = $('romInfo');
    box.replaceChildren();
    if (pack.raw) {
      romMatched = true;
      showMsg(box, `Đã đọc ROM ${file.name}. Bấm ghép để thử.`, 'msg ok');
    } else {
      const ok = pack.manifest.sources.some((s) => matchRom(s, rom));
      romMatched = ok;
      if (ok) {
        showMsg(box, `ROM khớp: ${file.name}.`, 'msg ok');
      } else {
        const want = pack.manifest.sources.map((s) => `${s.nameHint || '(không tên)'} · CRC32 ${s.crc32 || '-'}`).join('; ');
        showMsg(box, `ROM này không khớp. Tệp của bạn có CRC32 ${rom.crc32}${rom.sha1 ? ', SHA-1 ' + rom.sha1 : ''}. Cần: ${want}. Hãy tìm đúng bản ROM rồi chọn lại.`, 'msg bad');
      }
    }
    $('apply').disabled = !romMatched || (!pack.raw && !WEB_APPLY_FORMATS.has(pack.manifest.patchFormat));
  } catch (e) {
    showMsg($('romInfo'), e instanceof GhepError ? e.message : 'Không đọc được tệp ROM.', 'msg bad');
  }
});

$('apply').addEventListener('click', async () => {
  $('apply').disabled = true;
  showMsg($('result'), 'Đang ghép…', 'msg');
  try {
    const romBytes = new Uint8Array(await $('rom').files[0].arrayBuffer());
    const patchBytes = pack.raw ? pack.bytes : pack.patch;
    const format = pack.raw ? null : pack.manifest.patchFormat;
    const out = applyPatch(romBytes, patchBytes, format);
    const name = pack.raw ? `${rom.name.replace(/\.[^.]+$/, '')} (Việt hóa)` : pack.manifest.outputName;
    const url = URL.createObjectURL(new Blob([out], { type: 'application/octet-stream' }));
    const a = document.createElement('a');
    a.href = url;
    a.download = name;
    a.textContent = `Tải ${name}`;
    $('result').replaceChildren(el('div', 'Ghép xong. Tệp ROM gốc của bạn vẫn giữ nguyên.', 'msg ok'), a);
  } catch (e) {
    showMsg($('result'), e instanceof GhepError ? e.message : 'Ghép thất bại.', 'msg bad');
  } finally {
    $('apply').disabled = false;
  }
});
