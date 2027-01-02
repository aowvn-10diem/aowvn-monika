// Lõi trang tạo trang ghép: ROM chỉ được đọc trên máy; thứ gửi đi là gói .monikapatch và tệp bản vá.
import {
  buildPackage, detectFormat, hashRomFile, extOf, guessRegion, slug, GhepError, MAX_ROM_BYTES, MAX_PATCH_BYTES, MAX_PLAIN_PATCH, LARGE_FORMAT,
} from './ghep-core.mjs';
import { createBps } from './tao-bps.mjs';
import { createXdelta } from './tao-xdelta.mjs';

export const REPO = 'aowvn-10diem/aowvn-monika';
export const WORKFLOW = 'tao-trang-ghep.yml';
/** Game to nhất trang nhận. Game chỉ được đọc trên máy, từng khúc một. */
export const MAX_GAME = 20 * 1024 * 1024 * 1024;
/** Gói gửi lên GitHub theo từng phần cỡ này, lượt dựng ghép lại. */
export const PART = 24 * 1024 * 1024;
const API = `https://api.github.com/repos/${REPO}`;
const PACK = 'ban-va.monikapatch';
const fail = (m) => { throw new GhepError(m); };
const bytesOf = async (file) => new Uint8Array(await file.arrayBuffer());

/** Tên trang trong đường dẫn, '' nếu tên game không có chữ Latin nào. */
export function pageName(game) {
  const name = slug(game).slice(0, 64).replace(/-+$/, '');
  return name === 'game' && !/game/i.test(game) ? '' : name;
}

/** "Tên Game (USA) (Rev 1).nds" → "Tên Game". */
export const gameName = (file) => file.replace(/\.[^.]+$/, '').replace(/\s*[([][^)\]]*[)\]]/g, '').replace(/_/g, ' ').trim();

export function guess(file, systems) {
  const system = systems.find((s) => s.extensions.some((e) => e.toLowerCase() === extOf(file.name)));
  return { game: gameName(file.name), region: guessRegion(file.name), system: system?.id || '' };
}

/**
 * original: game gốc; second: bản vá HOẶC game đã Việt hóa (tự nhận ra).
 * Trả { patch, rom, romBytes, fromRom } để dựng gói.
 */
export async function preparePatch({ original, second }, onProgress = () => {}) {
  if (!second) fail('Hãy chọn bản vá hoặc game đã Việt hóa.');
  const head = new Uint8Array(await second.slice(0, 16).arrayBuffer());
  const isPatch = detectFormat(head) !== null;
  if (!original) {
    fail(isPatch ? 'Hãy chọn thêm game gốc để trang lấy mã kiểm tra.'
      : 'Cần thêm game gốc. Trang so hai bản để tách ra bản vá, vì trang cho người chơi không được chứa cả game.');
  }
  if (original.size > MAX_GAME || second.size > MAX_GAME * 1.2) fail('Game lớn hơn 20 GB, trang chưa nhận.'); // bản Việt hóa thường to hơn bản gốc một chút
  if (isPatch && second.size > MAX_PATCH_BYTES) fail('Bản vá lớn hơn 256 MB, app Monika không nhận.');
  const archive = /^(zip|rar|7z|gz)$/;
  if (archive.test(extOf(original.name)) || (!isPatch && archive.test(extOf(second.name)))) fail('Tệp đang nén. Hãy giải nén rồi chọn đúng tệp game bên trong.');
  if (original.size > MAX_ROM_BYTES || (!isPatch && second.size > MAX_ROM_BYTES)) return prepareLarge(original, second, isPatch && detectFormat(head), onProgress);
  onProgress('Đang đọc game gốc…');
  const rom = await hashRomFile(original);
  const romBytes = await bytesOf(original);
  let patch = await bytesOf(second);
  if (!isPatch) {
    const translated = patch;
    if (translated.length === romBytes.length && translated.every((b, i) => b === romBytes[i])) fail('Hai tệp giống hệt nhau. Hãy chọn lại game gốc hoặc game đã Việt hóa.');
    patch = await createBps(romBytes, translated, (p) => onProgress(`Đang tách bản vá… ${Math.round(p * 100)}%`));
    if (patch.length > translated.length / 2) fail('Hai tệp khác nhau quá nhiều nên có vẻ không cùng một bản game. Hãy chọn đúng game gốc đã dùng để dịch.');
  }
  return { patch, rom, romBytes, fromRom: !isPatch };
}

const TOO_DIFFERENT = 'Hai tệp khác nhau quá nhiều: hoặc không cùng một bản game, hoặc phần Việt hóa nặng hơn 256 MB. Hãy chọn đúng game gốc đã dùng để dịch.';

/** Game lớn: không nạp cả tệp vào bộ nhớ. Hai bản game thì tách ra xdelta, loại mà app ghép được ở mọi cỡ game. */
async function prepareLarge(original, second, format, onProgress) {
  const percent = (text) => (p) => onProgress(`${text} ${Math.floor(p * 100)}%`);
  if (format) {
    if (/^(IPS|BPS|UPS)$/.test(format)) fail(LARGE_FORMAT(format));
    const rom = await hashRomFile(original, (p) => onProgress(`Đang đọc game gốc… ${p}%`));
    return { patch: await bytesOf(second), rom, romBytes: null, romFile: original, fromRom: false, onProgress: percent('Đang ghép thử…') };
  }
  const limit = Math.min(MAX_PATCH_BYTES, Math.max(MAX_PLAIN_PATCH, Math.floor(original.size / 2)));
  const { patch, crc32, changed } = await createXdelta(original, second, percent('Đang tách bản vá…'), { maxPatch: limit, tooBig: TOO_DIFFERENT });
  if (!changed) fail('Hai tệp giống hệt nhau. Hãy chọn lại game gốc hoặc game đã Việt hóa.');
  const rom = { name: original.name, size: original.size, crc32: crc32.toString(16).padStart(8, '0'), sha1: null, headerless: null };
  return { patch, rom, romBytes: null, romFile: original, fromRom: true, onProgress: percent('Đang ghép thử…') };
}

export function toBase64(bytes) {
  let text = '';
  for (let i = 0; i < bytes.length; i += 0x8000) text += String.fromCharCode(...bytes.subarray(i, i + 0x8000));
  return btoa(text);
}

/** Gọi GitHub bằng khóa của chủ dự án. Lỗi trả về câu chữ dễ hiểu, không kèm khóa. */
export function github(token, fetcher = fetch) {
  return async (method, path, body) => {
    let res;
    try {
      res = await fetcher(API + path, {
        method,
        cache: 'no-store',
        headers: { Accept: 'application/vnd.github+json', Authorization: `Bearer ${token}`, 'X-GitHub-Api-Version': '2022-11-28' },
        ...(body ? { body: JSON.stringify(body) } : {}),
      });
    } catch { failRetry('Không kết nối được GitHub. Hãy kiểm mạng rồi thử lại.'); }
    if (res.status === 401) fail('Khóa GitHub sai hoặc đã hết hạn. Hãy tạo khóa mới.');
    if (res.status === 403 || res.status === 404) fail('Khóa GitHub chưa đủ quyền. Khóa cần kho aowvn-monika với quyền Contents và Actions (Read and write).');
    if (res.status >= 500) failRetry(`GitHub báo lỗi ${res.status}. Hãy thử lại sau ít phút.`);
    if (!res.ok) fail(`GitHub báo lỗi ${res.status}. Hãy thử lại sau ít phút.`);
    return res.status === 204 ? null : res.json().catch(() => null);
  };
}

/** Gửi lại khi mạng chập chờn: gói lớn gồm nhiều phần, rớt một phần không phải làm lại từ đầu. */
async function again(action, pause = 3000) {
  for (let tries = 1; ; tries++) {
    try { return await action(); } catch (e) {
      if (tries >= 4 || !e.retry) throw e;
      await new Promise((r) => setTimeout(r, pause * tries));
    }
  }
}
const failRetry = (m) => { throw Object.assign(new GhepError(m), { retry: true }); };

/**
 * Gửi gói lên nhánh tạm rồi gọi lượt dựng. Trả { name, commit }.
 * Gói (bản vá nằm trong đó) là một commit không có cha, trên nhánh goi/<commit>; lượt dựng xong thì xóa nhánh.
 */
export async function send(api, prepared, meta, onProgress = () => {}, partSize = PART) {
  const name = pageName(meta.game);
  if (!name) fail('Tên game cần có chữ Latin để đặt tên trang.');
  const folder = `ghep/va/${name}`;
  // Dựng thử trước khi gửi: sai ROM hay bản vá thì dừng tại đây, chưa có gì lên mạng.
  onProgress('Đang ghép thử…');
  const made = await buildPackage({ ...prepared, ...meta });
  const [source] = made.manifest.sources;
  if (source.headerless) fail('Bản vá này làm cho ROM đã bỏ phần đầu (header). Hãy chọn ROM gốc không có header.');

  // Một phần thì giữ tên gói; nhiều phần thì thêm .001, .002… để lượt dựng nối lại theo thứ tự.
  const parts = Math.ceil(made.zip.length / partSize);
  const files = [];
  for (let i = 0; i < parts; i++) {
    onProgress(`Đang gửi bản vá…${parts > 1 ? ` ${Math.round((i / parts) * 100)}%` : ''}`);
    const body = { content: toBase64(made.zip.subarray(i * partSize, (i + 1) * partSize)), encoding: 'base64' };
    const { sha } = await again(() => api('POST', '/git/blobs', body));
    files.push({ path: `${folder}/${PACK}${parts > 1 ? `.${String(i + 1).padStart(3, '0')}` : ''}`, mode: '100644', type: 'blob', sha });
  }
  const tree = await api('POST', '/git/trees', { tree: files });
  const { sha: commit } = await api('POST', '/git/commits', { message: `Gói tạm cho trang ghép ${name}`, tree: tree.sha, parents: [] });
  await api('POST', '/git/refs', { ref: `refs/heads/goi/${commit}`, sha: commit });

  onProgress('Đang gọi lượt dựng…');
  const patchUrl = `https://raw.githubusercontent.com/${REPO}/${commit}/${folder}/${PACK}`;
  const { id, game: title, system, version, patchSha256 } = made.manifest;
  const entry = {
    id, title, system, version, patchSha256, patchUrl, romCrc32: source.crc32, romSha1: source.sha1 || '', romSize: source.size,
    ...(meta.region ? { romRegion: meta.region } : {}),
  };
  const goi = JSON.stringify({ formatVersion: 1, patches: [entry] });
  await api('POST', `/actions/workflows/${WORKFLOW}/dispatches`, {
    ref: 'main', inputs: { goi, thu_muc: name, commit, so_phan: String(parts), ghi_de: String(Boolean(meta.replace)) },
  });
  return { name, commit, warnings: made.warnings };
}

/** "Trang ghép: ten-game (commit)" → { name, commit }. */
export function parseTitle(title) {
  const found = /^Trang ghép: ([a-z0-9-]{1,64}) \(([0-9a-f]{40})\)$/.exec(title || '');
  return found ? { name: found[1], commit: found[2] } : null;
}

export async function recentRuns(api) {
  const data = await api('GET', `/actions/workflows/${WORKFLOW}/runs?per_page=10`);
  return data.workflow_runs.map((r) => ({ ...parseTitle(r.display_title), id: r.id, status: r.status, conclusion: r.conclusion, url: r.html_url, at: r.created_at }))
    .filter((r) => r.name);
}

export const STEPS = [
  ['Kiểm gói', /^Kiểm gói/],
  ['Dựng app Android', /\/ (va|pack)$/],
  ['Dựng bản Windows', /\/ pc$/],
  ['Đẩy Pixeldrain và đăng trang', /^Đẩy Pixeldrain/],
];

/** Trạng thái từng bước: 'xong' | 'dang' | 'loi' | 'cho'. */
export function stepStates(jobs) {
  return STEPS.map(([label, match]) => {
    const mine = jobs.filter((j) => match.test(j.name));
    let state = 'cho';
    if (mine.some((j) => j.status === 'completed' && !['success', 'skipped'].includes(j.conclusion))) state = 'loi';
    else if (mine.some((j) => j.status === 'in_progress')) state = 'dang';
    else if (label === 'Dựng app Android' ? mine.some((j) => / pack$/.test(j.name) && j.conclusion === 'success') : mine.some((j) => j.conclusion === 'success')) state = 'xong';
    else if (mine.some((j) => j.conclusion === 'success')) state = 'dang';
    return { label, state };
  });
}
