/*
 * Aow Monika: đọc và ghi lại toàn bộ localStorage + IndexedDB của nguồn (origin) chạy game web, để "Xuất save"
 * mang được save game HTML5/Flash. Mỗi dòng là một bản ghi JSON. Kiểm bằng scripts/test-webstore.js.
 */
var monikaStore = (function () {
  'use strict';

  function toBase64(bytes) {
    var parts = [];
    for (var i = 0; i < bytes.length; i += 32768) {
      parts.push(String.fromCharCode.apply(null, bytes.subarray(i, i + 32768)));
    }
    return btoa(parts.join(''));
  }

  function fromBase64(text) {
    var raw = atob(text);
    var bytes = new Uint8Array(raw.length);
    for (var i = 0; i < raw.length; i++) bytes[i] = raw.charCodeAt(i);
    return bytes;
  }

  // Object luôn bọc trong {$:'obj'} để khóa "$" của game không bị hiểu nhầm. Kiểu lạ → ném, không lưu thiếu âm thầm.
  async function encode(value, path) {
    if (value === null || typeof value === 'boolean' || typeof value === 'string') return value;
    if (typeof value === 'number') {
      return Number.isFinite(value) && !Object.is(value, -0) ? value : { $: 'num', v: Object.is(value, -0) ? '-0' : String(value) };
    }
    if (value === undefined) return { $: 'u' };
    if (value instanceof Date) return { $: 'date', v: value.getTime() };
    if (value instanceof ArrayBuffer) return { $: 'buf', v: toBase64(new Uint8Array(value)) };
    if (ArrayBuffer.isView(value)) {
      return { $: 'view', c: value.constructor.name, v: toBase64(new Uint8Array(value.buffer, value.byteOffset, value.byteLength)) };
    }
    if (value instanceof Blob) return { $: 'blob', type: value.type, v: toBase64(new Uint8Array(await value.arrayBuffer())) };
    if (value instanceof RegExp) return { $: 're', s: value.source, f: value.flags };
    if (typeof value !== 'object') throw new Error('kiểu dữ liệu không lưu được: ' + typeof value);
    path = path || new Set();
    if (path.has(value)) throw new Error('dữ liệu tự tham chiếu');
    path.add(value);
    var out;
    if (Array.isArray(value)) {
      out = [];
      for (var i = 0; i < value.length; i++) out.push(await encode(value[i], path));
    } else if (value instanceof Map || value instanceof Set) {
      var items = [];
      for (var item of value) items.push(await encode(item, path));
      out = { $: value instanceof Map ? 'map' : 'set', v: items };
    } else {
      var proto = Object.getPrototypeOf(value);
      if (proto !== Object.prototype && proto !== null) throw new Error('kiểu dữ liệu không lưu được: ' + Object.prototype.toString.call(value));
      var fields = [];
      for (var key of Object.keys(value)) fields.push([key, await encode(value[key], path)]);
      out = { $: 'obj', v: fields };
    }
    path.delete(value);
    return out;
  }

  function decode(value) {
    if (value === null || typeof value !== 'object') return value;
    if (Array.isArray(value)) return value.map(decode);
    switch (value.$) {
      case 'num': return Number(value.v);
      case 'u': return undefined;
      case 'date': return new Date(value.v);
      case 'buf': return fromBase64(value.v).buffer;
      case 'view': {
        var buffer = fromBase64(value.v).buffer;
        var type = self[value.c];
        return value.c === 'DataView' ? new DataView(buffer) : new type(buffer);
      }
      case 'blob': return new Blob([fromBase64(value.v)], { type: value.type });
      case 're': return new RegExp(value.s, value.f);
      case 'map': return new Map(value.v.map(decode));
      case 'set': return new Set(value.v.map(decode));
      case 'obj': {
        var out = {};
        value.v.forEach(function (field) {
          Object.defineProperty(out, field[0], { value: decode(field[1]), enumerable: true, writable: true, configurable: true });
        });
        return out;
      }
      default: throw new Error('bản ghi không đọc được');
    }
  }

  function request(req) {
    return new Promise(function (resolve, reject) {
      req.onsuccess = function () { resolve(req.result); };
      req.onerror = function () { reject(req.error); };
    });
  }

  function open(name, version, upgrade) {
    return new Promise(function (resolve, reject) {
      var req = version ? indexedDB.open(name, version) : indexedDB.open(name);
      if (upgrade) req.onupgradeneeded = function () { upgrade(req.result); };
      req.onsuccess = function () { resolve(req.result); };
      req.onerror = function () { reject(req.error); };
      req.onblocked = function () { reject(new Error('cơ sở dữ liệu đang được dùng')); };
    });
  }

  async function databases() {
    if (!indexedDB.databases) throw new Error('WebView quá cũ để liệt kê dữ liệu game web');
    return indexedDB.databases();
  }

  async function dump(emit) {
    for (var i = 0; i < localStorage.length; i++) {
      var key = localStorage.key(i);
      emit({ t: 'ls', k: key, v: localStorage.getItem(key) });
    }
    for (var info of await databases()) {
      var db = await open(info.name);
      try {
        var stores = Array.from(db.objectStoreNames);
        emit({ t: 'db', n: db.name, v: db.version });
        // Khai báo mọi kho trước mọi bản ghi: lúc nhập phải tạo đủ kho ngay lần mở đầu.
        for (var name of stores) {
          var store = db.transaction(name, 'readonly').objectStore(name);
          emit({
            t: 'store', n: db.name, s: name, kp: store.keyPath, ai: store.autoIncrement,
            idx: Array.from(store.indexNames).map(function (index) {
              var x = store.index(index);
              return { n: x.name, kp: x.keyPath, u: x.unique, m: x.multiEntry };
            })
          });
        }
        for (var s of stores) {
          var keys = await request(db.transaction(s, 'readonly').objectStore(s).getAllKeys());
          for (var k of keys) {
            var value = await request(db.transaction(s, 'readonly').objectStore(s).get(k));
            emit({ t: 'rec', n: db.name, s: s, k: await encode(k), v: await encode(value) });
          }
        }
      } finally {
        db.close();
      }
    }
  }

  function create(db, spec) {
    var store = db.createObjectStore(spec.s, { keyPath: spec.kp, autoIncrement: spec.ai });
    spec.idx.forEach(function (x) { store.createIndex(x.n, x.kp, { unique: x.u, multiEntry: x.m }); });
  }

  async function ensure(name, version, specs) {
    var exists = (await databases()).some(function (d) { return d.name === name; });
    if (!exists) return open(name, version, function (db) { specs.forEach(function (spec) { create(db, spec); }); });
    var db = await open(name);
    var missing = specs.filter(function (spec) { return !db.objectStoreNames.contains(spec.s); });
    if (!missing.length) return db;
    var current = db.version;
    db.close();
    // Tự nâng quá phiên bản game đang dùng sẽ làm game không mở được dữ liệu nữa → thà báo lỗi.
    if (version <= current) throw new Error('dữ liệu hiện có khác cấu trúc với tệp nhập');
    return open(name, version, function (upgraded) { missing.forEach(function (spec) { create(upgraded, spec); }); });
  }

  function put(db, record) {
    return new Promise(function (resolve, reject) {
      var tx = db.transaction(record.s, 'readwrite');
      var store = tx.objectStore(record.s);
      if (store.keyPath === null) store.put(decode(record.v), decode(record.k));
      else store.put(decode(record.v));
      tx.oncomplete = function () { resolve(); };
      tx.onerror = function () { reject(tx.error); };
      tx.onabort = function () { reject(tx.error || new Error('ghi dữ liệu bị hủy')); };
    });
  }

  /** `next()` trả dòng kế tiếp hoặc null. Chỉ ghi đè mục trùng khóa, không xóa mục khác. */
  async function restore(next) {
    var specs = new Map();
    var opened = new Map();
    var count = 0;
    async function database(name) {
      if (!opened.has(name)) opened.set(name, await ensure(name, specs.get(name).version, specs.get(name).stores));
      return opened.get(name);
    }
    try {
      for (var line = next(); line !== null && line !== undefined && line !== ''; line = next()) {
        var record = JSON.parse(line);
        if (record.t === 'ls') localStorage.setItem(record.k, record.v);
        else if (record.t === 'db') specs.set(record.n, { version: record.v, stores: [] });
        else if (record.t === 'store') specs.get(record.n).stores.push(record);
        else if (record.t === 'rec') await put(await database(record.n), record);
        else throw new Error('bản ghi không đọc được');
        count++;
      }
      // Kho rỗng vẫn phải được tạo lại.
      for (var name of specs.keys()) await database(name);
    } finally {
      opened.forEach(function (db) { db.close(); });
    }
    return count;
  }

  /** Chạy trong WebView của app: nói chuyện với Kotlin qua `MonikaSave`. */
  async function run(mode) {
    try {
      if (mode === 'dump') {
        await dump(function (record) {
          if (!MonikaSave.line(JSON.stringify(record))) throw new Error('dữ liệu game web quá lớn hoặc không ghi được');
        });
      } else {
        await restore(function () { return MonikaSave.next(); });
      }
      MonikaSave.done();
    } catch (error) {
      MonikaSave.fail(String(error && error.message || error));
    }
  }

  return { encode: encode, decode: decode, dump: dump, restore: restore, run: run };
})();
