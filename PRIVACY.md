# Privacy

Sydify (the desktop app and the terminal version) has no accounts, servers, analytics, tracking or ads of its own.
Nothing about you is sent to the people who make Sydify.

## What stays on your PC

- Your settings, liked songs, playlists, recent searches, recently played songs and downloads list, in
  `%APPDATA%\Sydify\library.json`.
- Songs you download, in `Music\Sydify` (or the folder you choose).
- If you sign in: the sign-in token Google gives Sydify, in `%APPDATA%\Sydify\youtube-credentials.json`. Signing out
  deletes it. Your password never goes through Sydify: you approve the sign-in on Google's own page.

## Who Sydify talks to

- **YouTube / YouTube Music (Google):** to browse, search and play music, and for your library when you sign in.
  To play through YouTube's web player, Sydify also runs YouTube's check script and sends its answer to YouTube, as
  YouTube's website does in your browser. Google's own privacy policy applies to those requests.
- **LRCLIB** (lrclib.net): the song title, artist, album and length, to find lyrics.
- **SponsorBlock** (sponsor.ajay.app): the video ID of the song playing, to skip non-music parts of music videos.
- **Image servers of YouTube and Google:** to show album art and artist photos.
- **GitHub** (github.com): to check this project's releases for a newer version of Sydify, unless you turn off
  automatic updates.

## Removing your data

Uninstall Sydify, then delete the `%APPDATA%\Sydify` folder (and `%APPDATA%\Sydify CLI` if you used the terminal
version) and the `Music\Sydify` folder.
