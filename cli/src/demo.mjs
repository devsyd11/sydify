// Demo mode for the terminal (SYDIFY_DEMO=1): the made-up music from demo-data.mjs behind the same calls the app uses
// for YouTube Music, VLC, lyrics and album art. For screenshots and trying the keys; nothing here plays real music.
import * as data from './demo-data.mjs';

export const yt = {
  init: async () => ({ signedIn: false }),
  status: () => ({ signedIn: false }),
  signIn: async () => ({ signedIn: false }),
  home: async () => data.home(),
  search: async (q) => data.search(q),
  album: async (id) => data.album(id),
  artist: async (id) => data.artist(id),
  playlist: async (id) => data.playlist(id),
  upNext: async (id) => data.upNext(id),
  plainLyrics: async () => null,
  stream: async () => ({}),
  forgetStream: () => {}
};

// A pretend player: time moves on while "playing"
let playing = null;
let state = 'stopped';
let startedAt = 0;
let offset = 0;
let vol = 70;
const now = () => (state === 'playing' ? offset + (Date.now() - startedAt) / 1000 : offset);

export const audio = {
  start: async () => {},
  play: async (id) => { playing = id; offset = 0; startedAt = Date.now(); state = 'playing'; },
  toggle: async () => { if (state === 'playing') { offset = now(); state = 'paused'; } else if (playing) { startedAt = Date.now(); state = 'playing'; } },
  pause: async () => { offset = now(); state = 'paused'; },
  resume: async () => { startedAt = Date.now(); state = 'playing'; },
  stop: async () => { state = 'stopped'; },
  seek: async (s) => { offset = Math.max(0, s); startedAt = Date.now(); },
  setVolume: async (v) => { vol = v; },
  status: async () => ({ state, time: Math.floor(now()), length: playing ? data.seconds(playing) : 0, volume: vol }),
  shutdown: () => {}
};

export async function lyrics(song) {
  const { synced } = data.lyrics(song);
  const lines = synced.split('\n').map((l) => {
    const m = /^\[(\d+):(\d+(?:\.\d+)?)\]\s*(.*)$/.exec(l);
    return m ? { t: parseInt(m[1], 10) * 60 + parseFloat(m[2]), text: m[3] } : null;
  }).filter(Boolean);
  return { lines, source: 'Sydify demo' };
}

// Cover art as coloured blocks, drawn from the same shapes as the demo covers
const PALETTE = [['#2F4268', '#3DDBB4'], ['#6B3A5A', '#FFB547'], ['#3A5F4F', '#E8D9A8'], ['#7A4E2D', '#F2C38B'], ['#34406B', '#9FB4FF'], ['#5A2E3E', '#FF8A7A'], ['#2D5966', '#BDEFE2'], ['#5C5A2A', '#F2F4F8']];
const hex = (h) => [1, 3, 5].map((i) => parseInt(h.slice(i, i + 2), 16));

export async function art(thumb, cols, rows) {
  const title = decodeURIComponent(String(thumb || '')).match(/cx="(\d+)" cy="(\d+)" r="(\d+)" fill="(#[0-9A-Fa-f]{6})"/);
  const bgm = decodeURIComponent(String(thumb || '')).match(/<rect width="100" height="100" fill="(#[0-9A-Fa-f]{6})"/);
  const bg = hex(bgm ? bgm[1] : PALETTE[0][0]);
  const fg = hex(title ? title[4] : PALETTE[0][1]);
  const cx = title ? +title[1] : 60;
  const cy = title ? +title[2] : 60;
  const r = title ? +title[3] : 30;
  const white = [242, 244, 248];
  const px = (x, y) => {
    const u = (x / cols) * 100;
    const v = (y / (rows * 2)) * 100;
    if (Math.hypot(u - cx, v - cy) < r) return fg;
    const ring = Math.hypot(u - 80, v - 80);
    if (ring > 6 && ring < 10) return white;
    if (v > 77 && v < 82 && u > 12 && u < 40) return white;
    return bg;
  };
  const out = [];
  for (let y = 0; y < rows; y++) {
    const row = [];
    for (let x = 0; x < cols; x++) row.push([px(x, y * 2), px(x, y * 2 + 1)]);
    out.push(row);
  }
  return out;
}
