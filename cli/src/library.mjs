// The library shared with the Sydify desktop app: liked songs, your playlists, recent searches, recently played and
// the downloads list, in %APPDATA%\Sydify\library.json. The file is read again before each change, so the terminal
// version and the desktop app can both use it.
import fs from 'node:fs';
import path from 'node:path';
import os from 'node:os';

export const SYDIFY_DIR = path.join(process.env.APPDATA || path.join(os.homedir(), '.config'), 'Sydify');
export const CLI_DIR = path.join(process.env.APPDATA || path.join(os.homedir(), '.config'), 'Sydify CLI');
// SYDIFY_LIBRARY points at another library file (demo mode and tests)
const FILE = process.env.SYDIFY_LIBRARY ||
  (process.env.SYDIFY_DEMO ? path.join(CLI_DIR, 'demo-library.json') : path.join(SYDIFY_DIR, 'library.json'));

const EMPTY = { settings: {}, liked: [], playlists: [], recentSearches: [], recent: [], downloads: [] };

export function read() {
  try {
    return { ...EMPTY, ...JSON.parse(fs.readFileSync(FILE, 'utf8')) };
  } catch {
    return structuredClone(EMPTY);
  }
}

function write(data) {
  try {
    fs.mkdirSync(SYDIFY_DIR, { recursive: true });
    fs.writeFileSync(FILE + '.tmp', JSON.stringify(data));
    fs.renameSync(FILE + '.tmp', FILE);
  } catch {}
}

function change(fn) {
  const data = read();
  const out = fn(data);
  write(data);
  return out;
}

export function slim(song) {
  return {
    kind: 'song',
    id: song.videoId || song.id,
    videoId: song.videoId || song.id,
    title: song.title,
    artists: (song.artists || []).map((a) => ({ name: a.name, id: a.id })),
    album: song.album ? { name: song.album.name, id: song.album.id } : null,
    duration: song.duration || '',
    seconds: song.seconds || 0,
    thumb: song.thumb || ''
  };
}

export function isLiked(data, song) {
  const id = song?.videoId || song?.id;
  return !!id && data.liked.some((s) => s.videoId === id);
}

export function toggleLike(song) {
  return change((d) => {
    const id = song.videoId || song.id;
    const i = d.liked.findIndex((s) => s.videoId === id);
    if (i >= 0) {
      d.liked.splice(i, 1);
      return false;
    }
    d.liked.unshift({ ...slim(song), added: Date.now() });
    return true;
  });
}

export function addRecent(song) {
  change((d) => {
    const s = slim(song);
    d.recent = [s, ...d.recent.filter((x) => x.videoId !== s.videoId)].slice(0, 60);
  });
}

export function addSearch(q) {
  q = String(q || '').trim();
  if (!q) return;
  change((d) => {
    d.recentSearches = [q, ...d.recentSearches.filter((x) => x.toLowerCase() !== q.toLowerCase())].slice(0, 12);
  });
}

export function addToPlaylist(id, song) {
  return change((d) => {
    const p = d.playlists.find((x) => x.id === id);
    if (!p) return null;
    const s = slim(song);
    if (!p.tracks.some((t) => t.videoId === s.videoId)) p.tracks.push({ ...s, added: Date.now() });
    return p.name;
  });
}

export function createPlaylist(name, songs = []) {
  return change((d) => {
    const p = { id: 'local-' + Date.now().toString(36), name, description: '', created: Date.now(), tracks: songs.map((s) => ({ ...slim(s), added: Date.now() })) };
    d.playlists.unshift(p);
    return p;
  });
}

export function addDownload(entry) {
  change((d) => {
    d.downloads = [entry, ...d.downloads.filter((x) => x.videoId !== entry.videoId)];
  });
}

export function downloadedFile(videoId) {
  const d = read().downloads.find((x) => x.videoId === videoId);
  return d && d.file && fs.existsSync(d.file) ? d : null;
}
