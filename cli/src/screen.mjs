// A small full-screen terminal renderer: a grid of cells (character, colours, bold) drawn with true-colour escape codes,
// redrawing only the lines that changed. Wide characters (Chinese, Japanese, Korean, emoji) take two cells.
const ESC = '\x1b[';

export const C = {
  bg: '#0B0D14', panel: '#0B0D14', text: '#E3E7EF', bright: '#F2F4F8', dim: '#6B7386', dim2: '#8E97AB',
  line: '#2A3042', line2: '#1E2331', mint: '#3DDBB4', ink: '#04221B', sel: '#1E3A35', amber: '#FFB547', key: '#2A3042', red: '#FF8A7A'
};

function width(cp) {
  if (cp === 0 || cp === 0x200d || (cp >= 0xfe00 && cp <= 0xfe0f) || (cp >= 0x300 && cp <= 0x36f)) return 0;
  if (cp < 32 || (cp >= 0x7f && cp < 0xa0)) return 0;
  if ((cp >= 0x1100 && cp <= 0x115f) || (cp >= 0x2e80 && cp <= 0xa4cf) || (cp >= 0xac00 && cp <= 0xd7a3) ||
    (cp >= 0xf900 && cp <= 0xfaff) || (cp >= 0xfe30 && cp <= 0xfe4f) || (cp >= 0xff00 && cp <= 0xff60) ||
    (cp >= 0xffe0 && cp <= 0xffe6) || (cp >= 0x1f300 && cp <= 0x1faff) || (cp >= 0x20000 && cp <= 0x3fffd)) return 2;
  return 1;
}

export function textWidth(s) {
  let w = 0;
  for (const ch of String(s)) w += width(ch.codePointAt(0));
  return w;
}

// Cut text to fit `max` cells, ending with … when it was too long
export function fit(s, max) {
  s = String(s ?? '');
  if (max <= 0) return '';
  if (textWidth(s) <= max) return s;
  let out = '';
  let w = 0;
  for (const ch of s) {
    const cw = width(ch.codePointAt(0));
    if (w + cw > max - 1) break;
    out += ch;
    w += cw;
  }
  return out + '…';
}

export function pad(s, n) {
  s = fit(s, n);
  return s + ' '.repeat(Math.max(0, n - textWidth(s)));
}

function rgb(hex) {
  const n = parseInt(hex.slice(1), 16);
  return [(n >> 16) & 255, (n >> 8) & 255, n & 255];
}

export class Screen {
  constructor(out, { cols, rows } = {}) {
    this.out = out;
    this.fixed = cols ? { cols, rows } : null;
    this.prev = [];
    this.resize();
  }

  resize() {
    this.cols = this.fixed?.cols || this.out.columns || 120;
    this.rows = this.fixed?.rows || this.out.rows || 36;
    this.prev = [];
    this.clear();
  }

  clear() {
    this.cells = Array.from({ length: this.rows }, () => Array.from({ length: this.cols }, () => ({ ch: ' ', fg: C.text, bg: C.bg, b: false })));
  }

  // Write text at (x, y); stops at maxX. Returns the x after the text.
  put(x, y, text, style = {}, maxX = this.cols) {
    if (y < 0 || y >= this.rows) return x;
    const row = this.cells[y];
    for (const ch of String(text ?? '')) {
      const cw = width(ch.codePointAt(0));
      if (cw === 0) continue;
      if (x + cw > maxX || x + cw > this.cols) break;
      if (x >= 0) {
        row[x] = { ch, fg: style.fg || C.text, bg: style.bg || row[x].bg, b: !!style.b };
        if (cw === 2 && x + 1 < this.cols) row[x + 1] = { ch: '', fg: row[x].fg, bg: row[x].bg, b: false };
      }
      x += cw;
    }
    return x;
  }

  fill(x, y, w, h, bg) {
    for (let yy = y; yy < y + h && yy < this.rows; yy++) {
      for (let xx = x; xx < x + w && xx < this.cols; xx++) {
        if (yy >= 0 && xx >= 0) this.cells[yy][xx] = { ch: ' ', fg: C.text, bg, b: false };
      }
    }
  }

  // A rounded box with its title set into the top border
  box(x, y, w, h, title, focus) {
    const col = focus ? C.mint : C.line;
    this.put(x, y, '╭' + '─'.repeat(w - 2) + '╮', { fg: col });
    for (let i = 1; i < h - 1; i++) {
      this.put(x, y + i, '│', { fg: col });
      this.put(x + w - 1, y + i, '│', { fg: col });
    }
    this.put(x, y + h - 1, '╰' + '─'.repeat(w - 2) + '╯', { fg: col });
    if (title) this.put(x + 2, y, ' ' + fit(title, w - 6) + ' ', { fg: focus ? C.mint : C.dim2, b: true });
  }

  // Coloured half blocks: each cell shows two pixels, the top as text colour and the bottom as background
  pixels(x, y, rows) {
    rows.forEach((row, ry) => {
      row.forEach(([top, bottom], rx) => {
        const cx = x + rx;
        const cy = y + ry;
        if (cy < 0 || cy >= this.rows || cx < 0 || cx >= this.cols) return;
        this.cells[cy][cx] = { ch: '▀', fg: '#' + top.map((v) => v.toString(16).padStart(2, '0')).join(''), bg: '#' + bottom.map((v) => v.toString(16).padStart(2, '0')).join(''), b: false };
      });
    });
  }

  lineString(y) {
    let s = '';
    let cur = '';
    for (const c of this.cells[y]) {
      if (c.ch === '') continue;
      const [fr, fg, fb] = rgb(c.fg);
      const [br, bgc, bb] = rgb(c.bg);
      const sgr = `${c.b ? '1' : '22'};38;2;${fr};${fg};${fb};48;2;${br};${bgc};${bb}`;
      if (sgr !== cur) {
        s += `${ESC}${sgr}m`;
        cur = sgr;
      }
      s += c.ch;
    }
    return s + `${ESC}0m`;
  }

  // The screen as HTML (coloured spans in a <pre>), for screenshots
  html() {
    const esc = (t) => t.replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;');
    return this.cells.map((row) => {
      let out = '';
      let run = '';
      let key = '';
      const flush = () => { if (run) out += `<span style="${key}">${esc(run)}</span>`; run = ''; };
      for (const c of row) {
        if (c.ch === '') continue;
        if (c.ch === '▀') {
          // a picture cell: draw the two pixels as a solid block so no gaps show between rows
          flush();
          key = '';
          out += `<span style="display:inline-block;width:1ch;height:var(--lh);vertical-align:top;background:linear-gradient(${c.fg} 50%, ${c.bg} 50%)"></span>`;
          continue;
        }
        const k = `color:${c.fg};background:${c.bg}${c.b ? ';font-weight:700' : ''}`;
        const cp = c.ch.codePointAt(0);
        if (cp > 0x7e && !(cp >= 0x2500 && cp <= 0x259f)) {
          // symbols (♥ ♫ ▸ ◆ …) can come from another font with other widths: pin each one to its cells
          flush();
          key = '';
          out += `<span style="${k};display:inline-block;width:${width(cp)}ch;text-align:center;overflow:hidden;vertical-align:top;height:var(--lh)">${esc(c.ch)}</span>`;
          continue;
        }
        if (k !== key) { flush(); key = k; }
        run += c.ch;
      }
      flush();
      return out;
    }).join('\n');
  }

  plain() {
    return this.cells.map((row) => row.map((c) => c.ch).join('').replace(/\s+$/, '')).join('\n');
  }

  flush() {
    let out = '';
    for (let y = 0; y < this.rows; y++) {
      const line = this.lineString(y);
      if (line !== this.prev[y]) {
        out += `${ESC}${y + 1};1H` + line;
        this.prev[y] = line;
      }
    }
    if (out && this.out.write) this.out.write(out);
  }

  enter() {
    this.out.write(`${ESC}?1049h${ESC}?25l${ESC}2J`);
  }

  leave() {
    this.out.write(`${ESC}0m${ESC}2J${ESC}?25h${ESC}?1049l`);
  }
}

// Turn raw key input into names: up, down, left, right, enter, esc, tab, backtab, backspace, pageup, pagedown, home, end,
// ctrl-c, or the typed character
export function parseKeys(data) {
  const s = data.toString('utf8');
  const map = {
    '\x1b[A': 'up', '\x1b[B': 'down', '\x1b[C': 'right', '\x1b[D': 'left', '\x1bOA': 'up', '\x1bOB': 'down', '\x1bOC': 'right', '\x1bOD': 'left',
    '\x1b[5~': 'pageup', '\x1b[6~': 'pagedown', '\x1b[H': 'home', '\x1b[F': 'end', '\x1b[1~': 'home', '\x1b[4~': 'end', '\x1b[Z': 'backtab',
    '\x1b[3~': 'delete', '\r': 'enter', '\n': 'enter', '\t': 'tab', '\x7f': 'backspace', '\b': 'backspace', '\x03': 'ctrl-c', '\x1b': 'esc'
  };
  if (map[s]) return [map[s]];
  const keys = [];
  let i = 0;
  while (i < s.length) {
    let matched = false;
    for (const seq of Object.keys(map).sort((a, b) => b.length - a.length)) {
      if (seq.length > 1 && s.startsWith(seq, i)) {
        keys.push(map[seq]);
        i += seq.length;
        matched = true;
        break;
      }
    }
    if (matched) continue;
    const ch = String.fromCodePoint(s.codePointAt(i));
    keys.push(map[ch] || ch);
    i += ch.length;
  }
  return keys;
}
