<p align="center">
  <img src="desktop/assets/icon.png" width="96" alt="Sydify">
</p>

<h1 align="center">Sydify</h1>

<p align="center">
  A free music player for Windows with music from YouTube Music. No ads, no account needed.<br>
  Comes as a desktop app and as a keyboard-only terminal version that share your library.
</p>

<p align="center">
  <a href="https://github.com/devsyd11/sydify/releases/latest"><b>Download for Windows</b></a>
  &nbsp;·&nbsp;
  <a href="desktop/README.md">Desktop app</a>
  &nbsp;·&nbsp;
  <a href="cli/README.md">Terminal version</a>
</p>

## Sydify for Windows

- **Home** with your quick picks, mixes, new releases and charts.
- **Search** with suggestions as you type, then songs, albums, artists and playlists.
- **Album, artist, playlist and mix pages** with big banners, play, shuffle and download all.
- **A Now playing panel** with the album art, lyrics synced to the song (from LRCLIB), the artist and what plays next.
- **Full-screen Now playing**, a queue that keeps going with similar songs, shuffle, repeat and volume levelling.
- **Your library:** liked songs and your own playlists, saved on your PC.
- **Downloads** that play with no internet.
- **Windows extras:** media keys and the Windows media pop-up, playing on from the tray, an always-on-top mini player,
  and an optional start with Windows.

**Install:** download `Sydify-Setup-1.0.0.exe` from [Releases](https://github.com/devsyd11/sydify/releases/latest) and run
it. The installer isn't code-signed yet, so Windows shows an "unknown publisher" warning: choose **More info**, then
**Run anyway**.

## Sydify in the terminal

The same music, keyboard only: Home, search, lists, a queue, synced lyrics and album art drawn in coloured blocks.
It shares liked songs, playlists, downloads and sign-in with the desktop app. Needs Node.js 20+ and VLC.

```
cd cli
npm install
sydify.cmd
```

See [cli/README.md](cli/README.md) for all keys.

## Signing in

Signing in is optional. Sydify plays without an account wherever YouTube allows it. If YouTube asks a connection to
"sign in to confirm you're not a bot", Sydify offers a code sign-in that you approve on google.com/device: your password
never goes through Sydify. Sydify never tries to get around YouTube's checks.

## Build from source

```
cd desktop
npm install
npm start          # run it
npm run dist       # build desktop/dist/Sydify-Setup-<version>.exe
```

## Privacy

Sydify has no accounts, servers, analytics or ads of its own. See [PRIVACY.md](PRIVACY.md).

## Credits and license

- [YouTube.js](https://github.com/LuanRT/YouTube.js) (MIT) talks to YouTube Music.
- Lyrics come from [LRCLIB](https://lrclib.net).
- Skips of non-music parts in music videos come from [SponsorBlock](https://sponsor.ajay.app) (data under CC BY-NC-SA 4.0).
- Fonts: Inter and Space Grotesk, under the SIL Open Font License.
- The terminal version plays sound through [VLC](https://www.videolan.org).

Sydify is released under the [MIT License](LICENSE).

Sydify is not affiliated with or endorsed by YouTube, Google or Spotify. YouTube and YouTube Music are trademarks of
Google LLC. Use Sydify in line with the laws and the terms that apply to you.
