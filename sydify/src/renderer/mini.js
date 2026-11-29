// The mini player: shows what the main window plays and sends it commands.
'use strict';

const $ = (id) => document.getElementById(id);
$('expand').appendChild(icon('expand'));
$('close').appendChild(icon('close'));
$('prev').appendChild(skipIcon(-1));
$('next').appendChild(skipIcon(1));
$('expand').addEventListener('click', () => syd.mini.command('expand'));
$('close').addEventListener('click', () => syd.mini.close());
$('prev').addEventListener('click', () => syd.mini.command('prev'));
$('next').addEventListener('click', () => syd.mini.command('next'));
$('play').addEventListener('click', () => syd.mini.command('toggle'));
$('like').addEventListener('click', () => syd.mini.command('like'));
let seeking = false;
let duration = 0;
$('seek').addEventListener('input', () => { seeking = true; $('seek').style.setProperty('--p', $('seek').value / 10 + '%'); });
$('seek').addEventListener('change', () => { syd.mini.command('seek', ($('seek').value / 1000) * duration); seeking = false; });

let lastId = null;
function render(s) {
  if (!s) return;
  if (s.videoId !== lastId) {
    lastId = s.videoId;
    $('title').textContent = s.title || 'Nothing playing';
    $('artist').textContent = s.artist || '';
    const a = art(s.thumb, s.title);
    $('art').replaceWith(Object.assign(a, { id: 'art' }));
    $('bg').style.backgroundImage = s.thumb ? `url("${s.thumb.replace(/"/g, '')}")` : 'none';
  }
  $('play').replaceChildren(s.playing ? pauseIcon() : playIcon());
  $('play').setAttribute('aria-label', s.playing ? 'Pause' : 'Play');
  $('like').replaceChildren(icon('heart', s.liked));
  $('like').classList.toggle('on', !!s.liked);
  duration = s.duration || 0;
  if (!seeking) {
    const v = duration ? Math.round((s.time / duration) * 1000) : 0;
    $('seek').value = v;
    $('seek').style.setProperty('--p', v / 10 + '%');
  }
}
syd.player.onState(render);
syd.mini.ready().then(render).catch(() => {});
