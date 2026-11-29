// Lyrics for the Now playing screen and the right panel: loaded once per song, synced lines when LRCLIB has them.
'use strict';

const Lyrics = (() => {
  const cache = new Map(); // videoId -> Promise<{ lines?, plain?, source?, none? }>

  function parse(l) {
    if (!l) return { none: true };
    if (l.synced) {
      const lines = l.synced.split('\n').map((line) => {
        const m = /^\[(\d+):(\d+(?:\.\d+)?)\](.*)$/.exec(line.trim());
        return m ? { t: parseInt(m[1], 10) * 60 + parseFloat(m[2]), text: m[3].trim() } : null;
      }).filter((x) => x && x.text);
      if (lines.length) return { lines, source: l.source };
    }
    if (l.text) return { plain: l.text.split('\n'), source: l.source };
    return { none: true };
  }

  function get(song) {
    const id = song?.videoId || song?.id;
    if (!id) return Promise.resolve({ none: true });
    if (!cache.has(id)) {
      const p = syd.yt.lyrics(song).then(parse).catch((e) => {
        cache.delete(id); // a network hiccup: try again next time
        return { error: e?.message || 'error' };
      });
      cache.set(id, p);
    }
    return cache.get(id);
  }

  // Index of the line being sung at time t (seconds), -1 before the first
  function indexAt(lines, t) {
    let idx = -1;
    for (let i = 0; i < lines.length; i++) if (lines[i].t <= t + 0.25) idx = i;
    return idx;
  }

  return { get, indexAt };
})();
