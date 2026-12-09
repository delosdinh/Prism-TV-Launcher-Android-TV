/* Prism TV phone companion. Talks only to the TV that served this page, and seals every message with
   NaCl secretbox (TweetNaCl) under the key from the TV's QR code: the page is plain http on the home
   network, where browsers offer no WebCrypto, so the encryption is done here. */
'use strict';
(function () {
  const $ = (id) => document.getElementById(id);
  const enc = new TextEncoder();
  const dec = new TextDecoder();
  const PAD = 128;

  document.querySelectorAll('.spinner').forEach((s) => { for (let i = 0; i < 12; i++) s.appendChild(document.createElement('i')); });

  // ------------------------------------------------------------------------------------ helpers

  const sleep = (ms) => new Promise((r) => setTimeout(r, ms));
  function b64e(bytes) {
    let s = '';
    for (let i = 0; i < bytes.length; i++) s += String.fromCharCode(bytes[i]);
    return btoa(s).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '');
  }
  function b64d(str) {
    let s = str.replace(/-/g, '+').replace(/_/g, '/');
    while (s.length % 4) s += '=';
    const bin = atob(s);
    const out = new Uint8Array(bin.length);
    for (let i = 0; i < bin.length; i++) out[i] = bin.charCodeAt(i);
    return out;
  }
  const store = {
    get(k) { try { return localStorage.getItem(k); } catch (e) { return null; } },
    set(k, v) { try { localStorage.setItem(k, v); } catch (e) { /* private mode */ } },
    del(k) { try { localStorage.removeItem(k); } catch (e) { /* private mode */ } },
  };

  // ------------------------------------------------------------------------------------ this phone's key

  let me = null;      // { id, key }
  let pairKey = null; // the key from a freshly scanned QR code

  function readCredentials() {
    const h = new URLSearchParams(location.hash.slice(1));
    try {
      const p = h.get('p');
      if (p) { const k = b64d(p); if (k.length === 32) pairKey = k; }
      const s = h.get('s');
      if (s && s.indexOf('.') > 0) {
        const k = b64d(s.slice(s.indexOf('.') + 1));
        if (k.length === 32) me = { id: s.slice(0, s.indexOf('.')), key: k };
      }
    } catch (e) { /* a mangled link: fall back to what's saved */ }
    if (!me && !pairKey) {
      try {
        const o = JSON.parse(store.get('prism.phone') || 'null');
        if (o && o.id && o.key) me = { id: o.id, key: b64d(o.key) };
      } catch (e) { /* nothing saved */ }
    }
  }

  // Kept in the address too (only the fragment, which browsers never send): a Home Screen web app on
  // iOS has storage of its own, and it starts from this address.
  function remember() {
    store.set('prism.phone', JSON.stringify({ id: me.id, key: b64e(me.key) }));
    history.replaceState(null, '', location.pathname + '#s=' + me.id + '.' + b64e(me.key));
  }
  function forgetLocal() {
    me = null;
    store.del('prism.phone');
    history.replaceState(null, '', location.pathname);
  }

  let lastCounter = Number(store.get('prism.c') || 0);
  function counter() {
    let c = Date.now() * 1000 + Math.floor(Math.random() * 1000);
    if (c <= lastCounter) c = lastCounter + 1;
    lastCounter = c;
    store.set('prism.c', String(c));
    return c;
  }

  // ------------------------------------------------------------------------------------ the TV's API

  class ApiError extends Error {
    constructor(status, code) { super(code || 'HTTP ' + status); this.status = status; this.code = code; }
  }

  /** nonce ‖ secretbox(JSON header, padded to 128 bytes, \n payload) */
  function seal(obj, payload, key) {
    const bare = JSON.stringify(obj);
    const len = enc.encode(bare).length;
    obj._ = ' '.repeat(Math.ceil((len + 7) / PAD) * PAD - len - 7);
    const head = enc.encode(JSON.stringify(obj));
    const plain = new Uint8Array(head.length + 1 + (payload ? payload.length : 0));
    plain.set(head);
    plain[head.length] = 10;
    if (payload) plain.set(payload, head.length + 1);
    const nonce = nacl.randomBytes(24);
    const box = nacl.secretbox(plain, nonce, key);
    const body = new Uint8Array(24 + box.length);
    body.set(nonce);
    body.set(box, 24);
    return body;
  }

  function unseal(buf, key) {
    const b = new Uint8Array(buf);
    if (b.length < 40) return null;
    const plain = nacl.secretbox.open(b.subarray(24), b.subarray(0, 24), key);
    if (!plain) return null;
    let nl = plain.indexOf(10);
    if (nl < 0) nl = plain.length;
    return { json: JSON.parse(dec.decode(plain.subarray(0, nl))), payload: plain.subarray(Math.min(nl + 1, plain.length)) };
  }

  function post(phone, key, body, opts) {
    const o = opts || {};
    return new Promise((resolve, reject) => {
      const x = new XMLHttpRequest();
      x.open('POST', '/api');
      x.responseType = 'arraybuffer';
      x.timeout = o.timeout || 30000;
      x.setRequestHeader('X-Prism-Phone', phone);
      x.setRequestHeader('Content-Type', 'application/octet-stream');
      if (o.onProgress) x.upload.onprogress = (e) => { if (e.lengthComputable) o.onProgress(e.loaded / e.total); };
      x.onload = () => {
        if (x.status !== 200) {
          let code = null;
          try { code = JSON.parse(dec.decode(new Uint8Array(x.response))).error; } catch (e) { /* not JSON */ }
          reject(new ApiError(x.status, code));
          return;
        }
        const r = unseal(x.response, key);
        if (r) resolve(r); else reject(new ApiError(0, 'garbled'));
      };
      x.onerror = () => reject(new ApiError(0, 'network'));
      x.ontimeout = () => reject(new ApiError(0, 'timeout'));
      x.send(body);
    });
  }

  async function call(op, args, payload, opts) {
    if (!me) throw new ApiError(401, 'unpaired');
    for (let attempt = 0; ; attempt++) {
      const body = seal(Object.assign({}, args || {}, { c: counter(), op: op }), payload || null, me.key);
      try {
        return await post(me.id, me.key, body, opts);
      } catch (e) {
        if (e.status === 409 && attempt < 2) continue; // a counter clash with another tab: send it again
        if (e.status === 401) unpaired();
        throw e;
      }
    }
  }

  function deviceName() {
    const ua = navigator.userAgent;
    if (/iPad/.test(ua) || (/Macintosh/.test(ua) && navigator.maxTouchPoints > 1)) return 'iPad';
    if (/iPhone/.test(ua)) return 'iPhone';
    if (/Android/.test(ua)) {
      const m = ua.match(/Android [^;)]*;\s*([^;)]+?)(?:\s+Build|\))/);
      return m && m[1] && m[1] !== 'K' ? m[1].trim().slice(0, 40) : 'Android Phone';
    }
    return 'Phone';
  }

  // ------------------------------------------------------------------------------------ connection

  const S = { rev: -1, state: null, tv: 'Prism TV', online: false, everOnline: false, fieldId: null, resultId: null };
  let loopId = 0;

  async function pair() {
    welcome('connecting');
    const key = pairKey;
    try {
      const body = seal({ c: counter(), op: 'pair', name: deviceName() }, null, key);
      const r = await post('pair', key, body, { timeout: 15000 });
      me = { id: r.json.id, key: key };
      pairKey = null;
      remember();
      apply(r.json);
      online(true);
      start();
    } catch (e) {
      pairKey = null;
      history.replaceState(null, '', location.pathname);
      if (e.status === 401) welcome('pair', 'That code has already been used. On your TV, open Settings › Phone Companion for a new one.');
      else welcome('pair', 'Can’t reach your TV. Make sure your phone is on the same Wi‑Fi as the TV, then scan the code again.');
    }
  }

  function start() {
    const id = ++loopId;
    loop(id);
  }

  async function loop(id) {
    let wait = 0;
    while (id === loopId && me && !document.hidden) {
      try {
        const r = S.rev < 0 ? await call('hello') : await call('poll', { rev: S.rev }, null, { timeout: 35000 });
        if (id !== loopId) return;
        apply(r.json);
        online(true);
        wait = 0;
      } catch (e) {
        if (e.status === 401 || id !== loopId) return;
        online(false);
        wait = Math.min(wait ? wait * 2 : 1000, 4000);
        await sleep(wait);
      }
    }
  }

  document.addEventListener('visibilitychange', () => {
    if (!document.hidden && me) { S.rev = -1; start(); }
  });

  let offlineTimer = null;
  function online(on) {
    S.online = on;
    $('tv-dot').classList.toggle('on', on);
    clearTimeout(offlineTimer);
    if (on) {
      S.everOnline = true;
      $('banner').hidden = true;
      welcome(null);
    } else {
      // A moment's blip (Wi-Fi roaming) shouldn't flash anything.
      offlineTimer = setTimeout(() => {
        if (S.online) return;
        if (!S.everOnline) welcome('unreachable');
        else { $('banner-text').textContent = 'Looking for ' + S.tv + '…'; $('banner').hidden = false; }
      }, 1500);
    }
  }

  function unpaired() {
    loopId++;
    forgetLocal();
    welcome('pair', 'This phone isn’t connected to the TV any more. Scan the code on your TV to connect again.');
  }

  function welcome(mode, text) {
    const w = $('welcome');
    if (!mode) {
      if (!w.classList.contains('gone')) { w.classList.add('gone'); $('app').classList.remove('booting'); }
      return;
    }
    w.classList.remove('gone');
    $('welcome-connecting').hidden = mode !== 'connecting' && mode !== 'unreachable';
    $('welcome-pair').hidden = mode === 'connecting';
    $('retry').hidden = true;
    const p = $('welcome-connecting').querySelector('p');
    p.textContent = mode === 'unreachable' ? 'Looking for your TV…' : 'Connecting to your TV…';
    if (mode === 'unreachable') {
      $('welcome-text').textContent = 'On your TV, open Settings › Phone Companion or select a text box, and this page connects by itself.';
      $('welcome-pair').querySelector('.steps').hidden = true;
    } else if (mode === 'pair') {
      $('welcome-text').textContent = text || 'Scan the code on your TV with your phone’s camera.';
      $('welcome-pair').querySelector('.steps').hidden = false;
    }
  }

  // ------------------------------------------------------------------------------------ state from the TV

  function apply(j) {
    if (j.tv) {
      S.tv = j.tv;
      $('tv-name').textContent = j.tv;
      $('about-tv').textContent = j.tv;
    }
    if (typeof j.rev === 'number') S.rev = j.rev;
    if (j.state) {
      S.state = j.state;
      render();
    }
  }

  function render() {
    const st = S.state || {};
    renderField(st.field || null);
    // Photos: Pro, and not while the TV's settings are locked.
    const pro = st.pro !== false;
    $('photos-locked').hidden = pro && !st.locked;
    $('photos-on').hidden = !pro || !!st.locked;
    if (st.locked) {
      $('locked-title').textContent = 'Settings Are Locked';
      $('locked-text').textContent = 'Switch to a profile without restrictions on your TV to send photos.';
    } else {
      $('locked-title').textContent = 'Send Photos with Prism Pro';
      $('locked-text').textContent = st.proText || 'Unlock Prism Pro on your TV in Settings › Prism Pro to send photos from your phone.';
    }
    const ssOk = st.screensaver !== false;
    $('to-screensaver').disabled = !ssOk;
    if (!ssOk) $('to-screensaver').checked = false;
    updatePhotoButton();
    $('backup-locked').hidden = !st.locked;
    $('backup-on').hidden = !!st.locked;
    // A result from the TV (a restore you confirmed there).
    const res = st.result;
    if (res && res.id !== S.resultId) {
      if (S.resultId !== null) hud(res.message, res.ok ? 'check' : 'xmark', 2600);
      S.resultId = res.id;
    } else if (!res && S.resultId === null) S.resultId = 0;
  }

  // ------------------------------------------------------------------------------------ Keyboard

  const single = $('text');
  const multi = $('text-multi');
  let input = single;
  let dirty = false;
  let sending = null;
  let lastEdit = 0;
  let secret = false;

  const enterKeys = { search: 'search', go: 'go', done: 'done', next: 'next', send: 'send', previous: 'previous' };

  function renderField(f) {
    $('field-on').hidden = !f;
    $('field-off').hidden = !!f;
    if (!f) { S.fieldId = null; return; }
    const isNew = f.id !== S.fieldId;
    S.fieldId = f.id;
    $('field-app').textContent = f.app ? 'In ' + f.app : 'On ' + S.tv;
    $('field-label').textContent = f.label || (f.kind === 'password' ? 'Password' : f.kind === 'email' ? 'Email' : 'Text');
    $('send').textContent = f.actionLabel || 'Done';
    if (isNew) {
      secret = f.kind === 'password' || f.kind === 'pin';
      input = f.kind === 'multiline' ? multi : single;
      single.hidden = input !== single;
      multi.hidden = input !== multi;
      setKind(f);
      input.placeholder = f.hint || '';
      input.value = secret ? '' : (f.text || '');
      dirty = false;
      $('reveal').hidden = !secret;
      $('field-note').textContent = secret
        ? 'Hidden on the TV. What you type replaces what’s in the box there.'
        : (f.via === 'accessibility' ? 'Appears in the box on the TV as you type.' : 'Appears on the TV as you type.');
    } else if (!secret && !dirty && !sending && Date.now() - lastEdit > 1500 && document.activeElement !== input && typeof f.text === 'string') {
      input.value = f.text; // typed on the TV's own keyboard meanwhile
    }
    $('clear').hidden = !input.value;
  }

  function setKind(f) {
    const el = input;
    el.removeAttribute('inputmode');
    el.setAttribute('enterkeyhint', enterKeys[f.action] || 'enter');
    let type = 'text', ac = 'off', cap = 'sentences', spell = 'true';
    switch (f.kind) {
      case 'password': type = 'password'; ac = 'current-password'; cap = 'off'; spell = 'false'; break;
      case 'pin': type = 'password'; ac = 'one-time-code'; cap = 'off'; spell = 'false'; el.setAttribute('inputmode', 'numeric'); break;
      case 'email': type = 'email'; ac = 'username email'; cap = 'off'; spell = 'false'; break;
      case 'url': type = 'url'; ac = 'url'; cap = 'off'; spell = 'false'; break;
      case 'number': el.setAttribute('inputmode', 'decimal'); cap = 'off'; spell = 'false'; break;
      case 'phone': type = 'tel'; ac = 'tel'; cap = 'off'; spell = 'false'; break;
      case 'name': ac = 'name'; cap = 'words'; break;
      default: break;
    }
    if (el === single) el.type = type;
    el.setAttribute('autocomplete', ac);
    el.setAttribute('autocapitalize', cap);
    el.setAttribute('autocorrect', spell === 'true' ? 'on' : 'off');
    el.setAttribute('spellcheck', spell);
    $('reveal').querySelector('use').setAttribute('href', '#i-eye');
  }

  async function flush() {
    while (dirty) {
      if (sending) { await sending; continue; }
      dirty = false;
      const text = input.value;
      sending = call('text', { text: text, field: S.fieldId })
        .then((r) => { if (r.json.ok === false && r.json.message) hud(r.json.message, 'xmark', 2200); })
        .catch(() => { /* the poll shows we're offline */ })
        .finally(() => { sending = null; });
      await sending;
    }
  }

  function onInput() {
    lastEdit = Date.now();
    dirty = true;
    $('clear').hidden = !input.value;
    flush();
  }
  single.addEventListener('input', onInput);
  multi.addEventListener('input', onInput);

  async function doAction() {
    await flush();
    if (sending) await sending;
    try {
      const r = await call('action', { field: S.fieldId });
      if (r.json.ok === false) { hud(r.json.message || 'Not sent', 'xmark', 2200); return; }
      input.blur();
      hud('Sent to TV', 'check');
    } catch (e) {
      hud('Not Connected', 'xmark');
    }
  }
  $('field-form').addEventListener('submit', (e) => { e.preventDefault(); doAction(); });
  $('send').addEventListener('click', doAction);
  $('clear').addEventListener('click', () => { input.value = ''; onInput(); input.focus(); });
  $('reveal').addEventListener('click', () => {
    const show = single.type === 'password';
    single.type = show ? 'text' : 'password';
    $('reveal').querySelector('use').setAttribute('href', show ? '#i-eye-off' : '#i-eye');
    $('reveal').setAttribute('aria-label', show ? 'Hide' : 'Show');
  });

  // ------------------------------------------------------------------------------------ Photos

  let picks = []; // { file, cell }

  $('files').addEventListener('change', (e) => {
    for (const file of Array.from(e.target.files || [])) {
      if (picks.length >= 24) break;
      const cell = document.createElement('div');
      cell.className = 'cell';
      const img = document.createElement('img');
      img.alt = '';
      img.onload = () => img.classList.add('ready');
      img.src = URL.createObjectURL(file);
      const rm = document.createElement('button');
      rm.className = 'remove';
      rm.setAttribute('aria-label', 'Remove');
      rm.innerHTML = '<svg class="ico"><use href="#i-xmark"/></svg>';
      const badge = document.createElement('span');
      badge.className = 'badge';
      badge.innerHTML = '<svg class="ico"><use href="#i-check"/></svg>';
      cell.append(img, rm, badge);
      const pick = { file: file, cell: cell, url: img.src };
      rm.addEventListener('click', () => {
        picks = picks.filter((p) => p !== pick);
        URL.revokeObjectURL(pick.url);
        cell.remove();
        updatePhotoButton();
      });
      picks.push(pick);
      $('grid').appendChild(cell);
    }
    e.target.value = '';
    $('photo-status').textContent = '';
    updatePhotoButton();
  });
  $('to-wallpaper').addEventListener('change', updatePhotoButton);
  $('to-screensaver').addEventListener('change', updatePhotoButton);

  let sendingPhotos = false;
  function updatePhotoButton() {
    const any = $('to-wallpaper').checked || $('to-screensaver').checked;
    const left = picks.filter((p) => !p.cell.classList.contains('sent')).length;
    $('send-photos').disabled = sendingPhotos || !left || !any;
    $('send-photos').textContent = left > 1 ? 'Send ' + left + ' Photos to TV' : 'Send to TV';
    $('choose-text').textContent = picks.length ? 'Add More Photos' : 'Choose Photos';
    const w = $('to-wallpaper').checked, s = $('to-screensaver').checked;
    $('photos-note').textContent = w && s ? (left > 1 ? 'The first photo becomes the wallpaper. All of them join the screensaver.' : 'Becomes the wallpaper and joins the screensaver.')
      : w ? (left > 1 ? 'The first photo becomes the wallpaper.' : 'Becomes the Home Screen wallpaper.')
      : s ? 'Joins the screensaver’s pictures.' : 'Choose where your photos go.';
  }

  /** Re-encoded on the phone at up to 4K (3840 × 2160 pixels' worth), as a JPEG the TV can always read. */
  async function prepare(file) {
    const url = URL.createObjectURL(file);
    try {
      const img = new Image();
      img.src = url;
      await img.decode();
      let w = img.naturalWidth, h = img.naturalHeight;
      const scale = Math.min(1, 3840 / Math.max(w, h), Math.sqrt((3840 * 2160) / (w * h)));
      w = Math.max(1, Math.round(w * scale));
      h = Math.max(1, Math.round(h * scale));
      const c = document.createElement('canvas');
      c.width = w;
      c.height = h;
      c.getContext('2d').drawImage(img, 0, 0, w, h);
      const blob = await new Promise((r) => c.toBlob(r, 'image/jpeg', 0.9));
      c.width = c.height = 0;
      if (!blob) throw new Error('encode');
      return new Uint8Array(await blob.arrayBuffer());
    } finally {
      URL.revokeObjectURL(url);
    }
  }

  $('send-photos').addEventListener('click', async () => {
    const todo = picks.filter((p) => !p.cell.classList.contains('sent'));
    if (!todo.length) return;
    const toWallpaper = $('to-wallpaper').checked;
    const toScreensaver = $('to-screensaver').checked;
    sendingPhotos = true;
    updatePhotoButton();
    $('grid').classList.add('busy');
    $('photo-progress').hidden = false;
    const bar = $('photo-bar');
    bar.style.width = '0%';
    let ok = 0;
    for (let i = 0; i < todo.length; i++) {
      $('photo-status').textContent = todo.length > 1 ? 'Sending ' + (i + 1) + ' of ' + todo.length + '…' : 'Sending…';
      try {
        const bytes = await prepare(todo[i].file);
        const r = await call('photo', {
          name: todo[i].file.name || 'Photo',
          wallpaper: toWallpaper && i === 0,
          screensaver: toScreensaver,
          index: i,
          count: todo.length,
        }, bytes, { timeout: 180000, onProgress: (p) => { bar.style.width = ((i + p * 0.95) / todo.length) * 100 + '%'; } });
        if (r.json.ok === false) { $('photo-status').textContent = r.json.message || 'The TV couldn’t save that photo.'; break; }
        todo[i].cell.classList.add('sent');
        ok++;
        bar.style.width = ((i + 1) / todo.length) * 100 + '%';
        if (i === todo.length - 1) $('photo-status').textContent = r.json.message || '';
      } catch (e) {
        $('photo-status').textContent = e.message === 'encode' ? 'That photo couldn’t be read on this phone.' : 'Not connected to your TV.';
        break;
      }
    }
    sendingPhotos = false;
    $('grid').classList.remove('busy');
    setTimeout(() => { $('photo-progress').hidden = true; }, 600);
    updatePhotoButton();
    if (ok) hud(ok > 1 ? ok + ' Photos Sent' : 'Sent to TV', 'check');
  });

  // ------------------------------------------------------------------------------------ Backup

  $('backup-now').addEventListener('click', async () => {
    const spin = $('backup-spin');
    if (!spin.hidden) return;
    spin.hidden = false;
    try {
      const r = await call('backup', {}, null, { timeout: 60000 });
      if (r.json.ok === false) { hud(r.json.message || 'Couldn’t back up', 'xmark', 2400); return; }
      const blob = new Blob([r.payload], { type: 'application/json' });
      const a = document.createElement('a');
      a.href = URL.createObjectURL(blob);
      a.download = r.json.name || 'Prism TV Backup.json';
      document.body.appendChild(a);
      a.click();
      setTimeout(() => { URL.revokeObjectURL(a.href); a.remove(); }, 4000);
      hud('Backed Up', 'check');
    } catch (e) {
      hud('Not Connected', 'xmark');
    } finally {
      spin.hidden = true;
    }
  });

  $('restore-file').addEventListener('change', async (e) => {
    const file = e.target.files && e.target.files[0];
    e.target.value = '';
    if (!file) return;
    if (file.size > 4 * 1024 * 1024) { hud('That file is too big for a backup', 'xmark', 2400); return; }
    const bytes = new Uint8Array(await file.arrayBuffer());
    let ok = false;
    try { ok = JSON.parse(dec.decode(bytes)).app === 'Prism TV'; } catch (err) { ok = false; }
    if (!ok) { hud('That isn’t a Prism TV backup', 'xmark', 2400); return; }
    const go = await confirmSheet('Restore this backup on ' + S.tv + '? Its settings, Home Screen layout and folders will be replaced.', 'Restore Backup', true);
    if (!go) return;
    try {
      const r = await call('restore', { name: file.name }, bytes, { timeout: 60000 });
      if (r.json.ok === false) { hud(r.json.message || 'Couldn’t restore', 'xmark', 2600); return; }
      hud('Confirm on Your TV', 'tv', 2600);
    } catch (err) {
      hud('Not Connected', 'xmark');
    }
  });

  $('forget').addEventListener('click', async () => {
    const go = await confirmSheet('This phone will stop working with ' + S.tv + '. To connect again, scan the code in the TV’s Settings › Phone Companion.', 'Forget This TV', true);
    if (!go) return;
    try { await call('forget'); } catch (e) { /* forgotten here either way */ }
    loopId++;
    forgetLocal();
    welcome('pair');
  });

  // ------------------------------------------------------------------------------------ chrome

  const tabs = ['keyboard', 'photos', 'backup'];
  function showTab(name) {
    if (tabs.indexOf(name) < 0) name = 'keyboard';
    tabs.forEach((t) => { $('tab-' + t).hidden = t !== name; });
    document.querySelectorAll('.tabbar-item').forEach((b) => b.classList.toggle('selected', b.dataset.tab === name));
    $('navbar-title').textContent = $('tab-' + name).dataset.title;
    window.scrollTo(0, 0);
    onScroll();
    try { sessionStorage.setItem('prism.tab', name); } catch (e) { /* fine */ }
  }
  document.querySelectorAll('.tabbar-item').forEach((b) => b.addEventListener('click', () => showTab(b.dataset.tab)));

  function onScroll() { $('navbar').classList.toggle('solid', window.scrollY > 34); }
  window.addEventListener('scroll', onScroll, { passive: true });

  let hudTimer = null;
  function hud(text, icon, ms) {
    const h = $('hud');
    $('hud-text').textContent = text;
    $('hud-icon').querySelector('use').setAttribute('href', '#i-' + (icon || 'check'));
    h.classList.remove('out');
    h.hidden = false;
    clearTimeout(hudTimer);
    hudTimer = setTimeout(() => {
      h.classList.add('out');
      hudTimer = setTimeout(() => { h.hidden = true; h.classList.remove('out'); }, 300);
    }, ms || 1400);
  }

  function confirmSheet(title, ok, destructive) {
    return new Promise((resolve) => {
      const scrim = $('sheet');
      $('sheet-title').textContent = title;
      const okBtn = $('sheet-ok');
      okBtn.textContent = ok;
      okBtn.classList.toggle('destructive', !!destructive);
      scrim.hidden = false;
      const done = (v) => {
        scrim.hidden = true;
        okBtn.onclick = null;
        $('sheet-cancel').onclick = null;
        scrim.onclick = null;
        resolve(v);
      };
      okBtn.onclick = (e) => { e.stopPropagation(); done(true); };
      $('sheet-cancel').onclick = (e) => { e.stopPropagation(); done(false); };
      scrim.onclick = (e) => { if (e.target === scrim) done(false); };
    });
  }

  // "Add to Home Screen", once, in Safari on iPhone and iPad.
  const ios = /iPhone|iPad/.test(navigator.userAgent) || (/Macintosh/.test(navigator.userAgent) && navigator.maxTouchPoints > 1);
  if (ios && !navigator.standalone && store.get('prism.a2hs') !== '1') $('a2hs').hidden = false;
  $('a2hs-close').addEventListener('click', () => { $('a2hs').hidden = true; store.set('prism.a2hs', '1'); });

  // ------------------------------------------------------------------------------------ start

  let tab = null;
  try { tab = sessionStorage.getItem('prism.tab'); } catch (e) { /* fine */ }
  showTab(tab || 'keyboard');
  readCredentials();
  if (pairKey) pair();
  else if (me) { welcome('connecting'); start(); }
  else welcome('pair');
})();
