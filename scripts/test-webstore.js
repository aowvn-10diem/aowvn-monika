// Kiểm app/src/main/assets/save/webstore.js trên Chromium thật: ghi dữ liệu kiểu game web, xuất, xóa sạch
// (như máy mới), nhập lại rồi so. Chạy: node scripts/test-webstore.js (cần gói `playwright`).
const fs = require('fs');
const path = require('path');
const assert = require('assert');
const { chromium } = require('playwright');

const ORIGIN = 'https://appassets.androidplatform.net';
const source = fs.readFileSync(path.join(__dirname, '../app/src/main/assets/save/webstore.js'), 'utf8');

async function open(browser) {
  const context = await browser.newContext();
  const page = await context.newPage();
  await page.route(ORIGIN + '/**', (route) => route.fulfill({ contentType: 'text/html', body: '<!doctype html><title>t</title>' }));
  await page.goto(ORIGIN + '/__monika/store.html');
  await page.addScriptTag({ content: source });
  return page;
}

async function seed() {
  localStorage.setItem('RPG File1', 'N4Ig' + 'x'.repeat(100000));
  localStorage.setItem('tiếng Việt', 'đã lưu ✓');
  const db = await new Promise((resolve) => {
    const req = indexedDB.open('/home/web_user/saves', 21);
    req.onupgradeneeded = () => {
      const files = req.result.createObjectStore('FILE_DATA');
      files.createIndex('timestamp', 'timestamp', { unique: false });
      req.result.createObjectStore('empty', { keyPath: 'id', autoIncrement: true });
      req.result.createObjectStore('rows', { keyPath: ['a', 'b'] });
    };
    req.onsuccess = () => resolve(req.result);
  });
  await new Promise((resolve) => {
    const tx = db.transaction(['FILE_DATA', 'rows'], 'readwrite');
    tx.objectStore('FILE_DATA').put({ timestamp: new Date(1700000000000), mode: 33206, contents: new Uint8Array([0, 1, 254, 255]) }, '/save/gamedata.dat');
    tx.objectStore('FILE_DATA').put('chuỗi nén của localforage', 'RPG Maker MZ.file1');
    tx.objectStore('rows').put({
      a: 1, b: 'x', $: 'khóa đô la', nothing: undefined, big: NaN, list: [1, [2, null]], map: new Map([['k', 1]]),
      set: new Set([3]), buffer: new Uint16Array([513, 2]).buffer, blob: new Blob(['abc'], { type: 'text/plain' }),
    });
    tx.oncomplete = resolve;
  });
  db.close();
}

async function read() {
  const db = await new Promise((resolve) => { const r = indexedDB.open('/home/web_user/saves'); r.onsuccess = () => resolve(r.result); });
  const all = (store, method) => new Promise((resolve) => { const r = db.transaction(store).objectStore(store)[method](); r.onsuccess = () => resolve(r.result); });
  const row = (await all('rows', 'getAll'))[0];
  const file = (await all('FILE_DATA', 'getAll'))[0];
  const index = db.transaction('FILE_DATA').objectStore('FILE_DATA').index('timestamp');
  const out = {
    version: db.version,
    stores: Array.from(db.objectStoreNames),
    index: [index.name, index.keyPath, index.unique],
    empty: (await all('empty', 'getAll')).length,
    keys: await all('FILE_DATA', 'getAllKeys'),
    file: [file.timestamp.getTime(), file.mode, Array.from(file.contents), file.contents.constructor.name],
    mz: (await all('FILE_DATA', 'getAll'))[1],
    row: [row.a, row.b, row.$, 'nothing' in row, Number.isNaN(row.big), row.list, Array.from(row.map), Array.from(row.set),
      Array.from(new Uint16Array(row.buffer)), await row.blob.text(), row.blob.type],
    local: Object.fromEntries(Object.entries(localStorage)),
  };
  db.close();
  return out;
}

const dumpLines = async () => { const lines = []; await monikaStore.dump((r) => lines.push(JSON.stringify(r))); return lines; };
const restoreLines = async (lines) => { let i = 0; return monikaStore.restore(() => (i < lines.length ? lines[i++] : null)); };

(async () => {
  const browser = await chromium.launch();
  try {
    const old = await open(browser);
    await old.evaluate(seed);
    const before = await old.evaluate(read);
    const lines = await old.evaluate(dumpLines);

    const fresh = await open(browser); // context mới = máy mới cài
    await fresh.evaluate(restoreLines, lines);
    assert.deepStrictEqual(await fresh.evaluate(read), before);

    // Máy đã có dữ liệu: ghi đè mục trùng khóa, giữ mục khác.
    await old.evaluate(() => { localStorage.setItem('RPG File1', 'mới hơn'); localStorage.setItem('riêng', 'giữ'); });
    await old.evaluate(restoreLines, lines);
    const merged = await old.evaluate(read);
    assert.strictEqual(merged.local['RPG File1'], before.local['RPG File1']);
    assert.strictEqual(merged.local['riêng'], 'giữ');
    assert.deepStrictEqual(merged.keys, before.keys);

    // Kiểu không lưu được phải báo lỗi, không được lặng lẽ mất.
    await assert.rejects(old.evaluate(() => monikaStore.encode(() => 1)));
    // Đường app dùng: run() nói chuyện qua cầu nối MonikaSave (WebViewSaveStore).
    const bridged = await open(browser);
    const viaBridge = await bridged.evaluate(async (input) => {
      let i = 0;
      const out = [];
      window.MonikaSave = { next: () => (i < input.length ? input[i++] : null), line: (t) => { out.push(t); return true; }, done: () => out.push('done'), fail: (m) => out.push('fail ' + m) };
      await monikaStore.run('restore');
      await monikaStore.run('dump');
      return out;
    }, lines);
    assert.strictEqual(viaBridge[0], 'done');
    assert.strictEqual(viaBridge[viaBridge.length - 1], 'done');
    assert.strictEqual(viaBridge.length, lines.length + 2);

    console.log('webstore: ĐẠT (%d bản ghi)', lines.length);
  } finally {
    await browser.close();
  }
})().catch((error) => { console.error(error); process.exit(1); });
