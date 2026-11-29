#!/usr/bin/env node
// sydify            open Sydify in the terminal
// sydify play "x"   open it and start playing the first song found for "x"
// sydify signin     sign in to YouTube Music with a code (shared with the Sydify app)
// sydify --version
import { run, signIn, VERSION } from '../src/app.mjs';

const [cmd, ...rest] = process.argv.slice(2);
if (cmd === '--version' || cmd === '-v') {
  console.log(`sydify ${VERSION}`);
} else if (cmd === '--help' || cmd === '-h') {
  console.log(`sydify ${VERSION} · music from YouTube Music in your terminal

  sydify              open Sydify
  sydify play "song"  open Sydify and play the first song found
  sydify signin       sign in to YouTube Music (optional)

Press ? inside Sydify for all keys. Needs VLC (videolan.org).`);
} else if (cmd === 'signin') {
  signIn().then(() => process.exit(0)).catch((e) => { console.error(e.message); process.exit(1); });
} else {
  run({ autoplay: cmd === 'play' ? rest.join(' ') : null }).catch((e) => {
    process.stdout.write('\x1b[?1049l\x1b[?25h');
    console.error(e.stack || e.message);
    process.exit(1);
  });
}
