// What Sydify keeps on this PC: settings, liked songs, your own playlists, recent searches, what you played
// and the downloads list. One JSON file in the app's data folder, written a moment after each change.
import fs from 'node:fs';
import path from 'node:path';

const DEFAULTS = {
  settings: {
    streamQuality: 'high',
    autoUpdate: true,
    downloadQuality: 'high',
    downloadDir: '',
    normalize: true,
    crossfade: 0,
    closeToTray: true,
    startWithWindows: false,
    songPopup: false,
    volume: 0.7
  },
  liked: [],
  playlists: [], // { id, name, description, created, tracks: [] }
  recentSearches: [],
  recent: [], // recently played songs
  downloads: [], // { videoId, title, artists, thumb, file, size, added }
  queue: null // last queue, restored on start
};

let file = null;
let data = structuredClone(DEFAULTS);
let timer = null;

export function load(dir) {
  file = path.join(dir, 'library.json');
  try {
    const saved = JSON.parse(fs.readFileSync(file, 'utf8'));
    data = { ...structuredClone(DEFAULTS), ...saved, settings: { ...DEFAULTS.settings, ...(saved.settings || {}) } };
  } catch {
    data = structuredClone(DEFAULTS);
  }
  return data;
}

export function get() {
  return data;
}

export function save() {
  clearTimeout(timer);
  timer = setTimeout(flush, 300);
}

export function flush() {
  clearTimeout(timer);
  if (!file) return;
  try {
    fs.writeFileSync(file + '.tmp', JSON.stringify(data));
    fs.renameSync(file + '.tmp', file);
  } catch {}
}

export function slim(song) {
  // What a saved song needs: enough to show it and play it again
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

export function toggleLike(song) {
  const id = song.videoId || song.id;
  const i = data.liked.findIndex((s) => s.videoId === id);
  if (i >= 0) data.liked.splice(i, 1);
  else data.liked.unshift({ ...slim(song), added: Date.now() });
  save();
  return i < 0;
}

export function addRecent(song) {
  const s = slim(song);
  data.recent = [s, ...data.recent.filter((x) => x.videoId !== s.videoId)].slice(0, 60);
  save();
}

export function addSearch(q) {
  q = String(q || '').trim();
  if (!q) return;
  data.recentSearches = [q, ...data.recentSearches.filter((x) => x.toLowerCase() !== q.toLowerCase())].slice(0, 12);
  save();
}

export function createPlaylist(name) {
  const p = { id: 'local-' + Date.now().toString(36), name: name || 'My playlist', description: '', created: Date.now(), tracks: [] };
  data.playlists.unshift(p);
  save();
  return p;
}

export function addToPlaylist(id, song) {
  const p = data.playlists.find((x) => x.id === id);
  if (!p) return null;
  const s = slim(song);
  if (!p.tracks.some((t) => t.videoId === s.videoId)) p.tracks.push({ ...s, added: Date.now() });
  save();
  return p;
}

export function removeFromPlaylist(id, videoId) {
  const p = data.playlists.find((x) => x.id === id);
  if (!p) return null;
  p.tracks = p.tracks.filter((t) => t.videoId !== videoId);
  save();
  return p;
}

export function renamePlaylist(id, name) {
  const p = data.playlists.find((x) => x.id === id);
  if (p && name) {
    p.name = name;
    save();
  }
  return p;
}

export function deletePlaylist(id) {
  data.playlists = data.playlists.filter((x) => x.id !== id);
  save();
}
