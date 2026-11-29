# Sydify in the terminal

Music from YouTube Music in your terminal, keyboard only. A separate version of
[Sydify](../sydify/README.md), the Windows app: it shares your liked songs, playlists, downloads and sign-in with it.

- **Home:** quick picks and mixes. **Search** for songs, albums, artists and playlists.
- **Album, artist, playlist and mix lists**, with play, add to queue, like, download and add to a playlist.
- **Player:** a queue with shuffle and repeat that keeps going with similar songs, seeking and volume.
- **Now playing panel:** album art drawn in coloured blocks, synced lyrics (from LRCLIB) and what's next.
- **Full lyrics view** (`l`), **queue** (`4`) and all keys (`?`).

## Needs

- **Node.js 20 or later.**
- **VLC** ([videolan.org](https://www.videolan.org)). Sydify drives it in the background, with no window. If VLC isn't in
  the usual folder, set `SYDIFY_VLC` to the full path of `vlc.exe`.
- **A terminal with colour:** Windows Terminal is best. The panel with album art and lyrics appears when the window is at
  least 124 columns wide.

## Run

```
cd sydify-cli
npm install
sydify.cmd                    # open Sydify
sydify.cmd play "song name"   # open it and play the first song found
sydify.cmd signin             # optional: sign in to YouTube Music with a code
```

Add the `sydify-cli` folder to your PATH to type `sydify` from anywhere.

## Keys

| Playback | | Browse | | Songs | |
| --- | --- | --- | --- | --- | --- |
| `space` | play / pause | `1` | Home | `↑ ↓` | move |
| `n` / `p` | next / previous | `2` or `/` | Search | `enter` | play or open |
| `← →` | seek 5 seconds | `3` | Library | `a` / `A` | add to queue / play next |
| `+ −` | volume | `4` | Queue | `f` | like |
| `s` | shuffle | `l` | lyrics | `d` | download |
| `r` | repeat | `tab` | switch panel | `P` | add to a playlist |
| `m` | mute | `esc` | back | `o` / `g` | open its mix / go to artist |

In the queue, `K` and `J` move a song up and down, and `x` removes it. `q` quits.

## How it works

| Part | File |
| --- | --- |
| YouTube Music: browsing, sign-in, audio streams | `src/yt.mjs` ([YouTube.js](https://github.com/LuanRT/YouTube.js), MIT) |
| A song server on this PC, and VLC controlled through its local web control | `src/audio.mjs` |
| The shared library in `%APPDATA%\Sydify\library.json` | `src/library.mjs` |
| Lyrics, album art as coloured blocks, downloads to `Music\Sydify` | `src/extras.mjs` |
| The screen and keys | `src/screen.mjs`, `src/app.mjs` |

When YouTube asks a connection to "sign in to confirm you're not a bot", run `sydify signin`. Sydify never tries to get
around YouTube's checks.

Sydify is not affiliated with or endorsed by YouTube or Google.
