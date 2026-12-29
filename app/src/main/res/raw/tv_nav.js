// Navigasi remote untuk halaman web: tombol arah memindahkan fokus, OK menekan elemen.
// Berjalan di semua frame, termasuk pemutar yang ditanam lewat iframe.
(() => {
  if (window.__tubaNav) return;
  window.__tubaNav = true;

  const NATIVE = 'a[href],button,input:not([type=hidden]),select,textarea,summary';
  const FOCUSABLE = NATIVE + ',video,audio[controls],iframe,[tabindex]:not([tabindex="-1"]),[onclick],' +
    '[role=button],[role=link],[role=menuitem],[role=tab]';
  const TEXT = 'textarea,input:not([type=hidden]):not([type=button]):not([type=submit])' +
    ':not([type=reset]):not([type=checkbox]):not([type=radio]):not([type=image]):not([type=range])';
  const ARROWS = { ArrowUp: 'up', ArrowDown: 'down', ArrowLeft: 'left', ArrowRight: 'right' };
  const MESSAGE = 'tuba-nav-exit';
  const MEDIA_MESSAGE = 'tuba-nav-media';
  const MEDIA = ['MediaPlayPause', 'MediaPlay', 'MediaPause', 'MediaStop', 'MediaRewind', 'MediaFastForward'];
  const siteInputMode = new WeakMap();
  const handled = new Set();
  const visited = new WeakSet();
  let lastContent = null; // Elemen terakhir yang ikut bergulir bersama halaman.
  let lastSpot = null; // Letak fokus terakhir pada halaman, bila elemennya kemudian dihapus situs.
  let plainSheet = null; // Mematikan bingkai fokus bawaan situs.
  let ring = null;
  let ringTimer = 0;
  let ringScale = 1; // Situs yang memakai CSS zoom ikut mengecilkan lapisan bingkai.
  let judged = {}; // Penilaian terakhir apakah elemen besar yang dipilih adalah pemutar.
  let remote = null; // true: tombol terakhir dari remote, false: sentuhan, null: belum dipakai.
  let typing = null; // Kolom teks yang sedang diketik (OK sudah ditekan).

  // --- Penelusuran yang menembus shadow DOM (komponen web, misalnya archive.org) ---

  function parentOf(el) {
    return el.assignedSlot || el.parentElement || el.getRootNode().host || null;
  }

  function holds(ancestor, el) {
    for (let e = el; e; e = parentOf(e)) if (e === ancestor) return true;
    return false;
  }

  function rootsIn(root, found = []) {
    found.push(root);
    if (root.shadowRoot) rootsIn(root.shadowRoot, found);
    root.querySelectorAll('*').forEach(el => { if (el.shadowRoot) rootsIn(el.shadowRoot, found); });
    return found;
  }

  function deepFullscreen() {
    let el = document.fullscreenElement;
    while (el && el.shadowRoot && el.shadowRoot.fullscreenElement) el = el.shadowRoot.fullscreenElement;
    return el;
  }

  // --- Bingkai pilihan: lapisan tersendiri di atas halaman, karena poster sering menutupi atau
  // wadahnya memotong bingkai yang digambar pada elemennya sendiri. ---

  function hideOwnOutline(el) {
    try {
      if (!plainSheet) {
        plainSheet = new CSSStyleSheet();
        plainSheet.replaceSync(':focus{outline:none!important}');
      }
      for (let root = el.getRootNode(); root; root = root.host && root.host.getRootNode()) {
        const sheets = root.adoptedStyleSheets;
        if (sheets && ![...sheets].includes(plainSheet)) root.adoptedStyleSheets = [...sheets, plainSheet];
      }
    } catch (_) { /* WebView lama: bingkai fokus bawaan ikut tampil. */ }
  }

  function makeRing() {
    const el = document.createElement('div');
    el.setAttribute('aria-hidden', 'true');
    el.dataset.movie24 = 'ring';
    const look = {
      all: 'initial', position: 'fixed', inset: 'auto', margin: '0', padding: '0', display: 'none',
      'box-sizing': 'border-box', 'pointer-events': 'none', 'z-index': '2147483647', background: 'transparent',
      border: '4px solid #FFB52E', 'box-shadow': '0 0 0 2px rgba(16,14,23,.7),inset 0 0 0 1px rgba(16,14,23,.6),0 0 18px 4px rgba(16,14,23,.45)'
    };
    for (const name in look) el.style.setProperty(name, look[name], 'important');
    // Popover berada di atas dialog dan layar penuh; WebView lama memakai z-index saja.
    if (el.showPopover) el.popover = 'manual';
    return el;
  }

  // Pemutar yang memenuhi layar tidak diberi bingkai. Isinya hanya ditelusuri saat pilihan berganti.
  function isPlayer(el, again) {
    if (again || judged.el !== el) {
      judged = { el, player: el.tagName === 'IFRAME' || (el.tagName !== 'A' && !!playerVideo(el)) };
    }
    return judged.player;
  }

  // Elemen yang perlu dibingkai beserta letaknya, atau null.
  function framed(again) {
    const el = remote && document.hasFocus() && current();
    if (!el) return null;
    const r = rectOf(el);
    if (!inView(r) || r.width < 1 || r.height < 1) return null;
    const large = r.width > innerWidth * 0.7 && r.height > innerHeight * 0.7;
    return large && isPlayer(el, again) ? null : { el, r };
  }

  // Tanpa popover, bingkai hanya tampak bila berada di dalam layar penuh atau dialog yang sedang terbuka.
  function ringHome(el) {
    if (!ring.showPopover) {
      const full = deepFullscreen();
      if (full && full.tagName !== 'VIDEO' && full.tagName !== 'IFRAME') return full;
      for (let e = el; e; e = parentOf(e)) if (e.tagName === 'DIALOG' && e.open) return e;
    }
    return document.documentElement;
  }

  function drawRing(raise) {
    const target = framed(raise);
    if (!target) {
      if (ring) ring.style.setProperty('display', 'none', 'important');
      return;
    }
    if (!ring) ring = makeRing();
    const { el, r } = target;
    const home = ringHome(el);
    if (ring.parentNode !== home) home.appendChild(ring);
    const left = Math.max(r.left - 4, 2);
    const top = Math.max(r.top - 4, 2);
    const width = Math.min(r.right + 4, innerWidth - 2) - left;
    const height = Math.min(r.bottom + 4, innerHeight - 2) - top;
    const own = getComputedStyle(el).borderTopLeftRadius;
    const put = () => {
      const place = {
        display: 'block', left: left * ringScale + 'px', top: top * ringScale + 'px',
        width: width * ringScale + 'px', height: height * ringScale + 'px',
        'border-radius': own.includes('%') ? own : Math.max(parseFloat(own) || 0, 6) + 4 + 'px'
      };
      for (const name in place) {
        if (ring.style.getPropertyValue(name) !== place[name]) ring.style.setProperty(name, place[name], 'important');
      }
    };
    put();
    if (ring.showPopover) {
      try {
        const open = ring.matches(':popover-open');
        if (open && raise) ring.hidePopover();
        if (!open || raise) ring.showPopover();
      } catch (_) { /* Tetap tampil lewat z-index. */ }
    }
    const drawn = ring.getBoundingClientRect().width;
    if (drawn > 0 && Math.abs(drawn - width) > 1) {
      ringScale *= width / drawn;
      put();
    }
  }

  function useRemote(on) {
    if (remote === on) return;
    remote = on;
    clearInterval(ringTimer);
    // Halaman bisa bergeser sendiri, misalnya korsel atau gambar yang baru dimuat.
    if (on) ringTimer = setInterval(drawRing, 200, false);
    drawRing(true);
  }

  // Video latar yang berputar sendiri tanpa suara bukan tontonan.
  function decorative(video) {
    return video.loop && video.muted && !video.controls;
  }

  function usable(el) {
    if (el.matches(':disabled') || el.closest('[inert],[aria-hidden=true]')) return false;
    return getComputedStyle(el).visibility === 'visible';
  }

  // Tautan yang isinya float/absolute berukuran nol; pakai ukuran isinya.
  function rectOf(el) {
    const r = el.getBoundingClientRect();
    if (r.width >= 6 && r.height >= 6) return r;
    for (const child of el.children) {
      const inner = child.getBoundingClientRect();
      if (inner.width >= 6 && inner.height >= 6) return inner;
    }
    return r;
  }

  function candidates(horizontal) {
    const roots = rootsIn(deepFullscreen() || document);
    const found = [];
    const seen = new Set();
    const consider = (el, extra) => {
      const r = rectOf(el);
      if (r.width < 6 || r.height < 6) return;
      // Hanya baris/kolom yang terlihat, ditambah satu layar ke arah gerak.
      const padX = horizontal ? innerWidth : 0;
      const padY = horizontal ? 0 : innerHeight;
      if (r.right <= -padX || r.left >= innerWidth + padX) return;
      if (r.bottom <= -padY || r.top >= innerHeight + padY) return;
      if (extra) {
        // Elemen yang hanya bisa diklik lewat skrip, dikenali dari bentuk kursornya.
        if (getComputedStyle(el).cursor !== 'pointer') return;
        const parent = parentOf(el);
        if (parent && getComputedStyle(parent).cursor === 'pointer') return;
        if (el.closest(FOCUSABLE + ',label') || el.querySelector(FOCUSABLE)) return;
      }
      if (el.tagName === 'VIDEO' && decorative(el)) return;
      if (usable(el)) { seen.add(el); found.push({ el, r }); }
    };
    for (const root of roots) root.querySelectorAll(FOCUSABLE).forEach(el => consider(el, false));
    // Kotak centang buatan situs: masukan aslinya disembunyikan, yang terlihat hanya labelnya.
    for (const root of roots) root.querySelectorAll('label').forEach(el => {
      const input = el.control;
      if (!input) return;
      const r = input.getBoundingClientRect();
      if (r.width < 6 || r.height < 6 || transparent(input)) consider(el, false);
    });
    for (const root of roots) {
      root.querySelectorAll('div,span,li,img,svg,i,p,td,h1,h2,h3,h4').forEach(el => {
        if (!seen.has(el)) consider(el, true);
      });
    }
    return found;
  }

  function current() {
    let el = document.activeElement;
    while (el && el.shadowRoot && el.shadowRoot.activeElement) el = el.shadowRoot.activeElement;
    return el && el !== document.body && el !== document.documentElement ? el : null;
  }

  // Elemen yang menempel di layar: tombol chat mengambang, header, bilah cookie.
  // Mengembalikan wadah yang menempel, atau null.
  function pinned(el) {
    for (let e = el; e && e !== document.body && e !== document.documentElement; e = parentOf(e)) {
      const position = getComputedStyle(e).position;
      if (position === 'fixed') return e;
      if (position === 'sticky' && e.getBoundingClientRect().height < innerHeight * 0.4) return e;
    }
    return null;
  }

  // --- Pemeriksaan bahwa elemen benar-benar tampak di layar ---

  function inView(r) {
    return r.bottom > 0 && r.top < innerHeight && r.right > 0 && r.left < innerWidth;
  }

  function transparent(el) {
    for (let e = el; e; e = parentOf(e)) if (Number(getComputedStyle(e).opacity) < 0.05) return true;
    return false;
  }

  // Lapisan yang menutupi hampir seluruh layar, misalnya latar persetujuan cookie.
  function coveringLayer() {
    for (const [x, y] of [[0.5, 0.5], [0.03, 0.03], [0.97, 0.97]]) {
      const hit = elementAt(innerWidth * x, innerHeight * y);
      const box = hit && pinned(hit);
      if (!box) continue;
      const r = box.getBoundingClientRect();
      if (r.width >= innerWidth * 0.9 && r.height >= innerHeight * 0.9) return box;
    }
    return null;
  }

  // Mengembalikan true bila tampak, atau elemen yang menutupinya (null bila tidak ada).
  function shown(el) {
    const boxes = [rectOf(el), ...[...el.getClientRects()].slice(0, 2)];
    let cover = null;
    for (const r of boxes) {
      for (const [fx, fy] of [[0.5, 0.5], [0.15, 0.5], [0.85, 0.5], [0.5, 0.15], [0.5, 0.85]]) {
        // Hanya bagian yang ada di layar; elemen bisa lebih tinggi dari layar.
        const left = Math.max(r.left, 0);
        const top = Math.max(r.top, 0);
        const width = Math.min(r.right, innerWidth) - left;
        const height = Math.min(r.bottom, innerHeight) - top;
        if (width < 1 || height < 1) continue;
        const x = left + width * fx;
        const y = top + height * fy;
        const hit = elementAt(x, y);
        if (!hit) continue;
        if (holds(el, hit) || (hit.tagName === 'LABEL' && hit.control === el)) return true;
        // Video wajar tertutup kontrol pemutarnya.
        if (el.tagName === 'VIDEO' && !pinned(hit)) return true;
        cover = cover || hit;
      }
    }
    return cover;
  }

  // Menggulir elemen ke layar. Bila ternyata tetap tidak tampak, posisi gulir dikembalikan.
  function reveal(el) {
    if (deepFullscreen()) return true; // Kontrol pemutar sering disembunyikan sampai dipakai.
    const wasInView = inView(rectOf(el));
    if (wasInView && transparent(el)) return false;
    const before = [];
    for (let e = parentOf(el); e; e = parentOf(e)) before.push([e, e.scrollLeft, e.scrollTop]);
    el.scrollIntoView({ block: 'nearest', inline: 'nearest', behavior: 'instant' });
    if (!pinned(el)) {
      const r = rectOf(el);
      if (r.top < 60) scrollBy({ top: r.top - 60, behavior: 'instant' });
      else if (r.bottom > innerHeight - 60 && r.height < innerHeight - 120) {
        scrollBy({ top: r.bottom - innerHeight + 60, behavior: 'instant' });
      }
    }
    let state = shown(el);
    const bar = state !== true && state && pinned(state);
    if (bar && !holds(bar, el)) {
      // Tertutup header atau bilah bawah: geser sampai keluar dari baliknya.
      const b = bar.getBoundingClientRect();
      const r = rectOf(el);
      if (b.height < innerHeight * 0.5) {
        const fromTop = b.top + b.height / 2 < innerHeight / 2;
        scrollBy({ top: fromTop ? r.top - b.bottom - 10 : r.bottom - b.top + 10, behavior: 'instant' });
        state = shown(el);
      }
    }
    if (state === true) return true;
    before.forEach(([e, left, top]) => {
      if (e.scrollLeft !== left || e.scrollTop !== top) e.scrollTo({ left, top, behavior: 'instant' });
    });
    return false;
  }

  // Wadah gulir terdekat yang masih bisa bergerak; banyak situs tidak menggulir halamannya sendiri.
  function scroller(dir, from) {
    const room = e => (dir === 'up' ? e.scrollTop > 1 : e.scrollTop + e.clientHeight < e.scrollHeight - 1);
    const start = from || elementAt(innerWidth / 2, innerHeight / 2);
    for (let e = start; e && e !== document.body && e !== document.documentElement; e = parentOf(e)) {
      if (/auto|scroll/.test(getComputedStyle(e).overflowY) && room(e)) return e;
    }
    if (coveringLayer()) return null;
    const page = document.scrollingElement || document.documentElement;
    if (document.body && getComputedStyle(document.body).overflowY === 'hidden') return null;
    return room(page) ? page : null;
  }

  // Elemen menempel selalu tampak paling dekat dan bisa menjebak fokus. Karena itu, saat naik/turun
  // elemen itu hanya disinggahi sekali, lalu dilewati sampai halaman mentok.
  function pick(dir, from) {
    const vertical = dir === 'up' || dir === 'down';
    if (!from) {
      const first = el => !visited.has(el) || !pinned(el);
      const spot = lastSpot && new DOMRect(lastSpot.x - scrollX, lastSpot.y - scrollY, lastSpot.w, lastSpot.h);
      return (spot && inView(spot) && nearest(dir, null, el => !pinned(el), spot)) ||
        nearest(dir, null, first) || (scroller(dir, null) ? null : nearest(dir, null, () => true));
    }
    if (!vertical || !scroller(dir, from)) return nearest(dir, from, () => true);
    const box = pinned(from);
    if (!box) return nearest(dir, from, el => !visited.has(el) || !pinned(el));
    const origin = lastContent && lastContent.isConnected ? lastContent : null;
    return nearest(dir, from, el => holds(box, el)) ||
      (origin && nearest(dir, origin, el => el !== from && !pinned(el))) ||
      nearest(dir, from, el => !pinned(el));
  }

  function nearest(dir, from, accept, spot) {
    const horizontal = dir === 'left' || dir === 'right';
    const list = candidates(horizontal);
    const layer = coveringLayer();
    // Paling banyak 15 elemen di luar layar yang dicoba digulir, agar tombol tetap responsif.
    let tries = 15;
    const good = el => {
      if (!accept(el)) return false;
      if (!inView(rectOf(el))) {
        if (layer && !holds(layer, el) && !deepFullscreen()) return false;
        if (tries-- <= 0) return false;
      }
      return reveal(el);
    };
    if (!from && !spot) {
      const seen = list.filter(c => inView(c.r));
      seen.sort((a, b) => (dir === 'up' ? b.r.bottom - a.r.bottom : a.r.top - b.r.top) || a.r.left - b.r.left);
      return (seen.find(c => good(c.el)) || {}).el;
    }
    const f = spot || rectOf(from);
    const scored = [];
    for (const { el, r } of list) {
      if (from && holds(el, from)) continue;
      const gap = { up: f.top - r.bottom, down: r.top - f.bottom, left: f.left - r.right, right: r.left - f.right }[dir];
      const size = horizontal ? Math.min(f.width, r.width) : Math.min(f.height, r.height);
      // Kontrol di atas video berada di dalam kotak video, jadi dibandingkan dari titik tengah.
      const inside = r.left >= f.left - 1 && r.right <= f.right + 1 && r.top >= f.top - 1 && r.bottom <= f.bottom + 1;
      const dx = (r.left + r.right - f.left - f.right) / 2;
      const dy = (r.top + r.bottom - f.top - f.bottom) / 2;
      const ahead = { up: -dy, down: dy, left: -dx, right: dx }[dir];
      if (inside ? ahead < 4 : gap < -size / 3 || ahead <= 0) continue;
      // Kiri/kanan tetap di baris yang sama.
      if (horizontal && (r.top >= f.bottom || r.bottom <= f.top)) continue;
      const side = horizontal
        ? Math.abs(dy) * 0.3
        : Math.max(0, r.left - f.right, f.left - r.right) * 2 + Math.abs(dx) * 0.3;
      scored.push({ el, score: Math.max(0, gap) + side });
    }
    scored.sort((a, b) => a.score - b.score);
    return (scored.find(c => good(c.el)) || {}).el;
  }

  function note(el) {
    visited.add(el);
    if (!pinned(el)) lastContent = el;
  }

  function focus(el) {
    if (!el.matches(NATIVE + ',iframe') && !el.hasAttribute('tabindex')) el.tabIndex = -1;
    // Keyboard baru muncul setelah OK ditekan, bukan setiap kali fokus melewati kolom.
    if (el.matches(TEXT) && !siteInputMode.has(el)) {
      siteInputMode.set(el, el.getAttribute('inputmode'));
      el.inputMode = 'none';
    }
    typing = null;
    hideOwnOutline(el);
    note(el);
    el.focus({ preventScroll: true });
    const spot = rectOf(el);
    lastSpot = { x: spot.x + scrollX, y: spot.y + scrollY, w: spot.width, h: spot.height };
    drawRing(true);
  }

  function move(dir, start) {
    // Fokus yang tertutup lapisan lain atau sudah di luar layar bukan titik awal yang berguna.
    const from = start && (deepFullscreen() || shown(start) === true) ? start : null;
    const next = pick(dir, from);
    if (next) { focus(next); return; }
    if (deepFullscreen()) {
      // Dari tombol pemutar kembali ke videonya, supaya OK dan kiri/kanan mengatur film lagi.
      const video = dir === 'up' || dir === 'down' ? fullscreenVideo() : null;
      if (video && video !== start) focus(video);
      return;
    }
    if (dir === 'up' || dir === 'down') {
      const area = scroller(dir, from);
      if (area) {
        area.scrollBy({ top: (dir === 'up' ? -0.6 : 0.6) * area.clientHeight, behavior: 'instant' });
        // OK tidak boleh menekan elemen yang sudah tidak terlihat.
        const el = current();
        if (el && !inView(rectOf(el))) el.blur();
        return;
      }
    }
    if (window !== top) parent.postMessage({ type: MESSAGE, dir }, '*');
    else if (dir === 'up' && window.TubaTV) window.TubaTV.focusAddress();
  }

  function playFullscreen(video) {
    const box = playerBox(video);
    const result = box.requestFullscreen && box.requestFullscreen();
    if (result) result.then(() => { if (box !== video) setTimeout(fillScreen, 300, video, box); }, () => {});
    const playing = video.play();
    if (playing) playing.catch(() => {});
  }

  // Wadah seukuran videonya, supaya subtitle dan tombol buatan situs ikut tampil di layar penuh.
  function playerBox(video) {
    const v = video.getBoundingClientRect();
    let box = video;
    for (let e = parentOf(video); e && e !== document.body && e !== document.documentElement; e = parentOf(e)) {
      const r = e.getBoundingClientRect();
      if (['left', 'top', 'right', 'bottom'].some(side => Math.abs(r[side] - v[side]) > 4)) break;
      box = e;
    }
    return box;
  }

  // Sebagian situs mengukur videonya dalam piksel, jadi tidak ikut membesar bersama wadahnya.
  function fillScreen(video, box) {
    if (deepFullscreen() !== box) return;
    const r = video.getBoundingClientRect();
    if (r.width > innerWidth * 0.98 || r.height > innerHeight * 0.98) return;
    const look = { position: 'fixed', inset: '0', width: '100vw', height: '100vh', 'max-width': 'none', 'max-height': 'none', 'object-fit': 'contain', transform: 'none', margin: '0' };
    const before = video.getAttribute('style');
    for (const name in look) video.style.setProperty(name, look[name], 'important');
    const restore = () => {
      if (deepFullscreen() === box) return;
      document.removeEventListener('fullscreenchange', restore);
      if (before === null) video.removeAttribute('style');
      else video.setAttribute('style', before);
    };
    document.addEventListener('fullscreenchange', restore);
  }

  // Video milik pemutar bila fokus ada di videonya atau di wadahnya.
  function playerVideo(el) {
    if (el.tagName === 'VIDEO') return el;
    const box = el.getBoundingClientRect();
    for (const root of rootsIn(el)) {
      for (const video of root.querySelectorAll('video')) {
        const r = video.getBoundingClientRect();
        if (!decorative(video) && r.width * r.height > box.width * box.height / 2) return video;
      }
    }
    return null;
  }

  function elementAt(x, y) {
    let el = document.elementFromPoint(x, y);
    while (el && el.shadowRoot) {
      const inner = el.shadowRoot.elementFromPoint(x, y);
      if (!inner || inner === el) break;
      el = inner;
    }
    return el;
  }

  function press(el) {
    if (el.tagName === 'AUDIO') {
      if (el.paused) el.play().catch(() => {});
      else el.pause();
      return;
    }
    const video = playerVideo(el);
    if (video && video.currentSrc) {
      playFullscreen(video);
      return;
    }
    let target = el;
    if (video) {
      // Video belum disiapkan: tekan tombol putar yang menutupi bagian tengahnya.
      const r = video.getBoundingClientRect();
      target = elementAt(r.left + r.width / 2, r.top + r.height / 2) || el;
    }
    const options = { bubbles: true, cancelable: true, composed: true, view: window };
    ['pointerdown', 'mousedown', 'pointerup', 'mouseup'].forEach(type => {
      target.dispatchEvent(new (type.startsWith('pointer') ? PointerEvent : MouseEvent)(type, options));
    });
    target.dispatchEvent(new MouseEvent('click', options));
  }

  function fullscreenVideo() {
    const root = deepFullscreen();
    if (!root || root.tagName === 'VIDEO') return root;
    return mainVideo(root);
  }

  // Video terbesar yang tampak; pemutar sering menaruh video iklan atau pratinjau tersembunyi di depannya.
  function mainVideo(root) {
    const size = video => {
      const r = video.getBoundingClientRect();
      return usable(video) ? r.width * r.height : 0;
    };
    const videos = rootsIn(root).flatMap(r => [...r.querySelectorAll('video')]).filter(v => !decorative(v));
    return videos.sort((a, b) => size(b) - size(a))[0] || null;
  }

  function skip(video, seconds) {
    if (!Number.isFinite(video.duration)) return;
    video.currentTime = Math.min(video.duration, Math.max(0, video.currentTime + seconds));
  }

  // Tombol putar, jeda, dan maju/mundur di remote. Video bisa berada di iframe lain daripada fokusnya.
  function onMedia(key, fromKey) {
    const video = fullscreenVideo() || mainVideo(document);
    if (video) {
      if (key === 'MediaRewind' || key === 'MediaFastForward') skip(video, key === 'MediaRewind' ? -10 : 10);
      else if (key === 'MediaPlay' || (key === 'MediaPlayPause' && video.paused)) video.play().catch(() => {});
      else video.pause();
      return;
    }
    if (fromKey && window !== top) {
      top.postMessage({ type: MEDIA_MESSAGE, key }, '*');
      return;
    }
    const area = frame => { const r = frame.getBoundingClientRect(); return r.width * r.height; };
    const frame = rootsIn(document).flatMap(r => [...r.querySelectorAll('iframe')]).sort((a, b) => area(b) - area(a))[0];
    if (frame) frame.contentWindow.postMessage({ type: MEDIA_MESSAGE, key }, '*');
  }

  // Tombol yang sudah ditangani di sini disembunyikan dari situs, termasuk saat dilepas. Situs dengan
  // navigasi keyboard sendiri bisa merebut kembali fokusnya kalau masih menerima salah satunya.
  function swallow(event) {
    handled.add(event.key);
    event.preventDefault();
    event.stopImmediatePropagation();
  }

  function onKey(event) {
    if (MEDIA.includes(event.key)) {
      useRemote(true);
      if (!event.repeat || /Rewind|Forward/.test(event.key)) onMedia(event.key, true);
      swallow(event);
      return;
    }
    const dir = ARROWS[event.key];
    const ok = event.key === 'Enter';
    if (!dir && !ok) return;
    const el = current();
    // Enter dari papan ketik HP: biarkan situs mengirim pencarian atau membuat baris baru.
    if (ok && remote === false && el && el.matches(TEXT)) return;
    useRemote(true);

    if (typing && typing === el) {
      if (el.type === 'range') {
        // OK sekali untuk menggeser dengan tombol arah, OK lagi untuk selesai.
        if (!ok) return;
        typing = null;
        swallow(event);
        return;
      }
      if (ok || dir === 'left' || dir === 'right') return;
    }
    // Menahan OK mengirim Enter berulang; satu tekanan hanya satu klik.
    if (ok && event.repeat) {
      swallow(event);
      return;
    }
    const video = fullscreenVideo();
    if (video && (!el || el === video || holds(el, video))) {
      if (ok) video.paused ? video.play() : video.pause();
      else if (dir === 'left' || dir === 'right') {
        skip(video, dir === 'left' ? -10 : 10);
      } else if (deepFullscreen() !== video) move(dir, video);
    } else if (dir) {
      move(dir, el);
    } else if (!el) {
      return;
    } else if (el.matches(TEXT)) {
      const mode = siteInputMode.get(el);
      siteInputMode.delete(el);
      if (mode) el.setAttribute('inputmode', mode);
      else el.removeAttribute('inputmode');
      el.blur();
      el.focus();
      typing = el; // Setelah focus(), karena blur() mengosongkannya.
    } else if (el.matches('input[type=range]')) {
      typing = el;
    } else if (el.matches('input[type=checkbox],input[type=radio]')) {
      el.click(); // Browser hanya mengenal Spasi untuk kotak centang.
    } else if (el.matches(NATIVE)) {
      return;
    } else {
      press(el);
    }
    swallow(event);
  }

  // film.com, www.film.com, dan tv.film.com dianggap satu situs.
  function sameSite(a, b) {
    const [x, y] = [a, b].map(host => '.' + host.replace(/^www\./, ''));
    return x.endsWith(y) || y.endsWith(x);
  }

  // Jendela baru diblokir, jadi tautan ke situs yang sama dibuka di halaman ini. Target yang menunjuk
  // bingkai di halaman (pilihan server pemutar) dibiarkan.
  function stayHere(event) {
    if (!event.isTrusted && !remote) return;
    const link = event.composedPath().find(e => e instanceof HTMLAnchorElement && e.href);
    if (!link || !/^https?:$/.test(link.protocol) || !sameSite(link.hostname, location.hostname)) return;
    const base = document.querySelector('base[target]');
    const target = link.target || (base ? base.target : '');
    if (!target || /^_(self|top|parent)$/i.test(target)) return;
    if (rootsIn(document).some(root => [...root.querySelectorAll('iframe[name],frame[name]')].some(f => f.name === target))) return;
    link.target = '_self';
  }

  function onKeyUp(event) {
    if (!handled.delete(event.key)) return;
    event.preventDefault();
    event.stopImmediatePropagation();
  }

  function onFocusIn(event) {
    note(event.composedPath()[0]);
    drawRing(true);
  }

  function onFocusOut() {
    typing = null;
    setTimeout(drawRing, 0, false);
  }

  function onPointer(event) {
    if (event.isTrusted) useRemote(false);
  }

  function onFullscreen() {
    const video = fullscreenVideo();
    if (video && remote) focus(video);
    drawRing(true);
  }

  function onMoved() {
    drawRing(false);
  }

  // Fokus keluar dari iframe: lanjutkan dari posisi iframe di halaman induk.
  function onMessage(event) {
    const data = event.data;
    if (data && data.type === MEDIA_MESSAGE && MEDIA.includes(data.key)) {
      event.stopImmediatePropagation();
      onMedia(data.key, false);
      return;
    }
    if (!data || data.type !== MESSAGE || !['up', 'down', 'left', 'right'].includes(data.dir)) return;
    const frame = current();
    if (!frame || frame.tagName !== 'IFRAME' || frame.contentWindow !== event.source) return;
    event.stopImmediatePropagation();
    useRemote(true);
    window.focus();
    move(data.dir, frame);
  }

  const resumed = new WeakSet();

  // Melanjutkan film yang terputus, sekali per video. Iklan pendek dan situs yang melanjutkan sendiri dibiarkan.
  function resume(video) {
    if (resumed.has(video) || !(video.duration >= 300)) return;
    resumed.add(video);
    const at = window.TubaTV.resumeAt(video.duration);
    if (at > 0 && video.currentTime < 30) video.currentTime = at;
  }

  // Memberi tahu aplikasi bahwa ada yang sedang ditonton: layar tidak dimatikan dan posisinya dicatat.
  function reportWatching() {
    if (!window.TubaTV || !window.TubaTV.watching) return;
    const playing = rootsIn(document).flatMap(root => [...root.querySelectorAll('video')])
      .filter(v => !v.paused && !v.ended && !decorative(v));
    playing.forEach(resume);
    // Film lebih panjang daripada cuplikan atau iklan yang ikut berjalan.
    const video = playing.sort((a, b) => (b.duration || 0) - (a.duration || 0))[0];
    if (video) window.TubaTV.watching(video.currentTime, video.duration || 0);
  }

  // Memasang ulang pendengar yang sama tidak menggandakannya.
  function listen() {
    addEventListener('click', stayHere, true);
    addEventListener('keydown', onKey, true);
    addEventListener('keyup', onKeyUp, true);
    addEventListener('focusin', onFocusIn);
    addEventListener('focusout', onFocusOut);
    addEventListener('pointerdown', onPointer, true);
    addEventListener('resize', onMoved);
    addEventListener('scroll', onMoved, { capture: true, passive: true });
    document.addEventListener('fullscreenchange', onFullscreen);
    addEventListener('message', onMessage, true);
    addEventListener('playing', reportWatching, true);
  }

  listen();
  setInterval(reportWatching, 20000);
  // document.open() menghapus semua pendengar; pemutar di iframe sering ditulis dengan cara ini.
  new MutationObserver(listen).observe(document, { childList: true });
})();
