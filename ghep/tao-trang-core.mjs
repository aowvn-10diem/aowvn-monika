// Lõi trang tạo trang ghép: ROM chỉ được đọc trên máy; thứ gửi đi là gói .monikapatch và tệp bản vá.
import {
  buildPackage, detectFormat, hashRomFile, extOf, guessRegion, slug, GhepError, MAX_ROM_BYTES,
} from './ghep-core.mjs';
import { createBps } from './tao-bps.mjs';

export const REPO = 'aowvn-10diem/aowvn-monika';
export const WORKFLOW = 'tao-trang-ghep.yml';
export const MAX_SEND = 40 * 1024 * 1024;
const API = `https://api.github.com/repos/${REPO}`;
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
  if (original.size > MAX_ROM_BYTES || second.size > MAX_ROM_BYTES) fail('Tệp lớn hơn 256 MB, trang ghép chưa hỗ trợ.');
  const archive = /^(zip|rar|7z|gz)$/;
  if (archive.test(extOf(original.name)) || (!isPatch && archive.test(extOf(second.name)))) fail('Tệp đang nén. Hãy giải nén rồi chọn đúng tệp game bên trong.');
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
  if (patch.length > MAX_SEND) fail('Bản vá lớn hơn 40 MB, trang chưa gửi được.');
  return { patch, rom, romBytes, fromRom: !isPatch };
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
    } catch { fail('Không kết nối được GitHub. Hãy kiểm mạng rồi thử lại.'); }
    if (res.status === 401) fail('Khóa GitHub sai hoặc đã hết hạn. Hãy tạo khóa mới.');
    if (res.status === 403 || res.status === 404) fail('Khóa GitHub chưa đủ quyền. Khóa cần kho aowvn-monika với quyền Contents và Actions (Read and write).');
    if (!res.ok) fail(`GitHub báo lỗi ${res.status}. Hãy thử lại sau ít phút.`);
    return res.status === 204 ? null : res.json().catch(() => null);
  };
}

/**
 * Gửi gói lên nhánh tạm rồi gọi lượt dựng. Trả { name, commit }.
 * Bản vá và gói nằm chung một commit không có cha, trên nhánh goi/<commit>; lượt dựng xong thì xóa nhánh.
 */
export async function send(api, prepared, meta, onProgress = () => {}) {
  const name = pageName(meta.game);
  if (!name) fail('Tên game cần có chữ Latin để đặt tên trang.');
  const folder = `ghep/va/${name}`;
  // Dựng thử trước khi gửi: sai ROM hay bản vá thì dừng tại đây, chưa có gì lên mạng.
  onProgress('Đang ghép thử…');
  const made = await buildPackage({ ...prepared, ...meta });
  const [source] = made.manifest.sources;
  if (source.headerless) fail('Bản vá này làm cho ROM đã bỏ phần đầu (header). Hãy chọn ROM gốc không có header.');
  if (made.zip.length > MAX_SEND + 65536) fail('Gói lớn hơn 40 MB, trang chưa gửi được.');

  onProgress('Đang gửi bản vá…');
  const blob = async (bytes) => (await api('POST', '/git/blobs', { content: toBase64(bytes), encoding: 'base64' })).sha;
  const file = (path, sha) => ({ path: `${folder}/${path}`, mode: '100644', type: 'blob', sha });
  const patchFile = made.manifest.patchFile;
  const tree = await api('POST', '/git/trees', { tree: [file(patchFile, await blob(prepared.patch)), file('ban-va.monikapatch', await blob(made.zip))] });
  const { sha: commit } = await api('POST', '/git/commits', { message: `Gói tạm cho trang ghép ${name}`, tree: tree.sha, parents: [] });
  await api('POST', '/git/refs', { ref: `refs/heads/goi/${commit}`, sha: commit });

  onProgress('Đang gọi lượt dựng…');
  const patchUrl = `https://raw.githubusercontent.com/${REPO}/${commit}/${folder}/${patchFile}`;
  const { id, game: title, system, version, patchSha256 } = made.manifest;
  const entry = {
    id, title, system, version, patchSha256, patchUrl, romCrc32: source.crc32, romSha1: source.sha1 || '', romSize: source.size,
    ...(meta.region ? { romRegion: meta.region } : {}),
  };
  const goi = JSON.stringify({ formatVersion: 1, patches: [entry] });
  await api('POST', `/actions/workflows/${WORKFLOW}/dispatches`, {
    ref: 'main', inputs: { goi, thu_muc: name, commit, ghi_de: String(Boolean(meta.replace)) },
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
