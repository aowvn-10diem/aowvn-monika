// Trang một link: ?goi=<tên thư mục trong va/>. Android tải APK, máy tính ghép ngay trên trình duyệt.
// Mọi chữ hiển thị đi qua textContent, không dùng innerHTML.
import {
  openPackage, applyPatch, patchFor, checkOutput, hashRomFile, matchRom, romForSource, deviceKind, GhepError, MAX_ROM_BYTES,
} from './ghep-core.mjs';

const $ = (id) => document.getElementById(id);
const el = (tag, text, cls) => { const e = document.createElement(tag); e.textContent = text; if (cls) e.className = cls; return e; };
const msg = (target, text, cls = '') => target.replaceChildren(el('div', text, `msg ${cls}`));

const id = new URLSearchParams(location.search).get('goi') || '';
let pack = null;
let chosen = null;
let run = 0;
let resultUrl = null;

function show(view) {
  for (const v of ['android', 'ios', 'pc']) $(v).hidden = v !== view;
}

async function load() {
  if (!/^[a-z0-9-]{1,64}$/.test(id)) throw new GhepError('Đường dẫn thiếu tên bản Việt hóa. Hãy mở đúng đường dẫn được chia sẻ.');
  const base = `./va/${id}/`;
  const info = await fetch(`${base}goi.json`);
  if (!info.ok) throw new GhepError('Không tìm thấy bản Việt hóa này.');
  const goi = await info.json();
  const file = await fetch(base + goi.pack);
  if (!file.ok) throw new GhepError('Không tải được bản vá. Hãy tải lại trang.');
  pack = await openPackage(new Uint8Array(await file.arrayBuffer()));
  $('title').textContent = `${goi.title} Việt hóa`;
  document.title = `${goi.title} Việt hóa · AowVN Monika`;
  $('romName').textContent = `${goi.romName} (${goi.system}${goi.region ? `, bản ${goi.region}` : ''})`;
  $('pack').href = base + goi.pack;
  if (String(goi.apk).startsWith('https://')) $('apk').href = goi.apk;
  else $('apk').closest('section').hidden = true;
  if (String(goi.pc).startsWith('https://')) $('pcLink').href = goi.pc;
  else { $('pcApp').hidden = true; $('pcApp').nextElementSibling.hidden = true; }
  show(deviceKind(navigator.userAgent));
}

for (const link of document.querySelectorAll('[data-view]')) {
  link.addEventListener('click', (ev) => { ev.preventDefault(); show(link.dataset.view); });
}

function clearResult() {
  $('apply').disabled = true;
  $('result').replaceChildren();
  if (resultUrl) URL.revokeObjectURL(resultUrl);
  resultUrl = null;
}

$('rom').addEventListener('change', async (ev) => {
  const mine = ++run;
  chosen = null;
  clearResult();
  $('romInfo').replaceChildren();
  const file = ev.target.files[0];
  if (!file || !pack) return;
  if (file.size > MAX_ROM_BYTES) { msg($('romInfo'), 'Tệp này lớn hơn 256 MB nên không phải game cần tìm.', 'bad'); return; }
  msg($('romInfo'), 'Đang kiểm tệp game…');
  try {
    const rom = await hashRomFile(file);
    if (mine !== run) return;
    const source = pack.manifest.sources.find((s) => matchRom(s, rom));
    if (!source) {
      msg($('romInfo'), `Tệp game này không đúng bản (CRC32 của bạn là ${rom.crc32}). Hãy chọn đúng bản game ghi ở đầu trang, chưa nén.`, 'bad');
      return;
    }
    chosen = { file, source };
    msg($('romInfo'), `Đúng bản game: ${file.name}.`, 'ok');
    $('apply').disabled = false;
  } catch (e) {
    if (mine !== run) return;
    msg($('romInfo'), 'Không đọc được tệp game.', 'bad');
  }
});

$('apply').addEventListener('click', async () => {
  if (!chosen) return;
  const mine = run;
  const { file, source } = chosen;
  clearResult();
  msg($('result'), 'Đang ghép…');
  try {
    const rom = new Uint8Array(await file.arrayBuffer());
    const out = applyPatch(romForSource(rom, source), patchFor(pack, source), pack.manifest.patchFormat);
    await checkOutput(pack.manifest, out);
    if (mine !== run) return;
    resultUrl = URL.createObjectURL(new Blob([out], { type: 'application/octet-stream' }));
    const a = el('a', 'Tải game đã Việt hóa', 'button');
    a.href = resultUrl;
    a.download = pack.manifest.outputName;
    $('result').replaceChildren(el('div', 'Ghép xong. Tệp game gốc của bạn vẫn giữ nguyên.', 'msg ok'), a);
  } catch (e) {
    if (mine !== run) return;
    msg($('result'), e instanceof GhepError ? e.message : 'Ghép không được. Máy có thể không đủ bộ nhớ.', 'bad');
  } finally {
    if (mine === run) $('apply').disabled = false;
  }
});

load().catch((e) => msg($('status'), e instanceof GhepError ? e.message : 'Không mở được trang. Hãy tải lại.', 'bad'));
