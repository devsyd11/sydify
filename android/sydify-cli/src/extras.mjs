// Lyrics (LRCLIB first, synced when it has them; YouTube Music's own as a fallback), album art turned into coloured
// half-block characters, and downloads into Music\Sydify (shared with the Sydify app's downloads list).
import fs from 'node:fs';
import path from 'node:path';
import os from 'node:os';
import jpeg from 'jpeg-js';
import * as yt from './yt.mjs';
import * as lib from './library.mjs';

// region Lyrics

const lyricsCache = new Map();

function parseLrc(text) {
  return text.split('\n').map((line) => {
    const m = /^\[(\d+):(\d+(?:\.\d+)?)\](.*)$/.exec(line.trim());
    return m ? { t: parseInt(m[1], 10) * 60 + parseFloat(m[2]), text: m[3].trim() } : null;
  }).filter((x) => x && x.text);
}

async function fetchLyrics(song) {
  const artist = (song.artists || [])[0]?.name || '';
  const title = song.title.replace(/\s*[([].*?(feat|ft\.|with|official|lyric|video|audio|remaster).*?[)\]]/gi, '').trim();
  const q = new URLSearchParams({ track_name: title, artist_name: artist });
  if (song.album?.name) q.set('album_name', song.album.name);
  if (song.seconds) q.set('duration', String(song.seconds));
  const headers = { 'User-Agent': 'Sydify terminal 1.0.0 (https://github.com/devsyd11/sydtube)' };
  try {
    let r = await fetch('https://lrclib.net/api/get?' + q, { headers });
    let data = r.ok ? await r.json() : null;
    if (!data || (!data.syncedLyrics && !data.plainLyrics)) {
      r = await fetch('https://lrclib.net/api/search?' + new URLSearchParams({ track_name: title, artist_name: artist }), { headers });
      const list = r.ok ? await r.json() : [];
      data = (list || []).find((x) => x.syncedLyrics) || (list || [])[0] || null;
    }
    if (data?.syncedLyrics) {
      const lines = parseLrc(data.syncedLyrics);
      if (lines.length) return { lines, source: 'LRCLIB' };
    }
    if (data?.plainLyrics) return { plain: data.plainLyrics.split('\n'), source: 'LRCLIB' };
  } catch {}
  const p = await yt.plainLyrics(song.videoId || song.id);
  if (p?.text) return { plain: p.text.split('\n'), source: 'YouTube Music' };
  return { none: true };
}

export function lyrics(song) {
  const id = song?.videoId || song?.id;
  if (!id) return Promise.resolve({ none: true });
  if (!lyricsCache.has(id)) {
    const p = fetchLyrics(song).catch(() => {
      lyricsCache.delete(id);
      return { error: true };
    });
    lyricsCache.set(id, p);
  }
  return lyricsCache.get(id);
}

export function lineAt(lines, t) {
  let idx = -1;
  for (let i = 0; i < lines.length; i++) if (lines[i].t <= t + 0.3) idx = i;
  return idx;
}

// endregion

// region Album art as half blocks

const artCache = new Map();

// Returns rows of [top, bottom] RGB pairs, cols wide and rows tall (each row is two pixels high)
export function art(thumb, cols, rows) {
  if (!thumb) return Promise.resolve(null);
  const key = thumb + '|' + cols + 'x' + rows;
  if (!artCache.has(key)) {
    const size = Math.max(cols, rows * 2) * 2;
    const url = thumb.replace(/=w\d+-h\d+[^/]*$/, `=w${size}-h${size}-l90-rj`);
    const p = fetch(url).then((r) => r.arrayBuffer()).then((buf) => {
      const img = jpeg.decode(Buffer.from(buf), { useTArray: true, formatAsRGBA: true });
      const out = [];
      const px = (x, y) => {
        // average the block of source pixels that this terminal pixel covers
        const x0 = Math.floor((x / cols) * img.width), x1 = Math.max(x0 + 1, Math.floor(((x + 1) / cols) * img.width));
        const y0 = Math.floor((y / (rows * 2)) * img.height), y1 = Math.max(y0 + 1, Math.floor(((y + 1) / (rows * 2)) * img.height));
        let r = 0, g = 0, b = 0, n = 0;
        for (let yy = y0; yy < y1; yy++) for (let xx = x0; xx < x1; xx++) {
          const i = (yy * img.width + xx) * 4;
          r += img.data[i]; g += img.data[i + 1]; b += img.data[i + 2]; n++;
        }
        return [Math.round(r / n), Math.round(g / n), Math.round(b / n)];
      };
      for (let y = 0; y < rows; y++) {
        const row = [];
        for (let x = 0; x < cols; x++) row.push([px(x, y * 2), px(x, y * 2 + 1)]);
        out.push(row);
      }
      return out;
    }).catch(() => null);
    artCache.set(key, p);
  }
  return artCache.get(key);
}

// endregion

// region Downloads

function safeName(s) {
  return String(s || 'song').replace(/[<>:"/\\|?*\x00-\x1f]/g, '').replace(/\s+/g, ' ').trim().slice(0, 120) || 'song';
}

export function downloadDir() {
  const s = lib.read().settings || {};
  return s.downloadDir || path.join(os.homedir(), 'Music', 'Sydify');
}

const active = new Map();

export function downloading() {
  return [...active.values()];
}

export async function download(song, onProgress) {
  const id = song.videoId || song.id;
  if (active.has(id) || lib.downloadedFile(id)) return false;
  const job = { song, received: 0, total: 0 };
  active.set(id, job);
  let tmp = null;
  try {
    yt.forgetStream(id);
    const s = await yt.stream(id, 'high', true);
    job.total = s.length;
    const dir = downloadDir();
    fs.mkdirSync(dir, { recursive: true });
    const ext = s.mime.includes('mp4') ? 'm4a' : 'webm';
    const artist = (song.artists || []).map((a) => a.name).join(', ');
    const file = path.join(dir, safeName(`${artist ? artist + ' - ' : ''}${song.title}`) + '.' + ext);
    tmp = file + '.part';
    const out = fs.createWriteStream(tmp);
    let pos = 0;
    while (pos < s.length) {
      const to = Math.min(s.length - 1, pos + 2 * 1024 * 1024 - 1);
      const r = await fetch(s.url, { headers: { Range: `bytes=${pos}-${to}`, 'User-Agent': s.userAgent } });
      if (!r.ok) throw new Error('HTTP ' + r.status);
      const buf = Buffer.from(await r.arrayBuffer());
      if (!buf.length) break;
      await new Promise((ok, bad) => out.write(buf, (e) => (e ? bad(e) : ok())));
      pos += buf.length;
      job.received = pos;
      onProgress?.();
    }
    await new Promise((ok) => out.end(ok));
    fs.renameSync(tmp, file);
    lib.addDownload({ ...lib.slim(song), file, size: pos, mime: s.mime.split(';')[0], added: Date.now() });
    return true;
  } catch (e) {
    if (tmp) try { fs.unlinkSync(tmp); } catch {}
    throw e;
  } finally {
    active.delete(id);
    onProgress?.();
  }
}

// endregion
