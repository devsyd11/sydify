// Sydify in the terminal: the screens, the player and the keys.
import path from 'node:path';
import * as lib from './library.mjs';
import * as realExtras from './extras.mjs';

// Demo mode (SYDIFY_DEMO=1): made-up music and a pretend player, for screenshots and trying the keys
const DEMO = !!process.env.SYDIFY_DEMO;
const demo = DEMO ? await import('./demo.mjs') : null;
const yt = DEMO ? demo.yt : await import('./yt.mjs');
const audio = DEMO ? demo.audio : await import('./audio.mjs');
const extras = DEMO ? { ...realExtras, lyrics: demo.lyrics, art: demo.art } : realExtras;
import { Screen, C, fit, pad, textWidth, parseKeys } from './screen.mjs';

export const VERSION = '1.0.0';
const TEST = !!process.env.SYDIFY_TEST;

let screen;
let data = lib.read();
const st = {
  tab: 'home',
  focus: 'main', // main | side
  stack: [],
  query: '',
  typing: false,
  sideSel: 0,
  help: false,
  picker: null, // { song, sel, naming, name }
  msg: '',
  msgUntil: 0,
  status: { state: 'stopped', time: 0, length: 0, volume: 70 },
  lyrics: null,
  art: null,
  signedIn: false,
  ready: false,
  muted: false
};

// region Helpers

const artistsOf = (s) => (s.artists || []).map((a) => a.name).filter(Boolean).join(', ') || cleanSub(s.subtitle) || '';
const cleanSub = (s) => String(s || '').split(' • ').filter((x) => !/^(Song|Video|Single|Album|EP|Playlist|Artist)$/i.test(x)).join(' · ');
const fmt = (sec) => {
  sec = Math.max(0, Math.floor(sec || 0));
  const h = Math.floor(sec / 3600);
  const m = Math.floor((sec % 3600) / 60);
  const s = String(sec % 60).padStart(2, '0');
  return h ? `${h}:${String(m).padStart(2, '0')}:${s}` : `${m}:${s}`;
};

function say(msg, ms = 3500) {
  st.msg = msg;
  st.msgUntil = Date.now() + ms;
  draw();
}

const view = () => st.stack[st.stack.length - 1];

// Views are kept as the same object, so results that arrive later show up in place
function prep(v) {
  if (v.sel == null) v.sel = 0;
  if (v.scroll == null) v.scroll = 0;
  return v;
}

function push(v) {
  st.stack.push(prep(v));
  st.focus = 'main';
  draw();
}

function replace(v) {
  st.stack = [prep(v)];
  st.focus = 'main';
  draw();
}

// endregion

// region Player

const P = { queue: [], order: [], pos: -1, shuffle: false, repeat: 'off', source: '', sourceName: '', radioFrom: null, loadingUntil: 0, token: 0, expect: false };
const current = () => (P.pos >= 0 && P.pos < P.order.length ? P.queue[P.order[P.pos]] : null);

function buildOrder(start) {
  P.order = P.queue.map((_, i) => i);
  if (P.shuffle) {
    const rest = P.order.filter((i) => i !== start);
    for (let i = rest.length - 1; i > 0; i--) {
      const j = Math.floor(Math.random() * (i + 1));
      [rest[i], rest[j]] = [rest[j], rest[i]];
    }
    P.order = [start, ...rest];
    P.pos = 0;
  } else P.pos = start;
}

async function load() {
  const s = current();
  const my = ++P.token;
  st.lyrics = null;
  st.art = null;
  if (!s) return draw();
  P.loadingUntil = Date.now() + 8000;
  P.expect = false;
  draw();
  try {
    if (!lib.downloadedFile(s.videoId)) await yt.stream(s.videoId, 'high', true);
    if (my !== P.token) return;
    await audio.play(s.videoId);
    P.expect = true;
    P.loadingUntil = Date.now() + 4000;
    lib.addRecent(s);
    extras.lyrics(s).then((l) => { if (my === P.token) { st.lyrics = l; draw(); } });
    const aw = artSize();
    if (aw) extras.art(s.thumb, aw, Math.floor(aw / 2)).then((a) => { if (my === P.token) { st.art = a; draw(); } });
    if (P.pos >= P.order.length - 2) topUp();
  } catch (e) {
    if (my !== P.token) return;
    P.loadingUntil = 0;
    if (e.code === 'SIGNIN') say('YouTube wants you to sign in to play songs. Quit (q) and run: sydify signin', 9000);
    else {
      say(`Can't play "${s.title}": ${e.message}`);
      setTimeout(() => { if (my === P.token && P.pos < P.order.length - 1) next(); }, 1500);
    }
  }
  draw();
}

async function topUp() {
  const last = P.queue[P.order[P.order.length - 1]];
  if (!last || P.radioFrom === last.videoId || P.repeat !== 'off') return;
  P.radioFrom = last.videoId;
  try {
    const more = await yt.upNext(last.videoId);
    const have = new Set(P.queue.map((s) => s.videoId));
    for (const s of more.filter((x) => !have.has(x.videoId)).slice(0, 25)) {
      P.queue.push(s);
      P.order.push(P.queue.length - 1);
    }
    draw();
  } catch {}
}

function playList(list, i = 0, source = '', name = '') {
  P.queue = list.filter((s) => s && (s.videoId || s.id)).map((s) => ({ ...s, videoId: s.videoId || s.id }));
  if (!P.queue.length) return;
  const startId = list[i]?.videoId || list[i]?.id;
  P.source = source;
  P.sourceName = name;
  P.radioFrom = null;
  buildOrder(Math.max(0, P.queue.findIndex((s) => s.videoId === startId)));
  load();
}

function next(auto) {
  if (!P.order.length) return;
  if (auto && P.repeat === 'one') return load();
  if (P.pos < P.order.length - 1) {
    P.pos++;
    load();
  } else if (P.repeat === 'all') {
    P.pos = 0;
    load();
  } else topUp().then(() => { if (P.pos < P.order.length - 1) { P.pos++; load(); } });
}

function prev() {
  if (st.status.time > 4 || P.pos <= 0) return audio.seek(0).catch(() => {});
  P.pos--;
  load();
}

function addToQueue(song, nextUp) {
  const s = { ...song, videoId: song.videoId || song.id };
  if (!current()) return playList([s], 0);
  P.queue.push(s);
  if (nextUp) P.order.splice(P.pos + 1, 0, P.queue.length - 1);
  else P.order.push(P.queue.length - 1);
  say(nextUp ? `Playing "${s.title}" next` : `Added "${s.title}" to the queue`);
}

function setShuffle(v) {
  P.shuffle = v;
  const cur = P.order[P.pos];
  if (cur != null) {
    if (v) {
      const done = P.order.slice(0, P.pos + 1);
      const rest = P.order.slice(P.pos + 1);
      for (let i = rest.length - 1; i > 0; i--) {
        const j = Math.floor(Math.random() * (i + 1));
        [rest[i], rest[j]] = [rest[j], rest[i]];
      }
      P.order = [...done, ...rest];
    } else {
      P.order = P.queue.map((_, i) => i);
      P.pos = cur;
    }
  }
  say(v ? 'Shuffle on' : 'Shuffle off', 1500);
}

let volume = 70;
async function setVolume(v) {
  volume = Math.max(0, Math.min(100, v));
  st.muted = false;
  await audio.setVolume(volume).catch(() => {});
  draw();
}

let lastState = 'stopped';
async function poll() {
  try {
    st.status = await audio.status();
  } catch {
    return;
  }
  const s = st.status.state;
  if (P.expect && s === 'stopped' && Date.now() > P.loadingUntil && (lastState === 'playing' || st.status.time === 0)) {
    P.expect = false;
    next(true);
  }
  lastState = s;
  draw();
}

// endregion

// region Views

const icon = { song: '♫', album: '◆', playlist: '≡', artist: '●', other: '·' };
const iconColor = { song: C.mint, album: C.amber, playlist: C.dim2, artist: C.mint, other: C.dim };

function rowsFromSections(sections, cap = 10) {
  const rows = [];
  for (const sec of sections) {
    if (!sec.items.length) continue;
    rows.push({ type: 'head', text: sec.title || 'More' });
    const songs = sec.items.filter((x) => x.kind === 'song');
    for (const it of sec.items.slice(0, cap)) rows.push({ type: 'item', it, list: songs, listName: sec.title });
  }
  return rows;
}

async function loadInto(v, fn) {
  v.loading = true;
  draw();
  try {
    Object.assign(v, await fn());
  } catch (e) {
    v.error = e.message;
  }
  v.loading = false;
  draw();
}

function openHome() {
  st.tab = 'home';
  const v = { kind: 'home', title: 'Home' };
  replace(v);
  loadInto(v, async () => {
    const h = await yt.home();
    return { rows: rowsFromSections(h.sections, 8) };
  });
}

function openSearch(start) {
  st.tab = 'search';
  replace({ kind: 'search', title: 'Search', rows: searchStartRows() });
  if (start !== false) st.typing = true;
  draw();
}

function searchStartRows() {
  data = lib.read();
  const rows = [];
  if (data.recentSearches.length) {
    rows.push({ type: 'head', text: 'Recent searches' });
    for (const q of data.recentSearches) rows.push({ type: 'item', it: { kind: 'query', title: q } });
  }
  if (data.recent.length) {
    rows.push({ type: 'head', text: 'Recently played' });
    for (const s of data.recent.slice(0, 10)) rows.push({ type: 'item', it: s, list: data.recent.slice(0, 10), listName: 'Recently played' });
  }
  return rows;
}

function runSearch(q) {
  q = q.trim();
  if (!q) return;
  st.query = q;
  st.typing = false;
  st.tab = 'search';
  lib.addSearch(q);
  const v = { kind: 'results', title: `Search · ${q}` };
  replace(v);
  loadInto(v, async () => {
    const r = await yt.search(q);
    const rows = [];
    if (r.top) rows.push({ type: 'head', text: 'Top result' }, { type: 'item', it: r.top, list: r.top.kind === 'song' ? [r.top] : null });
    if (r.songs.length) {
      rows.push({ type: 'head', text: `Songs · ${r.songs.length}` });
      for (const s of r.songs) rows.push({ type: 'item', it: s, list: r.songs, listName: `Search: ${q}` });
    }
    for (const [key, label] of [['albums', 'Albums'], ['artists', 'Artists'], ['playlists', 'Playlists']]) {
      if (!r[key].length) continue;
      rows.push({ type: 'head', text: label });
      for (const it of r[key].slice(0, 8)) rows.push({ type: 'item', it });
    }
    return { rows, sel: rows.findIndex((x) => x.type === 'item') };
  });
}

function trackRows(tracks, name, source) {
  return tracks.map((it) => ({ type: 'item', it, list: tracks, listName: name, source }));
}

function openItem(it) {
  if (!it) return;
  if (it.kind === 'album') {
    const v = { kind: 'list', title: 'Album', header: it.title };
    push(v);
    loadInto(v, async () => {
      const a = await yt.album(it.id);
      return { header: a.title, sub: `${(a.artists || []).map((x) => x.name).join(', ')} · ${a.subtitle}`, rows: trackRows(a.tracks, a.title, 'album:' + it.id), more: a.sections };
    });
  } else if (it.kind === 'playlist') {
    const v = { kind: 'list', title: 'Playlist', header: it.title };
    push(v);
    loadInto(v, async () => {
      const p = await yt.playlist(it.id);
      return { header: p.title, sub: p.subtitle.replace(/^Playlist • /, '').replace(/ • /g, ' · '), rows: trackRows(p.tracks, p.title, 'playlist:' + it.id) };
    });
  } else if (it.kind === 'artist') {
    const v = { kind: 'list', title: 'Artist', header: it.title };
    push(v);
    loadInto(v, async () => {
      const a = await yt.artist(it.id);
      return { header: a.title || it.title, sub: a.subtitle || 'Artist', rows: rowsFromSections(a.sections, 10) };
    });
  }
}

function openMix(song) {
  const v = { kind: 'list', title: 'Mix', header: `${song.title} mix` };
  push(v);
  loadInto(v, async () => {
    let tracks = await yt.upNext(song.videoId || song.id);
    if (tracks[0]?.videoId !== song.videoId) tracks = [song, ...tracks.filter((t) => t.videoId !== song.videoId)];
    return { sub: `Based on ${song.title} · ${tracks.length} songs`, rows: trackRows(tracks, `${song.title} mix`, 'mix:' + song.videoId) };
  });
}

function sideItems() {
  data = lib.read();
  return [
    { label: 'Liked songs', n: data.liked.length, mark: '♥', markColor: C.mint, open: () => openLocal('liked') },
    ...data.playlists.map((p) => ({ label: p.name, n: p.tracks.length, mark: '≡', open: () => openLocal(p.id) })),
    { gap: true },
    { label: 'Downloads', n: data.downloads.length, mark: '↓', open: () => openLocal('downloads') },
    { label: 'Recently played', n: data.recent.length, mark: '◷', open: () => openLocal('recent') }
  ];
}

function openLocal(which) {
  data = lib.read();
  st.tab = 'library';
  let name;
  let tracks;
  if (which === 'liked') { name = 'Liked songs'; tracks = data.liked; }
  else if (which === 'downloads') { name = 'Downloads'; tracks = data.downloads; }
  else if (which === 'recent') { name = 'Recently played'; tracks = data.recent; }
  else {
    const p = data.playlists.find((x) => x.id === which);
    if (!p) return;
    name = p.name;
    tracks = p.tracks;
  }
  replace({ kind: 'list', title: 'Library', header: name, sub: `${tracks.length} song${tracks.length === 1 ? '' : 's'} · on this PC`, rows: trackRows(tracks, name, 'local:' + which), empty: 'Nothing here yet.' });
}

function openQueue() {
  st.tab = 'queue';
  replace({ kind: 'queue', title: P.sourceName ? `Queue · from ${P.sourceName}` : 'Queue' });
}

function queueRows() {
  return P.order.map((qi, p) => ({ type: 'item', it: P.queue[qi], p, now: p === P.pos }));
}

function activate() {
  const v = view();
  if (!v) return;
  const rows = v.kind === 'queue' ? queueRows() : v.rows || [];
  const r = rows[v.sel];
  if (!r || r.type !== 'item') return;
  const it = r.it;
  if (v.kind === 'queue') {
    P.pos = r.p;
    return load();
  }
  if (it.kind === 'query') return runSearch(it.title);
  if (it.kind === 'song') {
    if (r.list && r.list.length > 1) playList(r.list, r.list.indexOf(it), r.source || '', r.listName || '');
    else {
      P.queue = [];
      playList([it], 0, '', '');
    }
    return;
  }
  openItem(it);
}

function selectedSong() {
  const v = view();
  if (st.focus === 'main' && v) {
    const rows = v.kind === 'queue' ? queueRows() : v.rows || [];
    const r = rows[v.sel];
    if (r?.type === 'item' && r.it.kind === 'song') return r.it;
  }
  return current();
}

function move(d) {
  if (st.picker) {
    const n = (lib.read().playlists.length + 1);
    st.picker.sel = (st.picker.sel + d + n) % n;
    return draw();
  }
  if (st.focus === 'side') {
    const items = sideItems();
    let i = st.sideSel;
    do { i = Math.max(0, Math.min(items.length - 1, i + Math.sign(d))); } while (items[i]?.gap && i > 0 && i < items.length - 1);
    st.sideSel = i;
    return draw();
  }
  const v = view();
  if (!v) return;
  const rows = v.kind === 'queue' ? queueRows() : v.rows || [];
  let i = v.sel;
  const step = Math.sign(d);
  let left = Math.abs(d);
  while (left > 0) {
    let j = i + step;
    while (rows[j] && rows[j].type !== 'item') j += step;
    if (!rows[j]) break;
    i = j;
    left--;
  }
  v.sel = Math.max(0, i);
  draw();
}

// endregion

// region Drawing

function artSize() {
  const w = rightWidth();
  return w ? Math.min(w - 6, 28) : 0;
}
function rightWidth() {
  return screen && screen.cols >= 124 ? 38 : 0;
}

function draw() {
  if (!screen) return;
  const sc = screen;
  sc.clear();
  const W = sc.cols;
  const H = sc.rows;
  if (W < 80 || H < 22) {
    sc.put(2, 1, 'Sydify needs a bigger window (at least 80 × 22).', { fg: C.mint, b: true });
    return sc.flush();
  }
  // Top line
  let x = sc.put(1, 0, '▁▃▅▇', { fg: C.mint, b: true });
  x = sc.put(x + 1, 0, 'sydify', { fg: C.bright, b: true });
  x += 3;
  for (const [key, label, tab] of [['1', 'Home', 'home'], ['2', 'Search', 'search'], ['3', 'Library', 'library'], ['4', 'Queue', 'queue']]) {
    const on = st.tab === tab;
    x = sc.put(x, 0, ` ${key} ${label} `, on ? { fg: C.mint, bg: C.sel, b: true } : { fg: C.dim });
    x += 1;
  }
  const right = `audio vlc · ● ${st.ready ? 'online' : 'connecting'} · ${st.signedIn ? 'signed in' : 'not signed in'}`;
  sc.put(W - textWidth(right) - 1, 0, right, { fg: C.dim });
  sc.put(W - textWidth(right) - 1 + 'audio vlc · '.length, 0, '●', { fg: st.ready ? C.mint : C.amber });

  // Panes
  const top = 2;
  const bottom = H - 5;
  const ph = bottom - top + 1;
  const sideW = 26;
  const rW = rightWidth();
  const mainX = sideW + 1;
  const mainW = W - sideW - (rW ? rW + 1 : 0) - 1;
  drawSide(sc, 0, top, sideW, ph);
  drawMain(sc, mainX, top, mainW, ph);
  if (rW) drawRight(sc, W - rW, top, rW, ph);
  drawPlayer(sc, 0, H - 4, W);
  drawHints(sc, H - 1, W);
  if (st.help) drawHelp(sc);
  if (st.picker) drawPicker(sc);
  sc.flush();
}

function drawSide(sc, x, y, w, h) {
  sc.box(x, y, w, h, 'Library', st.focus === 'side');
  const items = sideItems();
  let yy = y + 1;
  items.forEach((it, i) => {
    if (yy >= y + h - 1) return;
    if (it.gap) { yy++; return; }
    const sel = st.focus === 'side' && i === st.sideSel;
    const style = sel ? { fg: C.mint, bg: C.sel, b: true } : { fg: C.text };
    if (sel) sc.fill(x + 1, yy, w - 2, 1, C.sel);
    sc.put(x + 2, yy, it.mark, { ...style, fg: sel ? C.mint : it.markColor || C.dim });
    sc.put(x + 4, yy, fit(it.label, w - 11), style);
    const n = String(it.n);
    sc.put(x + w - 2 - n.length, yy, n, { ...style, fg: sel ? C.mint : C.dim });
    yy++;
  });
}

function drawMain(sc, x, y, w, h) {
  const v = view();
  const title = st.typing ? 'Search' : v?.title || 'Home';
  sc.box(x, y, w, h, title, st.focus === 'main');
  const inner = { x: x + 2, y: y + 1, w: w - 4, h: h - 2 };
  let cy = inner.y;
  if (!v) return;

  if (v.kind === 'search' || v.kind === 'results' || st.typing) {
    const q = st.typing ? st.query : st.query || '';
    sc.put(inner.x, cy, '/', { fg: C.mint, b: true });
    const ex = sc.put(inner.x + 2, cy, fit(q || (st.typing ? '' : 'press / to search'), inner.w - 4), { fg: q ? C.bright : C.dim, b: !!q });
    if (st.typing) sc.put(ex, cy, '▌', { fg: C.mint });
    cy += 2;
  }

  if (v.kind === 'home' && !v.loading && !v.error) {
    const hr = new Date().getHours();
    const greet = hr < 5 ? 'Good night' : hr < 12 ? 'Good morning' : hr < 18 ? 'Good afternoon' : 'Good evening';
    const gx = sc.put(inner.x, cy, greet, { fg: C.bright, b: true });
    sc.put(gx, cy, '.', { fg: C.mint, b: true });
    cy += 2;
  }
  if (v.header) {
    sc.put(inner.x, cy, fit(v.header, inner.w), { fg: C.bright, b: true });
    cy++;
    if (v.sub) sc.put(inner.x, cy, fit(v.sub, inner.w), { fg: C.dim });
    cy += 2;
  }
  if (v.loading) return sc.put(inner.x, cy, 'Loading…', { fg: C.dim });
  if (v.error) return sc.put(inner.x, cy, fit('Something went wrong: ' + v.error, inner.w), { fg: C.red });

  if (v.kind === 'lyrics') return drawLyrics(sc, inner, cy);
  const rows = v.kind === 'queue' ? queueRows() : v.rows || [];
  if (!rows.length) return sc.put(inner.x, cy, v.kind === 'queue' ? 'The queue is empty. Pick a song to start.' : v.empty || (v.kind === 'search' ? 'Type what you want to hear and press Enter.' : 'Nothing here.'), { fg: C.dim });
  if (v.sel < 0 || rows[v.sel]?.type !== 'item') v.sel = Math.max(0, rows.findIndex((r) => r.type === 'item'));

  const listH = inner.y + inner.h - cy;
  if (v.sel < v.scroll) v.scroll = v.sel;
  if (v.sel >= v.scroll + listH) v.scroll = v.sel - listH + 1;
  if (v.scroll > 0 && rows[v.scroll - 1]?.type === 'head' && v.sel - (v.scroll - 1) < listH) v.scroll--;
  const playingId = current()?.videoId;
  const cols = colLayout(inner.w);
  for (let i = v.scroll; i < rows.length && cy < inner.y + inner.h; i++, cy++) {
    const r = rows[i];
    if (r.type === 'head') {
      const t = r.text + ' ';
      sc.put(inner.x, cy, t, { fg: C.bright, b: true });
      sc.put(inner.x + textWidth(t), cy, '─'.repeat(Math.max(0, inner.w - textWidth(t))), { fg: C.line2 });
      continue;
    }
    const sel = st.focus === 'main' && i === v.sel;
    const it = r.it;
    const isNow = it.videoId && it.videoId === playingId;
    const base = sel ? { fg: C.mint, bg: C.sel, b: true } : { fg: isNow ? C.mint : C.text };
    if (sel) sc.fill(inner.x - 1, cy, inner.w + 2, 1, C.sel);
    const kind = it.kind || 'song';
    let mark = sel ? '▸' : isNow ? '♪' : icon[kind] || '·';
    if (kind === 'query') mark = sel ? '▸' : '◷';
    sc.put(inner.x, cy, mark, { ...base, fg: sel || isNow ? C.mint : iconColor[kind] || C.dim });
    if (kind === 'song') {
      sc.put(inner.x + 2, cy, pad(it.title, cols.title), base);
      sc.put(inner.x + 2 + cols.title + 1, cy, pad(artistsOf(it), cols.artist), { ...base, fg: sel ? C.mint : C.dim2, b: sel });
      if (cols.album) sc.put(inner.x + 2 + cols.title + 1 + cols.artist + 1, cy, pad(it.album?.name || '', cols.album), { ...base, fg: sel ? C.mint : C.dim, b: false });
      const d = it.duration || (it.seconds ? fmt(it.seconds) : '');
      sc.put(inner.x + inner.w - textWidth(d), cy, d, { ...base, fg: sel ? C.mint : C.dim, b: false });
      if (lib.isLiked(data, it)) sc.put(inner.x + inner.w - 8, cy, '♥', { ...base, fg: C.mint });
    } else {
      const t = it.title + '  ';
      sc.put(inner.x + 2, cy, fit(t, inner.w - 2), base);
      sc.put(inner.x + 2 + textWidth(fit(t, inner.w - 2)), cy, fit(cleanSub(it.subtitle), inner.w - 2 - textWidth(t)), { ...base, fg: sel ? C.mint : C.dim, b: false });
    }
  }
}

function colLayout(w) {
  const rest = w - 2 - 8;
  if (w >= 90) return { title: Math.floor(rest * 0.42), artist: Math.floor(rest * 0.28), album: Math.floor(rest * 0.26) };
  return { title: Math.floor(rest * 0.58), artist: Math.floor(rest * 0.38), album: 0 };
}

const MASK = !!process.env.SYDIFY_MASK_LYRICS;
const lyricText = (l, i) => (MASK ? `♪ lyric line ${i + 1}` : l);

function drawLyrics(sc, inner, cy) {
  const s = current();
  if (!s) return sc.put(inner.x, cy, 'Nothing playing.', { fg: C.dim });
  sc.put(inner.x, cy, fit(`${s.title} · ${artistsOf(s)}`, inner.w), { fg: C.bright, b: true });
  cy += 2;
  const L = st.lyrics;
  const h = inner.y + inner.h - cy - 1;
  if (!L) return sc.put(inner.x, cy, 'Loading lyrics…', { fg: C.dim });
  if (L.lines) {
    const idx = extras.lineAt(L.lines, st.status.time);
    const start = Math.max(0, Math.min(idx - Math.floor(h / 3), L.lines.length - h));
    for (let i = start; i < L.lines.length && cy < inner.y + inner.h - 1; i++, cy++) {
      const now = i === idx;
      sc.put(inner.x + (now ? 0 : 2), cy, fit((now ? '▸ ' : '') + lyricText(L.lines[i].text, i), inner.w - 2), { fg: now ? C.mint : i < idx ? '#4A5266' : C.dim2, b: now });
    }
  } else if (L.plain) {
    L.plain.slice(0, h).forEach((t, i) => sc.put(inner.x + 2, cy + i, fit(lyricText(t, i), inner.w - 2), { fg: C.dim2 }));
  } else sc.put(inner.x, cy, L.error ? "Couldn't load lyrics. Check your connection." : 'No lyrics for this song yet.', { fg: C.dim });
  sc.put(inner.x, inner.y + inner.h - 1, fit(`lyrics from ${L.source || '—'} · l to close`, inner.w), { fg: C.dim });
}

function drawRight(sc, x, y, w, h) {
  sc.box(x, y, w, h, 'Now playing', false);
  const s = current();
  const ix = x + 2;
  const iw = w - 4;
  let cy = y + 1;
  if (!s) {
    sc.put(ix, cy + 1, 'Nothing playing yet.', { fg: C.dim });
    sc.put(ix, cy + 2, fit('Pick a song and press Enter.', iw), { fg: C.dim });
    return;
  }
  const aw = artSize();
  const ah = Math.floor(aw / 2);
  const ax = x + Math.floor((w - aw) / 2);
  if (st.art) sc.pixels(ax, cy, st.art);
  else {
    for (let i = 0; i < ah; i++) sc.put(ax, cy + i, '░'.repeat(aw), { fg: C.line2 });
  }
  cy += ah + 1;
  const center = (t, style) => { const f = fit(t, iw); sc.put(x + Math.floor((w - textWidth(f)) / 2), cy, f, style); cy++; };
  center(s.title, { fg: C.bright, b: true });
  center(artistsOf(s), { fg: C.dim });
  if (lib.isLiked(data, s)) center('♥ liked', { fg: C.mint });
  cy++;
  if (cy < y + h - 3) {
    sc.put(ix, cy, '┄'.repeat(iw), { fg: C.line });
    cy++;
    sc.put(ix, cy++, 'Lyrics', { fg: C.dim });
    const L = st.lyrics;
    const room = Math.min(4, y + h - 1 - cy - 5);
    if (!L) sc.put(ix, cy++, 'Loading…', { fg: C.dim });
    else if (L.lines) {
      const idx = extras.lineAt(L.lines, st.status.time);
      const start = Math.max(0, idx - 1);
      for (let i = start; i < start + room && i < L.lines.length; i++) {
        const now = i === idx;
        sc.put(ix, cy++, fit((now ? '▸ ' : '') + lyricText(L.lines[i].text, i), iw), { fg: now ? C.mint : i < idx ? '#4A5266' : C.dim2, b: now });
      }
    } else if (L.plain) {
      L.plain.filter(Boolean).slice(0, room).forEach((t, i) => sc.put(ix, cy++, fit(lyricText(t, i), iw), { fg: C.dim2 }));
    } else sc.put(ix, cy++, 'No lyrics for this song.', { fg: C.dim });
  }
  cy++;
  if (cy < y + h - 3) {
    sc.put(ix, cy, '┄'.repeat(iw), { fg: C.line });
    cy++;
    sc.put(ix, cy++, 'Up next', { fg: C.dim });
    for (let p = P.pos + 1; p < P.order.length && cy < y + h - 1; p++) {
      const t = P.queue[P.order[p]];
      const d = t.duration ? ' · ' + t.duration : '';
      sc.put(ix, cy++, fit(t.title + d, iw), { fg: C.text });
    }
  }
}

function drawPlayer(sc, x, y, w) {
  sc.box(x, y, w, 3, 'Playing', false);
  const s = current();
  const cy = y + 1;
  if (!s) return sc.put(x + 2, cy, 'Nothing playing · press / to search, or Enter on a song', { fg: C.dim });
  const loading = Date.now() < P.loadingUntil && st.status.state !== 'playing';
  const state = loading ? '…' : st.status.state === 'playing' ? '▶' : '❚❚';
  let px = sc.put(x + 2, cy, state, { fg: C.mint, b: true });
  const leftW = Math.min(44, Math.floor(w * 0.34));
  px = sc.put(px + 1, cy, fit(s.title, leftW - 4), { fg: C.bright, b: true });
  const room = leftW - 2 - textWidth(fit(s.title, leftW - 4));
  if (room >= 8) sc.put(px, cy, fit(' · ' + artistsOf(s), room), { fg: C.dim });
  if (lib.isLiked(data, s)) sc.put(x + leftW + 1, cy, '♥', { fg: C.mint });
  const rightTxt = `${P.shuffle ? '⇄' : '⇄'} ${P.repeat === 'one' ? '↻1' : '↻'}  vol `;
  const volBar = 10;
  const rW = textWidth(rightTxt) + volBar + 6;
  const bx = x + leftW + 4;
  const bw = w - leftW - 4 - rW - 4;
  const len = st.status.length || current()?.seconds || 0;
  const t0 = fmt(st.status.time);
  const t1 = fmt(len);
  sc.put(bx, cy, t0, { fg: C.dim });
  const barX = bx + t0.length + 1;
  const barW = Math.max(4, bw - t0.length - t1.length - 2);
  const filled = len ? Math.round((st.status.time / len) * barW) : 0;
  sc.put(barX, cy, '━'.repeat(Math.min(filled, barW)), { fg: C.mint });
  if (filled < barW) {
    sc.put(barX + filled, cy, '●', { fg: C.bright });
    sc.put(barX + filled + 1, cy, '─'.repeat(Math.max(0, barW - filled - 1)), { fg: C.line });
  }
  sc.put(barX + barW + 1, cy, t1, { fg: C.dim });
  let rx = x + w - rW - 2;
  rx = sc.put(rx, cy, '⇄', { fg: P.shuffle ? C.mint : C.dim });
  rx = sc.put(rx + 1, cy, P.repeat === 'one' ? '↻1' : '↻', { fg: P.repeat !== 'off' ? C.mint : C.dim });
  rx = sc.put(rx + 2, cy, 'vol ', { fg: C.dim });
  const v = st.muted ? 0 : volume;
  const on = Math.round((v / 100) * volBar);
  rx = sc.put(rx, cy, '▮'.repeat(on), { fg: C.mint });
  rx = sc.put(rx, cy, '▮'.repeat(volBar - on), { fg: C.line });
  sc.put(rx + 1, cy, st.muted ? 'mute' : `${v}%`, { fg: C.text });
}

function drawHints(sc, y, w) {
  if (st.msg && Date.now() < st.msgUntil) {
    sc.put(1, y, fit(st.msg, w - 2), { fg: C.amber, b: true });
    return;
  }
  const v = view();
  let hints;
  if (st.typing) hints = [['enter', 'search'], ['esc', 'cancel'], ['backspace', 'delete']];
  else if (st.picker) hints = [['↑↓', 'choose'], ['enter', 'add'], ['esc', 'cancel']];
  else if (v?.kind === 'queue') hints = [['↑↓', 'move'], ['enter', 'play'], ['K J', 'reorder'], ['x', 'remove'], ['s', 'shuffle'], ['space', 'play/pause'], ['?', 'help'], ['q', 'quit']];
  else hints = [['space', 'play/pause'], ['n', 'next'], ['p', 'prev'], ['←→', 'seek'], ['/', 'search'], ['l', 'lyrics'], ['f', 'like'], ['d', 'download'], ['+−', 'volume'], ['?', 'help'], ['q', 'quit']];
  let x = 1;
  for (const [k, label] of hints) {
    const need = textWidth(k) + 2 + textWidth(label) + 3;
    if (x + need > w) break;
    x = sc.put(x, y, ` ${k} `, { fg: C.bright, bg: C.key, b: true });
    x = sc.put(x + 1, y, label, { fg: C.dim2 });
    x += 3;
  }
}

function drawHelp(sc) {
  const w = Math.min(96, sc.cols - 4);
  const h = Math.min(22, sc.rows - 2);
  const x = Math.floor((sc.cols - w) / 2);
  const y = Math.floor((sc.rows - h) / 2);
  sc.fill(x, y, w, h, '#10131C');
  sc.box(x, y, w, h, 'Keys', true);
  sc.put(x + 3, y + 2, '▁▃▅▇', { fg: C.mint, b: true, bg: '#10131C' });
  sc.put(x + 8, y + 2, 'sydify', { fg: C.bright, b: true, bg: '#10131C' });
  sc.put(x + 15, y + 2, `${VERSION} · terminal`, { fg: C.dim, bg: '#10131C' });
  sc.put(x + w - 14, y + 2, ' esc ', { fg: C.bright, bg: C.key, b: true });
  sc.put(x + w - 8, y + 2, 'close', { fg: C.dim, bg: '#10131C' });
  const groups = [
    ['Playback', [['space', 'play / pause'], ['n', 'next song'], ['p', 'previous song'], ['← →', 'seek 5 seconds'], ['+ −', 'volume'], ['s', 'shuffle on / off'], ['r', 'repeat off / all / one'], ['m', 'mute']]],
    ['Browse', [['1', 'Home'], ['2', 'Search'], ['3', 'Library'], ['4', 'Queue'], ['/', 'search anywhere'], ['l', 'lyrics'], ['tab', 'switch panel'], ['esc', 'back']]],
    ['Songs', [['↑ ↓', 'move'], ['enter', 'play or open'], ['a', 'add to queue'], ['A', 'play next'], ['f', 'like'], ['d', 'download'], ['P', 'add to a playlist'], ['o', 'open its mix'], ['g', 'go to artist'], ['q', 'quit']]]
  ];
  const colW = Math.floor((w - 6) / 3);
  groups.forEach(([title, keys], gi) => {
    const gx = x + 3 + gi * colW;
    sc.put(gx, y + 4, title, { fg: C.mint, b: true, bg: '#10131C' });
    keys.forEach(([k, t], ki) => {
      if (y + 6 + ki >= y + h - 3) return;
      const kx = sc.put(gx, y + 6 + ki, ` ${k} `, { fg: C.bright, bg: C.key, b: true });
      sc.put(kx + 1, y + 6 + ki, fit(t, colW - (kx - gx) - 2), { fg: C.text, bg: '#10131C' });
    });
  });
  sc.put(x + 3, y + h - 2, fit('Start with sydify, or sydify play "song name". Liked songs and playlists are shared with the Sydify app.', w - 6), { fg: C.dim, bg: '#10131C' });
}

function drawPicker(sc) {
  const lists = lib.read().playlists;
  const w = Math.min(60, sc.cols - 4);
  const h = Math.min(lists.length + 6, sc.rows - 4);
  const x = Math.floor((sc.cols - w) / 2);
  const y = Math.floor((sc.rows - h) / 2);
  sc.fill(x, y, w, h, '#10131C');
  sc.box(x, y, w, h, 'Add to playlist', true);
  sc.put(x + 3, y + 1, fit(st.picker.song.title, w - 6), { fg: C.dim, bg: '#10131C' });
  const entries = ['+ New playlist', ...lists.map((p) => `≡ ${p.name}  (${p.tracks.length})`)];
  entries.forEach((t, i) => {
    if (y + 3 + i >= y + h - 1) return;
    const sel = i === st.picker.sel;
    if (sel) sc.fill(x + 1, y + 3 + i, w - 2, 1, C.sel);
    let label = t;
    if (i === 0 && st.picker.naming) label = `Name: ${st.picker.name}▌`;
    sc.put(x + 3, y + 3 + i, fit(label, w - 6), sel ? { fg: C.mint, bg: C.sel, b: true } : { fg: C.text, bg: '#10131C' });
  });
}

// endregion

// region Keys

async function onKey(k) {
  if (k === 'ctrl-c') return quit();
  if (st.picker) return pickerKey(k);
  if (st.help) {
    if (k === 'esc' || k === '?' || k === 'q') st.help = false;
    return draw();
  }
  if (st.typing) {
    if (k === 'enter') return runSearch(st.query);
    if (k === 'esc') {
      st.typing = false;
      return draw();
    }
    if (k === 'backspace') st.query = [...st.query].slice(0, -1).join('');
    else if ([...k].length === 1 && k >= ' ') st.query += k;
    return draw();
  }
  const v = view();
  switch (k) {
    case 'q': return quit();
    case '?': st.help = true; return draw();
    case ' ': return current() && audio.toggle().catch(() => {});
    case 'n': return next();
    case 'p': return prev();
    case 'right': return current() && audio.seek(st.status.time + 5).catch(() => {});
    case 'left': return current() && audio.seek(Math.max(0, st.status.time - 5)).catch(() => {});
    case '+': case '=': return setVolume(volume + 5);
    case '-': case '_': return setVolume(volume - 5);
    case 'm':
      st.muted = !st.muted;
      await audio.setVolume(st.muted ? 0 : volume).catch(() => {});
      return draw();
    case 's': return setShuffle(!P.shuffle);
    case 'r':
      P.repeat = P.repeat === 'off' ? 'all' : P.repeat === 'all' ? 'one' : 'off';
      return say(`Repeat ${P.repeat}`, 1500);
    case '1': return openHome();
    case '2': case '/':
      if (k === '/' && view()?.kind !== 'search' && view()?.kind !== 'results') replace({ kind: 'search', title: 'Search', rows: searchStartRows() });
      st.tab = 'search';
      st.typing = true;
      st.query = k === '/' ? '' : st.query;
      return draw();
    case '3':
      st.tab = 'library';
      st.focus = 'side';
      return draw();
    case '4': return openQueue();
    case 'l':
      if (v?.kind === 'lyrics') {
        st.stack.pop();
        if (!st.stack.length) openHome();
        return draw();
      }
      return push({ kind: 'lyrics', title: 'Lyrics' });
    case 'tab': case 'backtab':
      st.focus = st.focus === 'side' ? 'main' : 'side';
      return draw();
    case 'esc':
      if (st.stack.length > 1) st.stack.pop();
      st.focus = 'main';
      return draw();
    case 'up': case 'k': return move(-1);
    case 'down': case 'j': return move(1);
    case 'pageup': return move(-10);
    case 'pagedown': return move(10);
    case 'home': if (v) { v.sel = 0; move(1); move(-1); } return;
    case 'end': return move(9999);
    case 'enter':
      if (st.focus === 'side') {
        const it = sideItems()[st.sideSel];
        return it?.open && it.open();
      }
      return activate();
    case 'f': {
      const s = selectedSong();
      if (!s) return;
      const on = lib.toggleLike(s);
      data = lib.read();
      return say(on ? `Liked "${s.title}"` : `Removed "${s.title}" from Liked songs`, 2000);
    }
    case 'd': {
      const s = selectedSong();
      if (!s) return;
      if (lib.downloadedFile(s.videoId)) return say('Already downloaded');
      say(`Downloading "${s.title}"…`, 2500);
      extras.download(s).then(() => say(`Downloaded "${s.title}"`)).catch((e) => say(`Download failed: ${e.message}`));
      return;
    }
    case 'a': { const s = selectedSong(); if (s) addToQueue(s, false); return draw(); }
    case 'A': { const s = selectedSong(); if (s) addToQueue(s, true); return draw(); }
    case 'P': { const s = selectedSong(); if (s) st.picker = { song: s, sel: 0, naming: false, name: '' }; return draw(); }
    case 'o': { const s = selectedSong(); if (s) openMix(s); return; }
    case 'g': {
      const s = selectedSong();
      const a = s?.artists?.find((x) => /^UC/.test(x.id || ''));
      if (a) openItem({ kind: 'artist', id: a.id, title: a.name });
      return;
    }
    case 'x':
      if (v?.kind === 'queue') {
        const r = queueRows()[v.sel];
        if (r && !r.now) {
          P.order.splice(r.p, 1);
          if (r.p < P.pos) P.pos--;
        }
        return draw();
      }
      return;
    case 'K': case 'J':
      if (v?.kind === 'queue') {
        const i = v.sel;
        const j = i + (k === 'K' ? -1 : 1);
        if (j < 0 || j >= P.order.length || i === P.pos || j === P.pos) return;
        [P.order[i], P.order[j]] = [P.order[j], P.order[i]];
        v.sel = j;
        return draw();
      }
      return;
    default:
  }
}

function pickerKey(k) {
  const pk = st.picker;
  if (pk.naming) {
    if (k === 'enter') {
      const name = pk.name.trim() || 'My playlist';
      lib.createPlaylist(name, [pk.song]);
      st.picker = null;
      return say(`Created "${name}" with "${pk.song.title}"`);
    }
    if (k === 'esc') { pk.naming = false; return draw(); }
    if (k === 'backspace') pk.name = [...pk.name].slice(0, -1).join('');
    else if ([...k].length === 1 && k >= ' ') pk.name += k;
    return draw();
  }
  if (k === 'esc') { st.picker = null; return draw(); }
  if (k === 'up' || k === 'k') return move(-1);
  if (k === 'down' || k === 'j') return move(1);
  if (k === 'enter') {
    if (pk.sel === 0) { pk.naming = true; return draw(); }
    const p = lib.read().playlists[pk.sel - 1];
    if (p) lib.addToPlaylist(p.id, pk.song);
    st.picker = null;
    return say(`Added "${pk.song.title}" to ${p?.name}`);
  }
}

// endregion

// region Start and stop

let pollTimer = null;
let quitting = false;

function quit() {
  if (quitting) return;
  quitting = true;
  clearInterval(pollTimer);
  try { audio.stop().catch(() => {}); } catch {}
  audio.shutdown();
  if (!TEST) {
    screen.leave();
    process.stdin.setRawMode?.(false);
  }
  process.exit(0);
}

export async function run({ autoplay } = {}) {
  screen = TEST
    ? new Screen({ write() {} }, { cols: Number(process.env.SYDIFY_COLS) || 150, rows: Number(process.env.SYDIFY_ROWS) || 42 })
    : new Screen(process.stdout);
  if (!TEST) {
    screen.enter();
    process.stdout.on('resize', () => { screen.resize(); draw(); });
    process.stdin.setRawMode?.(true);
    process.stdin.resume();
    process.stdin.on('data', (d) => { for (const k of parseKeys(d)) onKey(k); });
    process.on('exit', () => { try { audio.shutdown(); } catch {} });
  }
  openHome();
  draw();
  try {
    await yt.init(lib.CLI_DIR, () => {}, path.join(lib.SYDIFY_DIR, 'youtube-credentials.json'));
    st.signedIn = yt.status().signedIn;
  } catch (e) {
    say("Couldn't connect to YouTube Music: " + e.message, 10000);
  }
  try {
    await audio.start();
    await audio.setVolume(TEST ? 0 : volume);
  } catch (e) {
    say(e.message, 15000);
  }
  st.ready = true;
  openHome();
  pollTimer = setInterval(poll, 500);
  if (autoplay) {
    say(`Looking for "${autoplay}"…`, 3000);
    try {
      const r = await yt.search(autoplay);
      const song = r.songs[0] || (r.top?.kind === 'song' ? r.top : null);
      if (song) playList([song], 0);
      else say(`Nothing found for "${autoplay}"`);
    } catch (e) {
      say(e.message);
    }
  }
  return { onKey, screen, st, P, draw, quit, current };
}

export async function signIn() {
  console.log('Connecting to YouTube Music…');
  await yt.init(lib.CLI_DIR, (a) => {
    if (a.state === 'pending') {
      console.log(`\n  1. Open ${a.url} on your PC or phone`);
      console.log(`  2. Enter this code:  ${a.code}\n`);
      console.log('Waiting for you to approve… (Ctrl+C to cancel)');
    } else if (a.state === 'error') console.log('Sign-in error: ' + a.message);
  }, path.join(lib.SYDIFY_DIR, 'youtube-credentials.json'));
  if (yt.status().signedIn) {
    console.log('Already signed in. Your sign-in is shared with the Sydify app.');
    return;
  }
  await yt.signIn();
  console.log('Signed in. Sydify in the terminal and the Sydify app can both use it now.');
}

// endregion

