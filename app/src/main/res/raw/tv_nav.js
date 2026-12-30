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
  const ENTER_MESSAGE = 'tuba-nav-enter';
  const QUIET_MESSAGE = 'tuba-nav-quiet';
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
  let seeking = null; // Tujuan geser yang belum diterapkan ke video.
  let label = null;
  let labelTimer = 0;
  const quietFrames = new WeakMap(); // Iframe yang isinya mengurus bingkainya sendiri atau sedang memutar.
  let wasQuiet = null;
  let reportedAt = 0;
  let judged = {}; // Penilaian terakhir apakah elemen besar yang dipilih adalah pemutar.
  let remote = null; // true: tombol terakhir dari remote, false: sentuhan, null: belum dipakai.
  let panel = null; // Kontrol Movie 24 di atas video layar penuh.
  let siteMenu = false; // Pengguna sedang memakai tombol milik situs di layar penuh.
  let siteOpening = false; // Menunggu tombol situs muncul.
  let siteTimer = 0;
  let siteUsedAt = 0;
  let lifted = []; // Bilah tombol situs yang ditampakkan paksa, beserta gaya aslinya.
  let inline = null; // Video yang memakai panel tanpa layar penuh, karena situsnya melarang.
  let shownVideo = null; // Video terakhir yang diberi panel.
  let plainVideo = null; // Video yang kontrol bawaannya disembunyikan selama panel dipakai.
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
    return makeLayer('ring', {
      padding: '0', background: 'transparent', border: '4px solid #FFB52E',
      'box-shadow': '0 0 0 2px rgba(16,14,23,.7),inset 0 0 0 1px rgba(16,14,23,.6),0 0 18px 4px rgba(16,14,23,.45)'
    });
  }

  function makeLayer(name, own) {
    const el = document.createElement('div');
    el.setAttribute('aria-hidden', 'true');
    el.dataset.movie24 = name;
    const look = {
      all: 'initial', position: 'fixed', inset: 'auto', margin: '0', display: 'none',
      'box-sizing': 'border-box', 'pointer-events': 'none', 'z-index': '2147483647', ...own
    };
    for (const name in look) el.style.setProperty(name, look[name], 'important');
    // Popover berada di atas dialog dan layar penuh; WebView lama memakai z-index saja.
    if (el.showPopover) el.popover = 'manual';
    return el;
  }

  // Pemutar yang memenuhi layar tidak diberi bingkai. Isinya hanya ditelusuri saat pilihan berganti.
  function isPlayer(el, again) {
    if (again || judged.el !== el) {
      judged = { el, video: el.tagName === 'IFRAME' || el.tagName === 'A' ? null : playerVideo(el) };
    }
    if (deepFullscreen()) return el.tagName === 'IFRAME' || !!judged.video;
    // Sebelum diputar, bingkai tetap perlu supaya jelas bahwa videonya yang terpilih.
    return el.tagName === 'IFRAME' ? quietFrames.get(el.contentWindow) === 'play' : !!judged.video && !judged.video.paused;
  }

  // Iframe melapor ke halaman induk: 'ring' bila bingkainya sudah digambar di dalam, 'play' selama
  // filmnya berjalan. Tanpa ini bingkainya ganda atau menutupi film.
  function reportQuiet() {
    if (window === top) return;
    const el = current();
    let state = '';
    if (framed(false)) state = 'ring';
    else if (el && el.tagName === 'IFRAME') state = quietFrames.get(el.contentWindow) || '';
    else {
      const film = mainVideo(document);
      if (film && !film.paused) state = 'play';
    }
    if (state === wasQuiet) return;
    wasQuiet = state;
    parent.postMessage({ type: QUIET_MESSAGE, state }, '*');
  }

  // Elemen yang perlu dibingkai beserta letaknya, atau null.
  function framed(again) {
    const el = remote && document.hasFocus() && current();
    if (!el) return null;
    const r = rectOf(el);
    if (!inView(r) || r.width < 1 || r.height < 1) return null;
    if (el.tagName === 'IFRAME' && quietFrames.get(el.contentWindow) === 'ring') return null;
    const large = r.width > innerWidth * 0.7 && r.height > innerHeight * 0.7;
    return large && isPlayer(el, again) ? null : { el, r };
  }

  // Tanpa popover, bingkai hanya tampak bila berada di dalam layar penuh atau dialog yang sedang terbuka.
  function ringHome(el, layer = ring) {
    if (!layer.showPopover) {
      const full = deepFullscreen();
      if (full && full.tagName !== 'VIDEO' && full.tagName !== 'IFRAME') return full;
      for (let e = el; e; e = parentOf(e)) if (e.tagName === 'DIALOG' && e.open) return e;
    }
    return document.documentElement;
  }

  function drawRing(raise) {
    // Menelusuri isi pemutar itu berat untuk TV, jadi selain saat ada perubahan cukup sesekali.
    if (remote && (raise || Date.now() - reportedAt > 2000)) {
      reportedAt = Date.now();
      reportQuiet();
    }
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

  // Tulisan singkat di atas film, misalnya tujuan geser.
  function showLabel(text, el) {
    if (!label) {
      label = makeLayer('label', {
        left: '50%', top: '12%', transform: 'translateX(-50%)', padding: '10px 22px', 'border-radius': '14px',
        background: 'rgba(16,14,23,.88)', color: '#fff', font: '600 26px sans-serif', 'white-space': 'nowrap'
      });
    }
    const home = ringHome(el, label);
    if (label.parentNode !== home) home.appendChild(label);
    label.textContent = text;
    label.style.setProperty('display', 'block', 'important');
    try {
      if (label.showPopover && !label.matches(':popover-open')) label.showPopover();
    } catch (_) { /* Tetap tampil lewat z-index. */ }
    clearTimeout(labelTimer);
    labelTimer = setTimeout(() => {
      label.style.setProperty('display', 'none', 'important');
      try { if (label.hidePopover) label.hidePopover(); } catch (_) { /* Sudah tertutup. */ }
    }, 1500);
  }

  // --- Kontrol Movie 24: satu tampilan untuk semua situs selama video layar penuh. Pilihannya tidak
  // memakai fokus halaman, karena situs sering merebut fokus itu. ---

  const SPEEDS = [1, 1.25, 1.5, 0.75];

  // Video layar penuh yang bisa diberi panel, atau null bila tombol situs yang dipakai.
  function panelVideo() {
    if (!remote || siteMenu) return null;
    const video = fullscreenVideo();
    if (!video) return inlineVideo();
    // WebView lama tidak bisa menggambar apa pun di atas elemen video yang layar penuh sendiri.
    return document.documentElement.showPopover || deepFullscreen() !== video ? video : null;
  }

  function inlineVideo() {
    if (inline && (!inline.isConnected || deepFullscreen())) inline = null;
    return inline;
  }

  // Layar penuh ditolak, biasanya karena situs tidak mengizinkannya untuk iframe pemutarnya.
  function playInline(video) {
    if (!remote || deepFullscreen()) return;
    inline = video;
    if (current() !== video) focus(video);
    showPanel();
  }

  function leaveInline() {
    inline = null;
    dropPanel();
  }

  // Trek 'hidden' digambar sendiri oleh situs; menyalakannya akan membuat subtitle dobel.
  function subtitles(video) {
    return [...video.textTracks].filter(t => /subtitles|captions/.test(t.kind) && t.mode !== 'hidden');
  }

  function panelButtons(video) {
    const film = Number.isFinite(video.duration);
    const list = [{ id: 'play', text: video.error ? 'Coba lagi' : video.ended ? 'Putar ulang' : video.paused ? 'Putar' : 'Jeda', run: () => togglePlay(video) }];
    if (film) {
      list.push({ id: 'back', text: '◀◀ 10', run: held => skip(video, false, held), hold: true });
      list.push({ id: 'next', text: '10 ▶▶', run: held => skip(video, true, held), hold: true });
    }
    const silent = video.muted || !video.volume;
    list.push({ id: 'sound', text: silent ? 'Suara: mati' : 'Suara: nyala', run: () => {
      video.muted = !silent;
      if (silent && !video.volume) video.volume = 1;
    } });
    const tracks = subtitles(video);
    if (tracks.length) {
      const now = tracks.findIndex(t => t.mode === 'showing');
      list.push({ id: 'text', text: 'Subtitle: ' + (now < 0 ? 'mati' : tracks[now].label || tracks[now].language || now + 1), run: () => {
        tracks.forEach((t, i) => { t.mode = i === now + 1 ? 'showing' : 'disabled'; });
      } });
    }
    if (film) {
      list.push({ id: 'speed', text: `Kecepatan: ${String(video.playbackRate).replace('.', ',')}x`, run: () => {
        video.playbackRate = SPEEDS[(SPEEDS.indexOf(video.playbackRate) + 1) % SPEEDS.length];
      } });
    }
    if (video === inline && document.fullscreenEnabled) list.push({ id: 'full', text: 'Layar penuh', run: () => playFullscreen(video) });
    if (deepFullscreen() !== video) list.push({ id: 'site', text: 'Menu situs', run: () => openSiteMenu(video) });
    return list;
  }

  function togglePlay(video) {
    // Alamat video sering sudah kedaluwarsa, jadi pemutarnya dimuat ulang supaya situs memberi yang baru.
    if (video.error) reloadPlayer();
    else if (video.paused) video.play().catch(() => {});
    else video.pause();
  }

  // Tombol milik situs, misalnya pilihan kualitas atau lewati iklan. Atas kembali ke video.
  // Pemutar menyembunyikan tombolnya sampai tetikus bergerak, jadi gerakan itu ditiru dulu.
  function openSiteMenu(video) {
    hidePanel();
    inline = null;
    siteMenu = true;
    siteOpening = true;
    siteUsedAt = Date.now();
    wakeControls(video);
    clearInterval(siteTimer);
    siteTimer = setInterval(tendSiteMenu, 1000);
    setTimeout(() => {
      siteOpening = false;
      if (!siteMenu) return;
      const el = firstSiteButton(video);
      if (el) { focus(el); return; }
      closeSiteMenu();
      showLabel('Tidak ada tombol situs yang bisa dipilih', video);
    }, 400);
  }

  // Sebagian pemutar menampakkan tombolnya dengan :hover, yang tidak bisa ditiru dari skrip.
  function lift(el) {
    for (let e = el; e && e !== deepFullscreen(); e = parentOf(e)) {
      if (Number(getComputedStyle(e).opacity) >= 0.05) continue;
      lifted.push([e, e.style.getPropertyValue('opacity'), e.style.getPropertyPriority('opacity')]);
      e.style.setProperty('opacity', '1', 'important');
    }
  }

  function closeSiteMenu() {
    siteMenu = false;
    clearInterval(siteTimer);
    lifted.forEach(([e, value, priority]) => e.style.setProperty('opacity', value, priority));
    lifted = [];
  }

  // Tombol situs dijaga tetap tampak selama dipakai. Yang ditinggalkan kembali ke film.
  function tendSiteMenu() {
    const video = fullscreenVideo();
    if (!video) { closeSiteMenu(); return; }
    if (Date.now() - siteUsedAt > 20000 && document.hasFocus()) focus(video);
    else wakeControls(video);
  }

  function wakeControls(video) {
    const r = video.getBoundingClientRect();
    // Sebagian pemutar mengabaikan gerakan yang letaknya sama dengan sebelumnya.
    const shift = Date.now() / 100 % 20;
    const at = { clientX: r.left + r.width / 2 + shift, clientY: r.top + r.height / 2 + shift };
    const options = { bubbles: true, composed: true, view: window, ...at, screenX: at.clientX, screenY: at.clientY };
    video.dispatchEvent(new PointerEvent('pointermove', { ...options, pointerType: 'mouse' }));
    video.dispatchEvent(new MouseEvent('mouseover', options));
    video.dispatchEvent(new MouseEvent('mousemove', options));
  }

  // Lewati iklan lebih dulu, lalu dialog di tengah, lalu tombol di bilah. Putar dan garis waktu sudah ada di panel.
  function firstSiteButton(video) {
    const v = video.getBoundingClientRect();
    const rank = el => {
      const name = `${el.id} ${el.getAttribute('class') || ''} ${el.getAttribute('aria-label') || ''} ${el.textContent.slice(0, 40)}`;
      if (/skip.?ad|lewati|skip$/i.test(name)) return 0;
      return el.matches(SLIDER) || /\bplay|poster|putar|progress|seek|bar-wrap|current-time/i.test(name) ? 2 : 1;
    };
    const far = r => Math.hypot(r.left + r.width / 2 - v.left - v.width / 2, r.top + r.height / 2 - v.top - v.height / 2);
    const list = candidates(true).filter(({ el, r }) => el !== video && !holds(el, video) && inView(r))
      .map(({ el, r }) => ({ el, rank: rank(el) + (transparent(el) ? 3 : 0), far: far(r) }));
    return (list.sort((a, b) => a.rank - b.rank || a.far - b.far)[0] || {}).el;
  }

  // Gaya dipasang satu per satu, karena banyak situs melarang <style> lewat kebijakan keamanannya.
  function part(parent, look) {
    const el = document.createElement('div');
    for (const name in look) el.style.setProperty(name, look[name]);
    parent.append(el);
    return el;
  }

  function makePanel() {
    const el = makeLayer('panel', {
      left: '0', bottom: '0', width: '100vw', 'max-width': 'none', padding: '9vh 5vw 4vh', border: '0',
      color: '#fff', font: '600 max(3vh,13px) sans-serif', overflow: 'hidden',
      background: 'linear-gradient(transparent,rgba(16,14,23,.92) 32%,rgb(16,14,23))'
    });
    // Tertutup, supaya gaya dan skrip situs tidak menyentuh isinya.
    const inside = el.attachShadow({ mode: 'closed' });
    const status = part(inside, { 'margin-bottom': '2vh', display: 'none' });
    const line = part(inside, { display: 'flex', 'align-items': 'center', gap: '2vw' });
    const at = part(line, { 'min-width': '4.5em' });
    const track = part(line, { flex: '1', height: '1.4vh', 'border-radius': '1vh', background: 'rgba(255,255,255,.28)' });
    const done = part(track, { height: '100%', width: '0', 'border-radius': '1vh', background: '#FFB52E' });
    const total = part(line, { 'min-width': '4.5em', 'text-align': 'right' });
    const row = part(inside, { display: 'flex', 'flex-wrap': 'wrap', gap: '1.6vh .9vw', 'margin-top': '3vh' });
    return { el, status, at, track, done, total, row, chosen: null, timer: 0, ticker: 0 };
  }

  function drawPanel() {
    const video = panelVideo();
    if (!video) { hidePanel(); return; }
    const film = Number.isFinite(video.duration) && video.duration > 0;
    const now = seeking && seeking.video === video ? seeking.target : video.currentTime;
    const live = video.duration === Infinity;
    // Tanpa keterangan, layar hitam tidak bisa dibedakan antara rusak dan masih memuat.
    const status = video.error ? 'Video gagal dimuat. Tekan OK untuk mencoba lagi, atau Back untuk memilih server lain.'
      : !film && !live || !video.paused && video.readyState < 3 ? 'Memuat…' : '';
    panel.status.textContent = status;
    panel.status.style.setProperty('display', status ? 'block' : 'none');
    panel.at.textContent = film ? clock(now) : live ? 'Langsung' : '';
    panel.total.textContent = film ? clock(video.duration) : '';
    panel.track.style.setProperty('visibility', film ? 'visible' : 'hidden');
    panel.track.style.setProperty('outline', panel.chosen ? 'none' : '3px solid #FFB52E');
    panel.track.style.setProperty('outline-offset', '4px');
    panel.done.style.setProperty('width', film ? Math.min(100, now / video.duration * 100) + '%' : '0');
    const buttons = panelButtons(video);
    if (panel.chosen && !buttons.some(b => b.id === panel.chosen)) panel.chosen = buttons[0].id;
    while (panel.row.children.length > buttons.length) panel.row.lastChild.remove();
    while (panel.row.children.length < buttons.length) {
      part(panel.row, { padding: '1.3vh 1.2vw', 'border-radius': '1.6vh', 'white-space': 'nowrap' });
    }
    buttons.forEach((button, i) => {
      const box = panel.row.children[i];
      const on = button.id === panel.chosen;
      if (box.textContent !== button.text) box.textContent = button.text;
      box.style.setProperty('background', on ? '#FFB52E' : 'rgba(255,255,255,.16)');
      box.style.setProperty('color', on ? '#100E17' : '#fff');
    });
  }

  function showPanel() {
    const video = panelVideo();
    if (!video) return;
    if (!panel) panel = makePanel();
    shownVideo = video;
    if (video.controls) {
      plainVideo = video;
      video.controls = false;
    }
    const home = ringHome(video, panel.el);
    if (panel.el.parentNode !== home) home.appendChild(panel.el);
    panel.el.style.setProperty('display', 'block', 'important');
    try {
      if (panel.el.showPopover && !panel.el.matches(':popover-open')) panel.el.showPopover();
    } catch (_) { /* Tetap tampil lewat z-index. */ }
    drawPanel();
    clearInterval(panel.ticker);
    panel.ticker = setInterval(drawPanel, 500);
    clearTimeout(panel.timer);
    panel.timer = setTimeout(restPanel, 5000);
  }

  // Selama dijeda panel tetap tampak, supaya jelas filmnya berhenti dan sampai mana.
  function restPanel() {
    const video = panelVideo();
    if (video && (video.paused && !video.ended || video.error || seeking)) panel.timer = setTimeout(restPanel, 1000);
    else hidePanel();
  }

  function hidePanel() {
    if (!panel) return;
    clearInterval(panel.ticker);
    clearTimeout(panel.timer);
    panel.chosen = null;
    panel.el.style.setProperty('display', 'none', 'important');
    try { if (panel.el.hidePopover) panel.el.hidePopover(); } catch (_) { /* Sudah tertutup. */ }
  }

  // Keluar dari layar penuh atau beralih ke sentuhan: kembalikan kontrol milik situs.
  function dropPanel() {
    hidePanel();
    closeSiteMenu();
    inline = null;
    if (plainVideo) plainVideo.controls = true;
    plainVideo = null;
  }

  function panelKey(video, dir, held) {
    const buttons = panelButtons(video);
    const at = panel ? buttons.findIndex(b => b.id === panel.chosen) : -1;
    showPanel();
    if (at < 0) {
      if (dir === 'left' || dir === 'right') skip(video, dir === 'right', held);
      else if (dir === 'down') panel.chosen = buttons[0].id;
      else if (dir === 'up' && video === inline) {
        leaveInline();
        move('up', video);
        return;
      } else if (!dir && !held) togglePlay(video);
    } else if (dir === 'left' || dir === 'right') {
      // Berputar, supaya "Menu situs" di ujung kanan cukup sekali Kiri dari tombol pertama.
      panel.chosen = buttons[(at + (dir === 'right' ? 1 : -1) + buttons.length) % buttons.length].id;
    } else if (dir === 'up') panel.chosen = null;
    else if (!dir && (!held || buttons[at].hold)) buttons[at].run(held);
    // Tombol "Menu situs" menutup panelnya sendiri.
    if (!siteMenu) drawPanel();
  }

  function useRemote(on) {
    if (remote === on) return;
    if (!on) dropPanel();
    remote = on;
    clearInterval(ringTimer);
    // Halaman bisa bergeser sendiri, misalnya korsel atau gambar yang baru dimuat.
    if (on) ringTimer = setInterval(drawRing, 200, false);
    drawRing(true);
  }

  // Video latar yang berputar sendiri tanpa suara bukan tontonan.
  function decorative(video) {
    // Tontonan yang dibisukan dari panel tetap tontonan.
    return video !== shownVideo && video.loop && video.muted && !video.controls;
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
    if (siteMenu && transparent(el) && !(current() && transparent(current()))) return false;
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
    // Sisa beberapa piksel, biasa di iframe pemutar, tidak dihitung supaya satu tekanan tidak terbuang.
    const room = e => (dir === 'up' ? e.scrollTop > 12 : e.scrollTop + e.clientHeight < e.scrollHeight - 12);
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
    if (siteMenu && el === fullscreenVideo()) {
      closeSiteMenu();
      showPanel();
    }
    if (siteMenu) lift(el);
    hideOwnOutline(el);
    note(el);
    el.focus({ preventScroll: true });
    if (el.tagName === 'IFRAME') el.contentWindow.postMessage({ type: ENTER_MESSAGE }, '*');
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
    if (result) result.then(() => { if (box !== video) setTimeout(fillScreen, 300, video, box); }, () => playInline(video));
    else setTimeout(playInline, 300, video);
    const playing = video.play();
    if (playing) playing.catch(() => {});
  }

  // Wadah seukuran videonya, supaya subtitle dan tombol buatan situs ikut tampil di layar penuh.
  function playerBox(video) {
    const v = video.getBoundingClientRect();
    let box = video;
    for (let e = parentOf(video); e && e !== document.body && e !== document.documentElement; e = parentOf(e)) {
      // Slot dan sejenisnya tidak punya kotak sendiri.
      if (getComputedStyle(e).display === 'contents') continue;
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

  function clock(seconds) {
    const t = Math.floor(seconds);
    const two = n => String(n).padStart(2, '0');
    return (t >= 3600 ? Math.floor(t / 3600) + ':' + two(Math.floor(t / 60) % 60) : Math.floor(t / 60)) + ':' + two(t % 60);
  }

  // Menahan tombol mempercepat langkahnya. Video baru melompat setelah tombol berhenti ditekan,
  // karena setiap lompatan memuat ulang film dan itu lambat di TV.
  function skip(video, forward, held) {
    if (!Number.isFinite(video.duration)) return;
    const now = Date.now();
    if (!seeking || seeking.video !== video) seeking = { video, target: video.currentTime, start: now, last: 0 };
    if (!held) seeking.start = now;
    // Dihitung dari lamanya ditahan, karena tiap remote mengulang tombol dengan kecepatan berbeda.
    if (!held || now - seeking.last >= 100) {
      const step = now - seeking.start < 1500 ? 10 : now - seeking.start < 4000 ? 30 : 60;
      // Kebablasan ke kanan jangan sampai menamatkan film dan memulai episode berikutnya.
      const end = video.duration >= 300 ? Math.max(video.duration - 5, video.currentTime) : video.duration;
      seeking.target = Math.min(end, Math.max(0, seeking.target + (forward ? step : -step)));
      seeking.last = now;
    }
    if (panelVideo() === video) showPanel();
    else showLabel(`${forward ? '▶▶' : '◀◀'}  ${clock(seeking.target)} / ${clock(video.duration)}`, video);
    // Remote baru mengulang tombol yang ditahan setelah sekitar setengah detik, jadi jangan melompat sebelum itu.
    jumpIn(1000);
  }

  function jumpIn(delay) {
    if (!seeking) return;
    clearTimeout(seeking.timer);
    seeking.timer = setTimeout(() => {
      seeking.video.currentTime = seeking.target;
      seeking = null;
    }, delay);
  }

  const SLIDER = 'input[type=range],[role=slider]';

  // Garis waktu dan volume pemutar, buatan browser maupun situs. Slider lain bukan urusan film.
  function playerSlider(el) {
    if (!el || !el.matches(SLIDER)) return null;
    const video = fullscreenVideo() || mainVideo(document);
    if (!video) return null;
    const r = rectOf(el);
    const v = video.getBoundingClientRect();
    // Slider yang jauh dari videonya, misalnya penyaring harga, bukan milik pemutar.
    if (r.bottom < v.top - 20 || r.top > v.bottom + 80 || r.right < v.left || r.left > v.right) return null;
    // Nama elemennya sendiri lebih dipercaya daripada nama wadahnya.
    for (let e = el, i = 0; e && i < 3; e = parentOf(e), i++) {
      if (e !== el && e.contains(video)) break;
      const name = `${e.id} ${e.getAttribute('class') || ''} ${e.getAttribute('aria-label') || ''} ${e.title || ''}`;
      const seek = /seek|time|progress|scrub|durasi|waktu|posisi/i.test(name);
      const volume = /vol|suara|sound/i.test(name);
      if (volume !== seek) return volume ? { video, volume } : Number.isFinite(video.duration) ? { video, volume } : null;
    }
    return r.width > v.width * 0.4 && Number.isFinite(video.duration) ? { video, volume: false } : null;
  }

  function slide({ video, volume }, forward, held) {
    if (!volume) { skip(video, forward, held); return; }
    video.volume = Math.min(1, Math.max(0, Math.round((video.volume + (forward ? 0.05 : -0.05)) * 100) / 100));
    video.muted = false;
    showLabel(`Suara ${Math.round(video.volume * 100)}%`, video);
  }

  // Memilih film begitu fokus masuk ke iframe pemutar, juga bila yang tampak baru sampulnya.
  function enterPlayer() {
    if (current() || document.documentElement.scrollHeight > innerHeight * 1.5) return;
    const big = el => { const r = el.getBoundingClientRect(); return r.width * r.height > innerWidth * innerHeight * 0.4; };
    const video = mainVideo(document);
    const frame = rootsIn(document).flatMap(r => [...r.querySelectorAll('iframe')]).find(big);
    if (video && big(video)) focus(video);
    else if (frame) focus(frame);
    else {
      const hit = elementAt(innerWidth / 2, innerHeight / 2);
      if (hit && hit !== document.body && hit !== document.documentElement) focus(hit.closest(FOCUSABLE) || hit);
    }
  }

  // Tombol putar, jeda, dan maju/mundur di remote. Video bisa berada di iframe lain daripada fokusnya.
  function onMedia(key, fromKey, held) {
    const video = fullscreenVideo() || mainVideo(document);
    if (video) {
      if (key === 'MediaRewind' || key === 'MediaFastForward') skip(video, key !== 'MediaRewind', held);
      else if (key === 'MediaPlay' || (key === 'MediaPlayPause' && video.paused)) video.play().catch(() => {});
      else video.pause();
      if (panelVideo() === video) showPanel();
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
      if (!event.repeat || /Rewind|Forward/.test(event.key)) onMedia(event.key, true, event.repeat);
      swallow(event);
      return;
    }
    const dir = ARROWS[event.key];
    const ok = event.key === 'Enter';
    if (!dir && !ok) return;
    let el = current();
    // Enter dari papan ketik HP: biarkan situs mengirim pencarian atau membuat baris baru.
    if (ok && remote === false && el && el.matches(TEXT)) return;
    useRemote(true);

    siteUsedAt = Date.now();
    if (siteMenu && siteOpening) {
      swallow(event);
      return;
    }
    // Tombol situs yang tadi dipakai sudah hilang, misalnya dialog yang ditutup.
    if (siteMenu && (!el || el === fullscreenVideo() || !inView(rectOf(el)) || rectOf(el).width < 1)) {
      const video = fullscreenVideo();
      if (video) focus(video);
      else closeSiteMenu();
      el = current();
    }
    const watched = panelVideo();
    if (watched && !(el && el.matches(TEXT))) {
      panelKey(watched, dir, event.repeat);
      swallow(event);
      return;
    }
    if (typing && typing === el) {
      if (el.matches(SLIDER)) {
        // OK sekali untuk menggeser dengan tombol arah, OK lagi untuk selesai.
        if (!ok) return;
        typing = null;
        swallow(event);
        return;
      }
      if (ok || dir === 'left' || dir === 'right') return;
    }
    const slider = (ok || dir === 'left' || dir === 'right') && playerSlider(el);
    if (slider) {
      // OK pada garis waktu tidak diteruskan: klik buatan tanpa letak akan melempar film ke awal.
      if (dir) slide(slider, dir === 'right', event.repeat);
      else if (!event.repeat && !slider.volume) showLabel(`◀  ${clock(slider.video.currentTime)} / ${clock(slider.video.duration)}  ▶`, slider.video);
      swallow(event);
      return;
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
        skip(video, dir === 'right', event.repeat);
      } else if (deepFullscreen() !== video) move(dir, video);
    } else if (dir) {
      move(dir, el);
    } else if (!el) {
      if (window === top) return;
      enterPlayer();
      if (!current()) return;
      press(current());
    } else if (el.matches(TEXT)) {
      const mode = siteInputMode.get(el);
      siteInputMode.delete(el);
      if (mode) el.setAttribute('inputmode', mode);
      else el.removeAttribute('inputmode');
      el.blur();
      el.focus();
      typing = el; // Setelah focus(), karena blur() mengosongkannya.
    } else if (el.matches(SLIDER)) {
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
    // Beri waktu untuk tekanan berikutnya, supaya beberapa tekanan cepat menjadi satu lompatan.
    if (/^(Arrow(Left|Right)|Enter|MediaRewind|MediaFastForward)$/.test(event.key)) jumpIn(500);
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
    if (!video) dropPanel();
    if (video && remote) {
      focus(video);
      showPanel();
    }
    drawRing(true);
  }

  function onVideoError(event) {
    if (event.target.tagName === 'VIDEO' && event.target === panelVideo()) showPanel();
  }

  function onPlayState() {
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
    if (data && data.type === ENTER_MESSAGE && event.source === parent && window !== top) {
      event.stopImmediatePropagation();
      useRemote(true);
      if (inline) leaveInline();
      enterPlayer();
      wasQuiet = null;
      drawRing(true);
      return;
    }
    if (data && data.type === QUIET_MESSAGE) {
      event.stopImmediatePropagation();
      quietFrames.set(event.source, data.state);
      drawRing(true);
      // Isi iframe yang sedang dipilih baru saja diganti, misalnya setelah pindah server.
      const frame = data.loaded && remote && current();
      if (frame && frame.tagName === 'IFRAME' && frame.contentWindow === event.source) {
        event.source.postMessage({ type: ENTER_MESSAGE }, '*');
      }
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

  // --- Film yang mati karena internet putus. Pemutar situs sering menyerah dan tidak mencoba lagi. ---

  const RETRY_KEY = 'movie24-dimuat-ulang';
  const PLAY_KEY = 'movie24-putar-lagi';
  let film = null;
  let checking = false;

  function watchFilm() {
    const now = Date.now();
    if (document.hidden) {
      // Aplikasi di latar belakang: film berhenti dengan wajar.
      film = null;
      return;
    }
    const almostOver = video => Number.isFinite(video.duration) && video.currentTime > video.duration * 0.95;
    if (!film || !film.video.isConnected) {
      const video = mainVideo(document);
      film = video && !video.paused && video.duration >= 300 && video.currentTime > 0 && !almostOver(video) ? { video, state: '', since: now } : null;
      return;
    }
    const { video } = film;
    if (almostOver(video)) {
      // Setelah tamat, situs wajar mengosongkan videonya.
      film = null;
      return;
    }
    const buffered = video.buffered.length ? video.buffered.end(video.buffered.length - 1) : 0;
    const state = [video.currentTime, buffered, video.readyState, video.paused].join();
    if (state !== film.state) {
      film.state = state;
      film.since = now;
    }
    const gone = video.error || video.readyState === 0;
    if (!gone && (video.paused || video.ended)) return;
    // Yang lambat tetapi masih memuat dibiarkan; pemutar yang baik pulih sendiri.
    if (now - film.since < (gone ? 10000 : 40000) || checking || !usable(video) || !video.getBoundingClientRect().width) return;
    checking = true;
    // Dimuat ulang hanya setelah situsnya terbukti bisa dihubungi lagi.
    fetch(location.href, { method: 'HEAD', cache: 'no-store' }).then(() => {
      if (now - Number(sessionStorage.getItem(RETRY_KEY) || 0) < 60000) return;
      sessionStorage.setItem(RETRY_KEY, String(now));
      sessionStorage.setItem(PLAY_KEY, '1');
      location.reload();
    }).catch(() => {}).finally(() => { checking = false; });
  }

  function reloadPlayer() {
    try { sessionStorage.setItem(PLAY_KEY, '1'); } catch (_) { /* Situs melarang penyimpanan; diputar manual. */ }
    location.reload();
  }

  // Setelah dimuat ulang seperti di atas, film diputar lagi tanpa menunggu tombol.
  function playAgain() {
    let waiting = 0;
    try {
      if (!sessionStorage.getItem(PLAY_KEY)) return;
      sessionStorage.removeItem(PLAY_KEY);
    } catch (_) { return; }
    const timer = setInterval(() => {
      const video = mainVideo(document);
      if (video && !video.paused || document.hidden || ++waiting > 60) clearInterval(timer);
      else if (video && video.currentSrc) video.play().catch(() => {});
      else if (waiting === 5 && window !== top) {
        const cover = elementAt(innerWidth / 2, innerHeight / 2);
        if (cover && cover !== document.body && !cover.closest('a[href]')) press(cover);
      }
    }, 1000);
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
    // Posisi baru langsung dicatat, supaya tidak hilang bila server diganti sesudah digeser.
    addEventListener('seeked', reportWatching, true);
    addEventListener('error', onVideoError, true);
    addEventListener('playing', onPlayState, true);
    addEventListener('pause', onPlayState, true);
  }

  // Pemutar HLS menyimpan semua bagian yang sudah ditonton sampai batas browser (sekitar 150 MB), dan di TV itu
  // cukup untuk membuat Android mematikan aplikasi. Yang sudah lewat dibuang, tepat sebelum bagian baru dimasukkan:
  // bagi pemutar, itu hanya terlihat sebagai pemasukan yang sedikit lebih lama.
  // Diganti menjadi true oleh aplikasi di perangkat ber-RAM kecil.
  const SMALL_MEMORY = false;
  const KEEP_BEHIND = SMALL_MEMORY ? 10 : 20;
  const MAX_BYTES = 36e6; // Hanya bila SMALL_MEMORY: dua menit lebih film 2 Mbps, tiga perempat menit film 6 Mbps.
  const MIN_AHEAD = 15; // Sebanyak ini selalu boleh disimpan, seberapa pun besarnya.

  function trimWatched() {
    if (!window.SourceBuffer || !window.MediaSource) return;
    const addresses = new WeakMap();
    const owners = new WeakMap();
    const { appendBuffer, remove, abort } = SourceBuffer.prototype;
    const addSourceBuffer = MediaSource.prototype.addSourceBuffer;
    const createObjectURL = URL.createObjectURL;
    const seenBy = new WeakMap();
    const waiting = new WeakMap(); // Pemasukan yang menunggu pembuangan selesai.

    URL.createObjectURL = function (thing) {
      const address = createObjectURL.apply(this, arguments);
      if (thing instanceof MediaSource) addresses.set(thing, address);
      return address;
    };
    MediaSource.prototype.addSourceBuffer = function () {
      const buffer = addSourceBuffer.apply(this, arguments);
      owners.set(buffer, this);
      const quiet = event => {
        const data = waiting.get(buffer);
        if (!data) return;
        event.stopImmediatePropagation();
        if (event.type !== 'updateend') return;
        waiting.delete(buffer);
        try {
          appendBuffer.call(buffer, data);
        } catch (_) {
          buffer.dispatchEvent(new Event('error'));
          buffer.dispatchEvent(new Event('updateend'));
        }
      };
      // Dipasang sebelum pendengar milik pemutar, jadi kejadian pembuangan tidak sampai ke sana.
      ['update', 'updateend'].forEach(type => buffer.addEventListener(type, quiet, true));
      return buffer;
    };

    function videoOf(source) {
      const address = addresses.get(source);
      return rootsIn(document).flatMap(root => [...root.querySelectorAll('video')])
        .find(v => v.srcObject === source || address && v.currentSrc === address);
    }

    // Byte per detik film di buffer ini, dari yang sudah dimasukkan. Nol selama belum cukup data.
    function rateOf(buffer, size, length) {
      const seen = seenBy.get(buffer) || { bytes: 0, seconds: 0, length: 0, last: 0 };
      if (length > seen.length) {
        seen.bytes += seen.last;
        seen.seconds += length - seen.length;
      }
      seen.last = size;
      seen.length = length;
      // Mutu film bisa berubah, jadi yang lama makin tidak dihitung.
      if (seen.seconds > 120) { seen.bytes /= 2; seen.seconds /= 2; }
      seenBy.set(buffer, seen);
      return seen.seconds > 4 ? seen.bytes / seen.seconds : 0;
    }

    // Rentang yang perlu dibuang sebelum data baru dimasukkan, atau null.
    // Melempar QuotaExceededError bila jatahnya penuh; semua pemutar mengenalnya dari batas milik browser sendiri.
    function toRemove(buffer, size) {
      const source = owners.get(buffer);
      if (!source || source.readyState !== 'open' || buffer.updating) return null;
      const ranges = [];
      for (let i = 0; i < buffer.buffered.length; i++) ranges.push([buffer.buffered.start(i), buffer.buffered.end(i)]);
      const length = ranges.reduce((sum, [from, to]) => sum + to - from, 0);
      const rate = rateOf(buffer, size, length);
      if (!ranges.length) return null;
      const video = videoOf(source);
      if (!video || video.error || !Number.isFinite(video.duration)) return null;
      const now = video.currentTime;
      const full = SMALL_MEMORY && rate * length + size > MAX_BYTES;
      if (!video.seeking && ranges[0][0] < now - KEEP_BEHIND - (full ? 0 : 10)) return [0, now - KEEP_BEHIND];
      if (!full) return null;
      // Sisa dari tempat yang pernah dituju sebelum film digeser.
      const left = ranges.filter(([from]) => from > now + 1).pop();
      const here = ranges.find(([from, to]) => from <= now + 1 && to > now);
      if (left && (!here || left[0] > here[1] + 30)) return left;
      if (here && here[1] - now > MIN_AHEAD) throw new DOMException('Jatah memori video penuh', 'QuotaExceededError');
      return null;
    }

    SourceBuffer.prototype.appendBuffer = function (data) {
      let old = null;
      try { old = toRemove(this, data.byteLength); } catch (error) {
        if (error.name === 'QuotaExceededError') throw error;
        // Buffer sudah dilepas; biarkan aslinya yang melapor.
      }
      if (!old) return appendBuffer.call(this, data);
      // Pemutar boleh memakai ulang datanya segera setelah ini.
      const copy = ArrayBuffer.isView(data) ? data.buffer.slice(data.byteOffset, data.byteOffset + data.byteLength) : data.slice(0);
      remove.call(this, old[0], old[1]);
      waiting.set(this, copy);
    };
    SourceBuffer.prototype.abort = function () {
      // Pembuangan tidak bisa dibatalkan, tetapi pemasukan yang menunggunya bisa.
      if (!waiting.delete(this)) abort.call(this);
    };
  }

  // Simpanan ke depan 1-2 menit supaya internet yang tersendat tidak menghentikan film, dibatasi 45 MB: dua menit
  // untuk kualitas sedang, satu menit untuk kualitas tinggi. Hanya untuk situs yang memasang hls.js secara terbuka;
  // setelan yang ditulis situsnya sendiri tetap menang.
  function bufferAhead() {
    if (window.Hls) return;
    Object.defineProperty(window, 'Hls', {
      configurable: true,
      enumerable: true,
      get: () => undefined,
      set(library) {
        Object.defineProperty(window, 'Hls', { configurable: true, enumerable: true, writable: true, value: library });
        try {
          Object.assign(library.DefaultConfig, { maxBufferLength: SMALL_MEMORY ? 35 : 60, maxMaxBufferLength: 120, maxBufferSize: SMALL_MEMORY ? 27e6 : 45e6, backBufferLength: KEEP_BEHIND });
        } catch (_) { /* Bukan hls.js, atau versinya berbeda. */ }
      }
    });
  }

  trimWatched();
  bufferAhead();
  listen();
  setInterval(reportWatching, 20000);
  setInterval(watchFilm, 5000);
  playAgain();
  if (window !== top) {
    parent.postMessage({ type: QUIET_MESSAGE, state: '' }, '*');
    addEventListener('load', () => {
      wasQuiet = null;
      parent.postMessage({ type: QUIET_MESSAGE, state: '', loaded: true }, '*');
    });
  }
  // document.open() menghapus semua pendengar; pemutar di iframe sering ditulis dengan cara ini.
  new MutationObserver(listen).observe(document, { childList: true });
})();
