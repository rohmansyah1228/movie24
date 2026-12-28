// Membaca kartu film di halaman depan situs: tautan ke situs yang sama yang memuat gambar dan judul.
(() => {
  const clean = text => (text || '').replace(/\s+/g, ' ').trim();
  const site = host => host.replace(/^www\./, '');
  const address = value => {
    try {
      const url = new URL(value, location.href);
      return /^https?:$/.test(url.protocol) ? url.href.replace(/^http:/, 'https:') : '';
    } catch (_) { return ''; }
  };

  function pictureOf(link) {
    for (const img of link.querySelectorAll('img')) {
      const box = img.getBoundingClientRect();
      if (box.width && (box.width < 80 || box.height < 45)) continue;
      const lazy = img.dataset.src || img.dataset.original || img.dataset.lazySrc || img.dataset.lazy;
      const source = [...(img.closest('picture')?.querySelectorAll('source') || [])].map(s => s.srcset || s.dataset.srcset).find(Boolean);
      const set = (img.srcset || img.dataset.srcset || source || '').split(/,\s+/)[0].split(' ')[0];
      const url = [lazy, img.currentSrc, img.src, set].find(u => u && !/^(data|blob):/.test(u) && !/\.svg(\?|$)/.test(u));
      if (!url) continue;
      // Ukuran asli hanya berlaku bila gambarnya sendiri yang sudah dimuat, bukan gambar sementara.
      const loaded = url === img.currentSrc && img.naturalWidth >= 50;
      const tall = loaded ? img.naturalHeight > img.naturalWidth * 1.1 : box.height > box.width * 1.1;
      return { url: address(url), alt: clean(img.alt), tall };
    }
    for (const el of link.querySelectorAll('*')) {
      const found = /url\(["']?(https?:[^"')]+)/.exec(getComputedStyle(el).backgroundImage);
      const box = el.getBoundingClientRect();
      if (found && box.width >= 80 && box.height >= 45) return { url: address(found[1]), alt: '', tall: box.height > box.width * 1.1 };
    }
    return null;
  }

  function visible(el) {
    if (!el.getClientRects().length) return false;
    return !el.checkVisibility || el.checkVisibility({ opacityProperty: true, visibilityProperty: true });
  }

  function inMenu(el) {
    for (let e = el; e && e !== document.body; e = e.assignedSlot || e.parentElement || e.getRootNode().host) {
      if (/^(nav|header|footer)$|nav-|-nav|menu/i.test(e.tagName) || /^(navigation|menu|banner)$/.test(e.getAttribute('role') || '') ||
        /(^|[\s_-])(nav|navbar|menu|dropdown|footer)([\s_-]|$)/i.test(e.getAttribute('class') || '')) return true;
    }
    return false;
  }

  // Judul sering berada di tautan lain yang menuju alamat yang sama, di bawah gambarnya.
  function titleOf(link, alt, twins) {
    const heading = link.querySelector('h1,h2,h3,h4,h5,[class*=title i],[class*=name i]');
    const options = [heading?.innerText, link.title, alt, link.getAttribute('aria-label')];
    twins.forEach(twin => options.push(twin.title, twin.innerText));
    options.push(link.innerText);
    return options.map(text => clean((text || '').split('\n').find(line => clean(line).length > 1)))
      .find(text => text.length > 1 && !/^[\d\s.:%+-]+$/.test(text)) || '';
  }

  // Alamat film di satu situs berpola sama, misalnya /play/… ; pola yang jarang biasanya menu atau iklan.
  const pattern = url => new URL(url).pathname.split('/').filter(Boolean).slice(0, -1)
    .filter(part => !/\d{3}/.test(part)).slice(0, 2).join('/');

  const links = new Map();
  const roots = (root, found = []) => {
    found.push(root);
    root.querySelectorAll('*').forEach(el => { if (el.shadowRoot) roots(el.shadowRoot, found); });
    return found;
  };
  roots(document).flatMap(root => [...root.querySelectorAll('a[href]')]).forEach(a => {
    const url = address(a.getAttribute('href')).split('#')[0];
    if (!url || site(new URL(url).host) !== site(location.host) || new URL(url).pathname.length < 3) return;
    if (!links.has(url)) links.set(url, []);
    links.get(url).push(a);
  });
  const films = [];
  for (const [url, group] of links) {
    for (const link of group) {
      const picture = pictureOf(link);
      if (!picture || !picture.url) continue;
      const title = titleOf(link, picture.alt, group.filter(other => other !== link));
      if (title) films.push({ title: title.slice(0, 120), stream: url, poster: picture.url, tall: picture.tall, shown: visible(link) && !inMenu(link) });
      break;
    }
  }
  const count = {};
  films.forEach(film => { const p = pattern(film.stream); count[p] = (count[p] || 0) + 1; });
  const uses = {};
  films.forEach(film => { uses[film.poster] = (uses[film.poster] || 0) + 1; });
  const good = films.filter(film => count[pattern(film.stream)] >= 3 && uses[film.poster] < 3);
  // Gambar di menu yang tertutup bukan bagian dari daftar film.
  const shown = good.filter(film => film.shown);
  return (shown.length >= 4 ? shown : good).slice(0, 40).map(({ title, stream, poster, tall }) => ({ title, stream, poster, tall }));
})()
