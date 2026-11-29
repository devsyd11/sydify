// Small DOM helpers shared by the views. Text from YouTube always goes in as text, never as HTML.
'use strict';

const ICONS = {
  home: 'M3 10.5 12 3l9 7.5V20a1 1 0 0 1-1 1h-5v-6H9v6H4a1 1 0 0 1-1-1z',
  search: 'M11 4a7 7 0 1 0 0 14a7 7 0 1 0 0-14zM20 20l-4-4',
  library: 'M4 4v16M9 4v16M14 4l6 16',
  download: 'M12 4v11M7 10l5 5 5-5M5 20h14',
  settings: 'M12 9a3 3 0 1 0 0 6a3 3 0 1 0 0-6zM12 2.5v3M12 18.5v3M2.5 12h3M18.5 12h3M5.3 5.3l2.1 2.1M16.6 16.6l2.1 2.1M5.3 18.7l2.1-2.1M16.6 7.4l2.1-2.1',
  plus: 'M12 5v14M5 12h14',
  heart: 'M12 20s-7-4.4-7-10a4 4 0 0 1 7-2.6A4 4 0 0 1 19 10c0 5.6-7 10-7 10z',
  shuffle: 'M4 7h3l10 10h3M4 17h3l3-3M14 10l3-3h3M18 4l2 3-2 3M18 14l2 3-2 3',
  repeat: 'M4 11V9a3 3 0 0 1 3-3h12M16 3l3 3-3 3M20 13v2a3 3 0 0 1-3 3H5M8 21l-3-3 3-3',
  lyrics: 'M5 6h14M5 11h14M5 16h9',
  queue: 'M4 6h12M4 11h12M4 16h8M17 14v6l4-3z',
  volume: 'M4 9v6h4l5 4V5L8 9zM16 9a4 4 0 0 1 0 6M18.5 6.5a8 8 0 0 1 0 11',
  mute: 'M4 9v6h4l5 4V5L8 9zM17 9l5 5M22 9l-5 5',
  mini: 'M3 5h18v14H3zM12 12h7v5h-7z',
  expand: 'M9 4H4v5M15 4h5v5M9 20H4v-5M15 20h5v-5',
  collapse: 'M4 9h5V4M20 9h-5V4M4 15h5v5M20 15h-5v5',
  panel: 'M4 5h16v14H4zM14 5v14',
  back: 'M15 5l-7 7 7 7',
  fwd: 'M9 5l7 7-7 7',
  down: 'M6 9l6 6 6-6',
  min: 'M5 12h14',
  max: 'M6 6h12v12H6z',
  restore: 'M8 8h11v11H8zM5 16V5h11',
  close: 'M6 6l12 12M18 6L6 18',
  more: 'M5 12h.01M12 12h.01M19 12h.01',
  clock: 'M12 4a8 8 0 1 0 0 16a8 8 0 1 0 0-16zM12 8v4l3 2',
  check: 'M5 12l5 5 9-10',
  user: 'M12 12a4 4 0 1 0 0-8a4 4 0 1 0 0 8zM4 21a8 8 0 0 1 16 0',
  radio: 'M4 12a8 8 0 0 1 16 0M7.5 12a4.5 4.5 0 0 1 9 0M12 12v.01M12 16v4',
  playnext: 'M4 6h10M4 11h10M4 16h6M15 13l6 4-6 4z',
  addq: 'M4 6h12M4 11h12M4 16h8M18 13v8M14 17h8',
  album: 'M12 3a9 9 0 1 0 0 18a9 9 0 1 0 0-18zM12 9a3 3 0 1 0 0 6a3 3 0 1 0 0-6z',
  trash: 'M5 7h14M10 7V5h4v2M7 7l1 13h8l1-13',
  edit: 'M4 20h4L19 9l-4-4L4 16zM14 6l4 4',
  folder: 'M3 7a2 2 0 0 1 2-2h4l2 2h8a2 2 0 0 1 2 2v8a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2z',
  external: 'M14 4h6v6M20 4l-9 9M18 14v5a1 1 0 0 1-1 1H5a1 1 0 0 1-1-1V7a1 1 0 0 1 1-1h5',
  copy: 'M8 8h12v12H8zM16 8V6a2 2 0 0 0-2-2H6a2 2 0 0 0-2 2v8a2 2 0 0 0 2 2h2',
  music: 'M9 18V5l11-2v13M9 18a3 3 0 1 1-6 0a3 3 0 0 1 6 0zM20 16a3 3 0 1 1-6 0a3 3 0 0 1 6 0z'
};

const SVGNS = 'http://www.w3.org/2000/svg';

function icon(name, filled) {
  const s = document.createElementNS(SVGNS, 'svg');
  s.setAttribute('viewBox', '0 0 24 24');
  s.setAttribute('class', filled ? 'i f' : 'i');
  s.setAttribute('aria-hidden', 'true');
  const p = document.createElementNS(SVGNS, 'path');
  p.setAttribute('d', ICONS[name] || '');
  if (name === 'more') s.style.strokeWidth = '3';
  s.appendChild(p);
  return s;
}

function playIcon() {
  const s = document.createElementNS(SVGNS, 'svg');
  s.setAttribute('viewBox', '0 0 24 24');
  s.setAttribute('class', 'i f');
  s.setAttribute('aria-hidden', 'true');
  const p = document.createElementNS(SVGNS, 'path');
  p.setAttribute('d', 'M8 5.5v13l11-6.5z');
  s.appendChild(p);
  return s;
}

function pauseIcon() {
  const s = document.createElementNS(SVGNS, 'svg');
  s.setAttribute('viewBox', '0 0 24 24');
  s.setAttribute('class', 'i f');
  s.setAttribute('aria-hidden', 'true');
  for (const x of [6, 14]) {
    const r = document.createElementNS(SVGNS, 'rect');
    r.setAttribute('x', x);
    r.setAttribute('y', 5);
    r.setAttribute('width', 4);
    r.setAttribute('height', 14);
    r.setAttribute('rx', 1.2);
    s.appendChild(r);
  }
  return s;
}

function skipIcon(dir) {
  const s = document.createElementNS(SVGNS, 'svg');
  s.setAttribute('viewBox', '0 0 24 24');
  s.setAttribute('class', 'i f');
  s.setAttribute('aria-hidden', 'true');
  const bar = document.createElementNS(SVGNS, 'rect');
  bar.setAttribute('x', dir < 0 ? 5 : 17);
  bar.setAttribute('y', 5);
  bar.setAttribute('width', 2.2);
  bar.setAttribute('height', 14);
  bar.setAttribute('rx', 1);
  const p = document.createElementNS(SVGNS, 'path');
  p.setAttribute('d', dir < 0 ? 'M19 5.5v13L9 12z' : 'M5 5.5v13L15 12z');
  p.setAttribute('stroke', 'currentColor');
  p.setAttribute('stroke-width', '1.4');
  p.setAttribute('stroke-linejoin', 'round');
  s.append(bar, p);
  return s;
}

// h('div.class#id', {attrs, on: {click}}, ...children)
function h(sel, attrs, ...kids) {
  const m = /^([a-z0-9-]+)?((?:[.#][\w-]+)*)$/i.exec(sel) || [];
  const el = document.createElement(m[1] || 'div');
  for (const part of (m[2] || '').match(/[.#][\w-]+/g) || []) {
    if (part[0] === '.') el.classList.add(part.slice(1));
    else el.id = part.slice(1);
  }
  if (attrs && (typeof attrs !== 'object' || attrs instanceof Node || Array.isArray(attrs))) {
    kids.unshift(attrs);
    attrs = null;
  }
  for (const [k, v] of Object.entries(attrs || {})) {
    if (v == null || v === false) continue;
    if (k === 'on') for (const [ev, fn] of Object.entries(v)) el.addEventListener(ev, fn);
    else if (k === 'style' && typeof v === 'object') Object.assign(el.style, v);
    else if (k === 'class') el.className += ' ' + v;
    else if (k === 'text') el.textContent = v;
    else if (k in el && typeof v !== 'string') el[k] = v;
    else el.setAttribute(k, v === true ? '' : v);
  }
  append(el, kids);
  return el;
}

function append(el, kids) {
  for (const k of kids.flat(Infinity)) {
    if (k == null || k === false) continue;
    el.appendChild(k instanceof Node ? k : document.createTextNode(String(k)));
  }
  return el;
}

const COLORS = ['#2F4268', '#6B3A5A', '#3A5F4F', '#7A4E2D', '#34406B', '#5A2E3E', '#2D5966', '#5C5A2A'];
function colorFor(s) {
  let n = 0;
  for (const c of String(s || '')) n = (n * 31 + c.charCodeAt(0)) >>> 0;
  return COLORS[n % COLORS.length];
}

function art(thumb, title, cls, glyph) {
  const box = h('div.art' + (cls ? '.' + cls : ''), { style: { background: colorFor(title) } });
  if (thumb) {
    const img = h('img', { src: thumb, alt: '', loading: 'lazy', referrerpolicy: 'no-referrer', draggable: 'false' });
    img.addEventListener('error', () => img.remove());
    box.appendChild(img);
  } else {
    box.appendChild(h('span.glyph', icon(glyph || 'music')));
  }
  return box;
}

function artistLinks(artists, fallback) {
  return h('span.names', artistParts(artists, fallback));
}

function artistParts(artists, fallback) {
  const list = (artists || []).filter((a) => a && a.name);
  if (!list.length) return [fallback || ''];
  const out = [];
  list.forEach((a, i) => {
    if (i) out.push(', ');
    if (a.id && /^UC/.test(a.id)) {
      out.push(h('a', { text: a.name, on: { click: (e) => { e.stopPropagation(); App.go('artist', a.id); } } }));
    } else out.push(a.name);
  });
  return out;
}

function artistNames(song) {
  return (song.artists || []).map((a) => a.name).filter(Boolean).join(', ') || cleanSub(song.subtitle) || '';
}

function cleanSub(s) {
  return String(s || '').split(' • ').filter((x) => !/^(Song|Video|Single|Album|EP|Playlist|Artist)$/i.test(x)).join(' • ');
}

function songs(n) {
  return `${n} song${n === 1 ? '' : 's'}`;
}

function fmt(sec) {
  if (!isFinite(sec) || sec < 0) sec = 0;
  sec = Math.floor(sec);
  const hh = Math.floor(sec / 3600);
  const m = Math.floor((sec % 3600) / 60);
  const s = String(sec % 60).padStart(2, '0');
  return hh ? `${hh}:${String(m).padStart(2, '0')}:${s}` : `${m}:${s}`;
}

function toast(msg) {
  const t = document.getElementById('toast');
  t.textContent = msg;
  t.classList.add('show');
  clearTimeout(toast.timer);
  toast.timer = setTimeout(() => t.classList.remove('show'), 3200);
}

function loading() {
  return h('div.loading', h('div.spinner', { role: 'status', 'aria-label': 'Loading' }));
}

function errorBox(e, retry) {
  return h('div.empty',
    h('b', 'Something went wrong'),
    h('span', e?.message || String(e)),
    retry && h('button.btn', { on: { click: retry } }, 'Try again'));
}

// region Menus

function closeMenu() {
  const m = document.getElementById('menu');
  if (!m) return;
  m.hidden = true;
  m.replaceChildren();
}

function openMenu(x, y, entries, head) {
  const m = document.getElementById('menu');
  m.replaceChildren();
  if (head) m.appendChild(h('div.mhead', head));
  for (const e of entries) {
    if (!e) continue;
    if (e === '-') {
      m.appendChild(h('hr'));
      continue;
    }
    m.appendChild(h('button', { role: 'menuitem', on: { click: (ev) => { ev.stopPropagation(); if (!e.keep) closeMenu(); e.run(ev); } } }, icon(e.icon || 'music'), e.label));
  }
  m.hidden = false;
  const r = m.getBoundingClientRect();
  m.style.left = Math.min(x, innerWidth - r.width - 8) + 'px';
  m.style.top = Math.min(y, innerHeight - r.height - 8) + 'px';
  m.querySelector('button')?.focus();
}

document.addEventListener('mousedown', (e) => {
  const m = document.getElementById('menu');
  if (m && !m.hidden && !m.contains(e.target)) closeMenu();
});
document.addEventListener('keydown', (e) => {
  if (e.key === 'Escape') closeMenu();
});
window.addEventListener('blur', closeMenu);

function songMenu(song, ev, extra) {
  const x = ev.clientX ?? ev.target.getBoundingClientRect().left;
  const y = ev.clientY ?? ev.target.getBoundingClientRect().bottom;
  const liked = App.isLiked(song);
  const downloaded = App.isDownloaded(song);
  const entries = [
    { icon: 'playnext', label: 'Play next', run: () => { Player.playNext(song); toast('Playing next'); } },
    { icon: 'addq', label: 'Add to queue', run: () => { Player.addToQueue(song); toast('Added to queue'); } },
    { icon: 'radio', label: 'Start radio', run: () => Player.playRadio(song) },
    '-',
    { icon: 'heart', label: liked ? 'Remove from Liked songs' : 'Add to Liked songs', run: () => App.toggleLike(song) },
    { icon: 'plus', label: 'Add to playlist…', run: () => playlistPicker(song, x, y), keep: true },
    downloaded ? null : { icon: 'download', label: 'Download', run: () => App.download(song) },
    '-',
    song.artists?.find((a) => /^UC/.test(a.id || '')) && { icon: 'user', label: 'Go to artist', run: () => App.go('artist', song.artists.find((a) => /^UC/.test(a.id)).id) },
    song.album?.id && { icon: 'album', label: 'Go to album', run: () => App.go('album', song.album.id) },
    ...(extra || [])
  ];
  openMenu(x, y, entries, song.title);
}

function playlistPicker(song, x, y) {
  const lists = App.data.playlists;
  openMenu(x, y, [
    { icon: 'plus', label: 'New playlist', run: () => App.newPlaylist(song) },
    lists.length ? '-' : null,
    ...lists.map((p) => ({ icon: 'music', label: p.name, run: async () => { await syd.store.addToPlaylist(p.id, song); await App.refreshData(); toast(`Added to ${p.name}`); } }))
  ], 'Add to playlist');
}

// endregion

// region Building blocks

function cardFor(it) {
  const playable = it.kind === 'song';
  // A song card opens its mix (the song plus songs like it), as a music app does; the round button plays it
  const open = () => App.open(it);
  const card = h('button.card' + (it.round ? '.round' : ''), {
    title: it.title,
    on: {
      click: open,
      contextmenu: (e) => { e.preventDefault(); if (playable) songMenu(it, e); }
    }
  },
  art(it.thumb, it.title, null, it.kind === 'artist' ? 'user' : 'music'),
  h('span.t', it.title),
  h('span.s', cleanSub(it.subtitle) || artistNames(it)));
  if (it.kind !== 'artist') {
    const p = h('span.hover-play', { role: 'img', 'aria-label': 'Play' }, playIcon());
    p.addEventListener('click', (e) => {
      e.stopPropagation();
      if (playable) Player.playRadio(it);
      else App.playCollection(it);
    });
    card.appendChild(p);
  }
  return card;
}

function shelf(section) {
  const isSongs = section.items.every((x) => x.kind === 'song');
  const head = h('div.sec-head',
    h('div', section.strapline && h('span.strap', section.strapline), h('h2.sec', section.title)));
  if (isSongs && section.layout === 'list') {
    return h('section', head, trackTable(section.items, { compact: true }));
  }
  if (isSongs && section.items.length >= 6 && /quick|picks|start radio/i.test(section.title)) {
    return h('section', head, quickGrid(section.items));
  }
  return h('section', head, h('div.row', section.items.map(cardFor)));
}

function quickGrid(list) {
  return h('div.quick', list.slice(0, 12).map((s, i) => {
    const tile = h('button.qtile', {
      'data-vid': s.videoId,
      title: s.title,
      on: {
        click: () => Player.playList(list, i),
        contextmenu: (e) => { e.preventDefault(); songMenu(s, e); }
      }
    }, art(s.thumb, s.title), h('span.t', s.title, h('span.s', artistNames(s))));
    return tile;
  }));
}

// options: { compact, album, added, playlistId (local, for remove), numbers }
function trackTable(list, opt = {}) {
  // No album names at all (mixes, radio): leave the Album column out instead of showing it empty
  if (opt.album === undefined && !list.some((s) => s.album?.name)) opt = { ...opt, album: false };
  const table = h('table.tracks');
  if (!opt.compact) {
    table.appendChild(h('thead', h('tr',
      h('th.num', '#'),
      h('th', 'Title'),
      opt.album !== false ? h('th', 'Album') : null,
      h('th.dur', { 'aria-label': 'Length' }, icon('clock')),
      h('th.more', h('span.sr', 'Options')))));
  }
  const body = h('tbody');
  list.forEach((s, i) => {
    const play = () => Player.playList(list, i, opt.source, opt.source ? row.closest('.page')?.querySelector('h1')?.textContent || '' : '');
    const moreBtn = h('button.icon-btn.sm', { 'aria-label': 'More options', on: { click: (e) => { e.stopPropagation(); songMenu(s, e, menuExtra(s, opt)); } } }, icon('more'));
    const meta = h('div.meta',
      h('span.tt', s.title),
      h('span.ta', App.isDownloaded(s) ? h('span.dlmark', { title: 'Downloaded' }, icon('download')) : null, artistLinks(s.artists, cleanSub(s.subtitle))));
    const row = h('tr.song', {
      'data-vid': s.videoId,
      on: { contextmenu: (e) => { e.preventDefault(); songMenu(s, e, menuExtra(s, opt)); } }
    },
    h('td.num', h('span.numtxt', opt.numbers === false ? '' : String(s.index || i + 1))),
    h('td', h('div.songcell', opt.noArt ? null : art(s.thumb, s.title), meta)),
    opt.album !== false && !opt.compact ? h('td', h('div.alb', s.album?.id ? h('a', { text: s.album.name, on: { click: (e) => { e.stopPropagation(); App.go('album', s.album.id); } } }) : (s.album?.name || ''))) : null,
    h('td.dur', s.duration || (s.seconds ? fmt(s.seconds) : '')),
    h('td.more', moreBtn));
    row.addEventListener('click', (e) => {
      if (e.target.closest('a,button')) return;
      // One click plays, like a music app; the second click of a double-click is ignored
      if (e.detail <= 1) play();
    });
    body.appendChild(row);
  });
  table.appendChild(body);
  requestAnimationFrame(() => App.markPlaying());
  return table;
}

function menuExtra(s, opt) {
  if (opt.localPlaylist) {
    return ['-', { icon: 'trash', label: 'Remove from this playlist', run: async () => { await syd.store.removeFromPlaylist(opt.localPlaylist, s.videoId); await App.refreshData(); App.reload(); } }];
  }
  if (opt.liked) {
    return [];
  }
  return [];
}

function switchEl(on, label, onChange) {
  const b = h('button.switch', { role: 'switch', 'aria-checked': on ? 'true' : 'false', 'aria-label': label });
  b.addEventListener('click', () => {
    const v = b.getAttribute('aria-checked') !== 'true';
    b.setAttribute('aria-checked', v ? 'true' : 'false');
    onChange(v);
  });
  return b;
}

// endregion
