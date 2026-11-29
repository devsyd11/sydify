// The player: one <audio> element fed by the sydaudio: protocol, a queue with shuffle and repeat, radio (more songs
// like the last one when the queue runs out), Windows media keys and the media flyout (MediaSession), volume
// levelling from YouTube's loudness number and SponsorBlock skips of non-music parts in music videos.
'use strict';

const Player = (() => {
  const audio = document.getElementById('audio');
  let queue = []; // songs
  let order = []; // indexes into queue in play order
  let pos = -1; // position in order
  let shuffle = false;
  let repeat = 'off'; // off | all | one
  let volume = 0.7;
  let muted = false;
  let gain = 1;
  let skips = [];
  let radioFrom = null;
  let loadingRadio = false;
  let error = '';
  let token = 0;
  let source = null;
  let sourceName = ''; // the page's title, shown at the top of the right panel // which page's list is playing, e.g. 'album:MPRE…', 'mix:<videoId>', 'liked'
  const listeners = new Set();

  const current = () => (pos >= 0 && pos < order.length ? queue[order[pos]] : null);

  function emit() {
    for (const fn of listeners) fn();
    const s = current();
    syd.player.state({
      videoId: s?.videoId || null,
      title: s?.title || '',
      artist: s ? artistNames(s) : '',
      thumb: s?.thumb || '',
      playing: !audio.paused,
      time: audio.currentTime || 0,
      duration: audio.duration || s?.seconds || 0,
      liked: s ? App.isLiked(s) : false,
      shuffle,
      repeat
    }).catch(() => {});
  }

  function persist() {
    const slim = queue.slice(0, 200).map((s) => ({ kind: 'song', id: s.videoId, videoId: s.videoId, title: s.title, artists: s.artists || [], album: s.album || null, duration: s.duration || '', seconds: s.seconds || 0, thumb: s.thumb || '' }));
    syd.store.saveQueue({ queue: slim, order, pos, shuffle, repeat, source, sourceName, time: audio.currentTime || 0 }).catch(() => {});
  }

  function buildOrder(startIndex) {
    order = queue.map((_, i) => i);
    if (shuffle) {
      const rest = order.filter((i) => i !== startIndex);
      for (let i = rest.length - 1; i > 0; i--) {
        const j = Math.floor(Math.random() * (i + 1));
        [rest[i], rest[j]] = [rest[j], rest[i]];
      }
      order = [startIndex, ...rest];
      pos = 0;
    } else {
      pos = startIndex;
    }
  }

  async function load(autoplay = true, startAt = 0) {
    const s = current();
    const my = ++token;
    error = '';
    skips = [];
    gain = 1;
    if (!s) {
      audio.removeAttribute('src');
      audio.load();
      emit();
      return;
    }
    setMediaSession(s);
    emit();
    try {
      const info = await syd.player.prepare(s.videoId);
      if (my !== token) return;
      const settings = App.data.settings;
      if (settings.normalize && info && typeof info.loudnessDb === 'number' && info.loudnessDb > 0) {
        gain = Math.pow(10, -info.loudnessDb / 20);
      }
      applyVolume();
      audio.src = 'sydaudio://song/' + encodeURIComponent(s.videoId);
      if (startAt) audio.currentTime = startAt;
      if (autoplay) await audio.play().catch(() => {});
      syd.store.addRecent(s).catch(() => {});
      App.data.recent = [s, ...(App.data.recent || []).filter((x) => x.videoId !== s.videoId)].slice(0, 60);
      syd.yt.skips(s.videoId).then((list) => { if (my === token) skips = list || []; }).catch(() => {});
      if (pos >= order.length - 2) topUpRadio();
    } catch (e) {
      if (my !== token) return;
      if (e.code === 'SIGNIN') {
        error = 'YouTube asked to sign in';
        App.askSignIn(true);
      } else {
        error = e.message || 'Could not play this song';
        toast(`Can't play "${s.title}": ${error}`);
        // Move on to the next song, as a music app would
        setTimeout(() => { if (my === token && pos < order.length - 1) next(); }, 1200);
      }
    }
    emit();
    persist();
  }

  function setMediaSession(s) {
    if (!('mediaSession' in navigator)) return;
    navigator.mediaSession.metadata = new MediaMetadata({
      title: s.title,
      artist: artistNames(s),
      album: s.album?.name || '',
      artwork: s.thumb ? [{ src: s.thumb, sizes: '544x544', type: 'image/jpeg' }] : []
    });
  }

  function applyVolume() {
    audio.volume = muted ? 0 : Math.max(0, Math.min(1, volume * gain));
  }

  async function topUpRadio() {
    // Near the end of the queue: add songs like the last one (YouTube Music's own radio)
    const last = queue[order[order.length - 1]];
    if (!last || loadingRadio || radioFrom === last.videoId || repeat !== 'off') return;
    loadingRadio = true;
    radioFrom = last.videoId;
    try {
      const more = await syd.yt.upNext(last.videoId);
      const have = new Set(queue.map((s) => s.videoId));
      const add = more.filter((s) => !have.has(s.videoId)).slice(0, 25);
      for (const s of add) {
        queue.push(s);
        order.push(queue.length - 1);
      }
      if (add.length) {
        emit();
        persist();
      }
    } catch {}
    loadingRadio = false;
  }

  function playList(list, index = 0, from = null, name = '') {
    source = from;
    sourceName = from ? name || '' : '';
    queue = list.filter((s) => s && s.videoId).map((s) => ({ ...s }));
    const startId = list[index]?.videoId;
    const start = Math.max(0, queue.findIndex((s) => s.videoId === startId));
    radioFrom = null;
    buildOrder(start);
    load(true);
  }

  async function playRadio(song) {
    // One song from Home or search: play it, then fill the queue with its radio
    source = 'radio:' + (song.videoId || song.id);
    sourceName = '';
    queue = [{ ...song, videoId: song.videoId || song.id }];
    radioFrom = null;
    buildOrder(0);
    load(true);
  }

  function playNext(song) {
    const s = { ...song, videoId: song.videoId || song.id };
    if (!current()) return playList([s], 0);
    queue.push(s);
    order.splice(pos + 1, 0, queue.length - 1);
    emit();
    persist();
  }

  function addToQueue(song) {
    const s = { ...song, videoId: song.videoId || song.id };
    if (!current()) return playList([s], 0);
    queue.push(s);
    order.push(queue.length - 1);
    emit();
    persist();
  }

  function removeAt(p) {
    if (p === pos) return;
    order.splice(p, 1);
    if (p < pos) pos--;
    emit();
    persist();
  }

  function jump(p) {
    if (p < 0 || p >= order.length) return;
    pos = p;
    load(true);
  }

  function next(auto) {
    if (!order.length) return;
    if (auto && repeat === 'one') {
      audio.currentTime = 0;
      audio.play();
      return;
    }
    if (pos < order.length - 1) {
      pos++;
      load(true);
    } else if (repeat === 'all') {
      pos = 0;
      load(true);
    } else if (!auto) {
      topUpRadio().then(() => { if (pos < order.length - 1) { pos++; load(true); } });
    } else {
      topUpRadio().then(() => { if (pos < order.length - 1) { pos++; load(true); } else emit(); });
    }
  }

  function prev() {
    if (audio.currentTime > 4 || pos <= 0) {
      audio.currentTime = 0;
      return;
    }
    pos--;
    load(true);
  }

  function toggle() {
    if (!current()) return;
    if (!audio.src) return load(true);
    if (audio.paused) audio.play().catch(() => {});
    else audio.pause();
  }

  function setShuffle(v) {
    shuffle = v;
    const cur = order[pos];
    if (cur == null) return emit();
    if (shuffle) {
      const done = order.slice(0, pos + 1);
      const rest = order.slice(pos + 1);
      for (let i = rest.length - 1; i > 0; i--) {
        const j = Math.floor(Math.random() * (i + 1));
        [rest[i], rest[j]] = [rest[j], rest[i]];
      }
      order = [...done, ...rest];
    } else {
      order = queue.map((_, i) => i);
      pos = cur;
    }
    emit();
    persist();
  }

  function cycleRepeat() {
    repeat = repeat === 'off' ? 'all' : repeat === 'all' ? 'one' : 'off';
    emit();
    persist();
  }

  function setVolume(v) {
    volume = Math.max(0, Math.min(1, v));
    muted = false;
    applyVolume();
    syd.store.setSetting('volume', volume).catch(() => {});
    emit();
  }

  function toggleMute() {
    muted = !muted;
    applyVolume();
    emit();
  }

  function restore(saved, settings) {
    volume = typeof settings.volume === 'number' ? settings.volume : 0.7;
    applyVolume();
    if (!saved || !saved.queue?.length) return;
    queue = saved.queue;
    order = Array.isArray(saved.order) && saved.order.length === queue.length ? saved.order : queue.map((_, i) => i);
    pos = Math.min(Math.max(0, saved.pos || 0), order.length - 1);
    shuffle = !!saved.shuffle;
    source = saved.source || null;
    sourceName = saved.sourceName || '';
    repeat = saved.repeat || 'off';
    const s = current();
    if (s) {
      setMediaSession(s);
      restoreTime = saved.time || 0;
    }
    emit();
  }
  let restoreTime = 0;

  // Events
  audio.addEventListener('play', emit);
  audio.addEventListener('pause', () => { emit(); persist(); });
  audio.addEventListener('ended', () => next(true));
  audio.addEventListener('loadedmetadata', emit);
  audio.addEventListener('error', () => {
    if (!audio.src) return;
    const s = current();
    error = 'Playback stopped';
    toast(s ? `Can't play "${s.title}"` : 'Playback error');
    emit();
  });
  let lastEmit = 0;
  audio.addEventListener('timeupdate', () => {
    const t = audio.currentTime;
    for (const [a, b] of skips) {
      if (t >= a && t < b - 0.5) {
        audio.currentTime = b;
        toast('Skipped the non-music part');
        break;
      }
    }
    for (const fn of listeners) fn('time');
    if (Date.now() - lastEmit > 1000) {
      lastEmit = Date.now();
      emit();
    }
  });

  if ('mediaSession' in navigator) {
    const ms = navigator.mediaSession;
    ms.setActionHandler('play', toggle);
    ms.setActionHandler('pause', toggle);
    ms.setActionHandler('previoustrack', prev);
    ms.setActionHandler('nexttrack', () => next());
    ms.setActionHandler('seekto', (d) => { if (d.seekTime != null) audio.currentTime = d.seekTime; });
  }

  syd.player.onCommand((cmd, arg) => {
    if (cmd === 'toggle') {
      if (!audio.src && current()) load(true, restoreTime);
      else toggle();
    } else if (cmd === 'next') next();
    else if (cmd === 'prev') prev();
    else if (cmd === 'like') { const s = current(); if (s) App.toggleLike(s); }
    else if (cmd === 'seek') audio.currentTime = arg;
  });

  return {
    audio,
    on: (fn) => { listeners.add(fn); return () => listeners.delete(fn); },
    current,
    get queue() { return queue; },
    get order() { return order; },
    get pos() { return pos; },
    get shuffle() { return shuffle; },
    get source() { return source; },
    get sourceName() { return sourceName; },
    get playing() { return !audio.paused; },
    get repeat() { return repeat; },
    get volume() { return volume; },
    get muted() { return muted; },
    get error() { return error; },
    playList,
    playRadio,
    playNext,
    addToQueue,
    removeAt,
    jump,
    next: () => next(),
    prev,
    toggle: () => { if (!audio.src && current()) load(true, restoreTime); else toggle(); },
    seek: (t) => { audio.currentTime = t; },
    setShuffle,
    cycleRepeat,
    setVolume,
    toggleMute,
    restore,
    emit
  };
})();
