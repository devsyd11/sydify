// PO tokens for YouTube's web players, made the way SydTube on Android makes them: YouTube's own BotGuard check script
// runs, unchanged, in a hidden window, and its answer goes back to YouTube for an integrity token. The script's minter
// then makes the tokens that YouTube's web player sends with every song. Nothing about the check is faked: when
// YouTube still wants a sign-in, Sydify asks the user to sign in.
//
// The hidden window has no internet of its own (every request it makes is refused) and no access to Node or the app;
// the two requests to YouTube are made here, like SydTube does.
import { BrowserWindow, session } from 'electron';

// Public values YouTube's web player uses for these requests (the same as in SydTube)
const API_KEY = 'AIzaSyDyT5W0Jh49F30Pqqtyfdf7pDLFKLJoAnw';
const REQUEST_KEY = 'O43z0dpjhgX20SCx4KAo';
const USER_AGENT = 'Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36';
const PAGE = 'https://www.youtube.com/sydify-potoken';

// Loads the BotGuard program, takes its snapshot, and later mints tokens from the integrity token
const HTML = `<!DOCTYPE html><html><head><meta charset="utf-8"><script>
async function runBotGuard(data) {
  const js = data.interpreterJavascript.privateDoNotAccessOrElseSafeScriptWrappedValue;
  if (!js) throw new Error('No BotGuard script');
  new Function(js)();
  const vm = window[data.globalName];
  if (!vm || !vm.a) throw new Error('BotGuard did not load');
  let fns = null;
  const ready = (asyncSnapshot) => { fns = { asyncSnapshot }; };
  vm.a(data.program, ready, true, undefined, () => {}, [[], []]);
  for (let i = 0; !fns; i++) {
    if (i > 1000) throw new Error('BotGuard did not start');
    await new Promise((r) => setTimeout(r, 10));
  }
  const webPoSignalOutput = [];
  const response = await new Promise((resolve) => fns.asyncSnapshot(resolve, [undefined, undefined, webPoSignalOutput, undefined]));
  window.webPoSignalOutput = webPoSignalOutput;
  return response;
}
function b64(bytes) {
  let s = '';
  for (const b of bytes) s += String.fromCharCode(b);
  return btoa(s).replace(/\\+/g, '-').replace(/\\//g, '_');
}
function setIntegrityToken(base64) {
  const s = atob(base64.replace(/-/g, '+').replace(/_/g, '/').replace(/\\./g, '='));
  window.integrityToken = Uint8Array.from(s, (c) => c.charCodeAt(0));
  window.minter = null;
}
async function mint(identifier) {
  if (!window.minter) {
    const getMinter = window.webPoSignalOutput && window.webPoSignalOutput[0];
    if (!getMinter) throw new Error('No minter');
    window.minter = await getMinter(window.integrityToken);
    if (typeof window.minter !== 'function') throw new Error('Bad minter');
  }
  const out = await window.minter(new TextEncoder().encode(identifier));
  if (!(out instanceof Uint8Array)) throw new Error('Bad token');
  return b64(out);
}
</script></head><body></body></html>`;

let win = null;
let ready = null; // a promise while the window is (being) set up
let expires = 0;
const tokens = new Map(); // identifier -> token, for this integrity token

async function botguardRequest(endpoint, body) {
  const r = await fetch(`https://www.youtube.com/api/jnn/v1/${endpoint}`, {
    method: 'POST',
    headers: {
      'User-Agent': USER_AGENT,
      Accept: 'application/json',
      'Content-Type': 'application/json+protobuf',
      'x-goog-api-key': API_KEY,
      'x-user-agent': 'grpc-web-javascript/0.1'
    },
    body: JSON.stringify(body)
  });
  if (!r.ok) throw new Error(`BotGuard ${endpoint}: HTTP ${r.status}`);
  return r.json();
}

// The Create answer is sometimes scrambled: base64, with 97 taken off every byte
function challenge(raw) {
  let data = raw;
  if (raw.length > 1 && typeof raw[1] === 'string') {
    const bytes = Buffer.from(raw[1].replace(/-/g, '+').replace(/_/g, '/'), 'base64').map((b) => (b + 97) & 0xff);
    data = JSON.parse(Buffer.from(bytes).toString('utf8'));
  } else if (Array.isArray(raw[0])) {
    data = raw[0];
  }
  return {
    interpreterJavascript: {
      privateDoNotAccessOrElseSafeScriptWrappedValue: (data[1] || []).find((x) => typeof x === 'string'),
      privateDoNotAccessOrElseTrustedResourceUrlWrappedValue: (data[2] || []).find((x) => typeof x === 'string')
    },
    interpreterHash: data[3],
    program: data[4],
    globalName: data[5],
    clientExperimentsStateBlob: data[7]
  };
}

function hiddenWindow() {
  const ses = session.fromPartition('sydify-potoken'); // in memory: nothing kept on disk
  if (!ses.__sydifyPage) {
    ses.__sydifyPage = true;
    // Serve the page itself and refuse everything else: the window never reaches the internet
    ses.protocol.handle('https', (req) =>
      req.url === PAGE ? new Response(HTML, { headers: { 'content-type': 'text/html; charset=utf-8' } }) : new Response('', { status: 403 })
    );
    ses.protocol.handle('http', () => new Response('', { status: 403 }));
    ses.setUserAgent(USER_AGENT);
  }
  const w = new BrowserWindow({
    show: false,
    width: 200,
    height: 200,
    skipTaskbar: true,
    webPreferences: { session: ses, sandbox: true, contextIsolation: true, nodeIntegration: false, backgroundThrottling: false, spellcheck: false }
  });
  w.webContents.setAudioMuted(true);
  w.webContents.setWindowOpenHandler(() => ({ action: 'deny' }));
  w.webContents.on('will-navigate', (e) => e.preventDefault());
  return w;
}

async function setUp() {
  // One hidden window, kept for the app's life: a fresh page for every new integrity token
  if (!win || win.isDestroyed()) win = hiddenWindow();
  try {
    await win.loadURL(PAGE);
  } catch {
    close();
    win = hiddenWindow();
    await win.loadURL(PAGE);
  }
  const data = challenge(await botguardRequest('Create', [REQUEST_KEY]));
  const run = (code) => win.webContents.executeJavaScript(code, true);
  const botguardResponse = await withTimeout(run(`runBotGuard(${JSON.stringify(data)})`), 20000, 'BotGuard took too long');
  const [integrityToken, lifetime] = await botguardRequest('GenerateIT', [REQUEST_KEY, botguardResponse]);
  if (typeof integrityToken !== 'string') throw new Error('No integrity token');
  await run(`setIntegrityToken(${JSON.stringify(integrityToken)})`);
  // Ten minutes of margin, as SydTube leaves
  expires = Date.now() + Math.max(60, (Number(lifetime) || 3600) - 600) * 1000;
  tokens.clear();
}

function withTimeout(p, ms, message) {
  let t;
  return Promise.race([p, new Promise((_, reject) => (t = setTimeout(() => reject(new Error(message)), ms)))]).finally(() => clearTimeout(t));
}

/**
 * A PO token for an identifier: the visitor data (for the stream's links) or a song's video id (for the player
 * request). Throws when YouTube's check script can't run; callers then play without one.
 */
export async function poToken(identifier) {
  // expires stays 0 while a page is being set up, so a second caller waits for it instead of starting another
  if (!ready || (expires && Date.now() > expires) || !win || win.isDestroyed()) {
    expires = 0;
    ready = setUp();
    ready.catch(() => {
      ready = null;
    });
  }
  await ready;
  if (tokens.has(identifier)) return tokens.get(identifier);
  try {
    const t = await withTimeout(win.webContents.executeJavaScript(`mint(${JSON.stringify(identifier)})`, true), 10000, 'Minting took too long');
    tokens.set(identifier, t);
    return t;
  } catch (e) {
    ready = null; // set up again next time
    throw e;
  }
}

/** Starts over on the next token, for example after YouTube refused one. */
export function reset() {
  ready = null;
  expires = 0;
  tokens.clear();
}

export function close() {
  if (win && !win.isDestroyed()) win.destroy();
  win = null;
}
