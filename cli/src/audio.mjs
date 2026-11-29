// Sound for the terminal: a small web server on this PC hands each song to VLC, which plays it with no window.
// The server fetches the song from YouTube in 2 MB pieces (YouTube slows down one long request), or reads a song the
// Sydify app downloaded. VLC is controlled through its built-in web control, on this PC only, with a random password.
import http from 'node:http';
import fs from 'node:fs';
import path from 'node:path';
import crypto from 'node:crypto';
import { spawn } from 'node:child_process';
import * as yt from './yt.mjs';
import * as lib from './library.mjs';

const CHUNK = 2 * 1024 * 1024;

// region Song server

let server = null;
let serverPort = 0;

function rangeOf(header, total) {
  const m = header && /bytes=(\d*)-(\d*)/.exec(header);
  if (!m) return { start: 0, end: total - 1, partial: false };
  let start = m[1] === '' ? 0 : parseInt(m[1], 10);
  let end = m[2] === '' ? total - 1 : Math.min(parseInt(m[2], 10), total - 1);
  if (m[1] === '' && m[2] !== '') {
    start = Math.max(0, total - parseInt(m[2], 10));
    end = total - 1;
  }
  return { start, end, partial: true };
}

async function serve(req, res) {
  const id = decodeURIComponent((req.url.split('/song/')[1] || '').split(/[?#]/)[0]);
  if (!id) {
    res.writeHead(404).end();
    return;
  }
  const local = lib.downloadedFile(id);
  if (local) {
    const total = fs.statSync(local.file).size;
    const r = rangeOf(req.headers.range, total);
    res.writeHead(r.partial ? 206 : 200, {
      'Content-Type': local.mime || 'audio/mp4',
      'Content-Length': r.end - r.start + 1,
      'Content-Range': `bytes ${r.start}-${r.end}/${total}`,
      'Accept-Ranges': 'bytes'
    });
    fs.createReadStream(local.file, { start: r.start, end: r.end }).pipe(res);
    return;
  }
  let s;
  try {
    s = await yt.stream(id, 'high', true);
  } catch (e) {
    res.writeHead(e.code === 'SIGNIN' ? 401 : 404).end(e.message);
    return;
  }
  const total = s.length;
  const r = rangeOf(req.headers.range, total);
  res.writeHead(r.partial ? 206 : 200, {
    'Content-Type': s.mime.split(';')[0],
    'Content-Length': r.end - r.start + 1,
    'Content-Range': `bytes ${r.start}-${r.end}/${total}`,
    'Accept-Ranges': 'bytes'
  });
  let pos = r.start;
  let closed = false;
  req.on('close', () => { closed = true; });
  let url = s.url;
  let retried = false;
  while (pos <= r.end && !closed) {
    const to = Math.min(r.end, pos + CHUNK - 1);
    let up = await fetch(url, { headers: { Range: `bytes=${pos}-${to}`, 'User-Agent': s.userAgent } }).catch(() => null);
    if ((!up || up.status === 403) && !retried) {
      retried = true;
      yt.forgetStream(id);
      try {
        s = await yt.stream(id, 'high', true);
        url = s.url;
      } catch {}
      up = await fetch(url, { headers: { Range: `bytes=${pos}-${to}`, 'User-Agent': s.userAgent } }).catch(() => null);
    }
    if (!up || !up.ok) break;
    const buf = Buffer.from(await up.arrayBuffer());
    if (!buf.length) break;
    pos += buf.length;
    if (!res.write(buf)) await new Promise((ok) => res.once('drain', ok));
  }
  res.end();
}

function startServer() {
  return new Promise((resolve) => {
    server = http.createServer((req, res) => serve(req, res).catch(() => { try { res.end(); } catch {} }));
    server.listen(0, '127.0.0.1', () => {
      serverPort = server.address().port;
      resolve();
    });
  });
}

export function songUrl(videoId) {
  return `http://127.0.0.1:${serverPort}/song/${encodeURIComponent(videoId)}`;
}

// endregion

// region VLC

let vlc = null;
let vlcPort = 0;
const vlcPassword = crypto.randomBytes(12).toString('hex');

export function findVlc() {
  const candidates = [
    process.env.SYDIFY_VLC,
    path.join(process.env.ProgramFiles || 'C:\\Program Files', 'VideoLAN', 'VLC', 'vlc.exe'),
    path.join(process.env['ProgramFiles(x86)'] || 'C:\\Program Files (x86)', 'VideoLAN', 'VLC', 'vlc.exe')
  ].filter(Boolean);
  return candidates.find((p) => fs.existsSync(p)) || null;
}

function freePort() {
  return new Promise((resolve) => {
    const s = http.createServer();
    s.listen(0, '127.0.0.1', () => {
      const p = s.address().port;
      s.close(() => resolve(p));
    });
  });
}

async function command(params) {
  const q = new URLSearchParams(params).toString();
  const r = await fetch(`http://127.0.0.1:${vlcPort}/requests/status.json${q ? '?' + q : ''}`, {
    headers: { Authorization: 'Basic ' + Buffer.from(':' + vlcPassword).toString('base64') }
  });
  if (!r.ok) throw new Error('VLC answered ' + r.status);
  return r.json();
}

export async function start() {
  await startServer();
  const exe = findVlc();
  if (!exe) throw Object.assign(new Error('VLC is not installed. Install it from videolan.org, or set SYDIFY_VLC to vlc.exe.'), { code: 'NOVLC' });
  vlcPort = await freePort();
  vlc = spawn(exe, [
    '-I', 'dummy', '--dummy-quiet',
    '--extraintf', 'http', '--http-host', '127.0.0.1', '--http-port', String(vlcPort), '--http-password', vlcPassword,
    '--no-video', '--quiet', '--no-media-library', '--no-playlist-autostart', '--no-one-instance'
  ], { windowsHide: true, stdio: 'ignore' });
  vlc.on('exit', () => { vlc = null; });
  for (let i = 0; i < 60; i++) {
    try {
      await command({});
      return;
    } catch {
      await new Promise((r) => setTimeout(r, 150));
    }
  }
  throw new Error('VLC did not start');
}

export async function play(videoId) {
  await command({ command: 'pl_empty' });
  await command({ command: 'in_play', input: songUrl(videoId) });
}

export const toggle = () => command({ command: 'pl_pause' });
export const pause = () => command({ command: 'pl_forcepause' });
export const resume = () => command({ command: 'pl_forceresume' });
export const stop = () => command({ command: 'pl_stop' });
export const seek = (seconds) => command({ command: 'seek', val: String(Math.max(0, Math.round(seconds))) });
// VLC's volume: 256 is 100%
export const setVolume = (percent) => command({ command: 'volume', val: String(Math.round(Math.max(0, Math.min(100, percent)) * 2.56)) });

export async function status() {
  const s = await command({});
  return { state: s.state, time: s.time || 0, length: s.length || 0, volume: Math.round((s.volume || 0) / 2.56) };
}

export function shutdown() {
  try { vlc?.kill(); } catch {}
  try { server?.close(); } catch {}
}

// endregion
