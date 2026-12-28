// SPDX-License-Identifier: LicenseRef-MITNC-1.0
// Recipes, date stamp, strips, GIFs, sounds and the little camera drawings. Ported from the Android app.
import { KNOBS, SHELLS, TONES } from './core.js'

const clampTo = (v, lo, hi) => Math.min(hi, Math.max(lo, v))
export const newCanvas = (w, h) => Object.assign(document.createElement('canvas'), { width: w, height: h })

export const Recipe = {
  write: c => ['crumb1', c.name.replace(/[|\n]/g, ' '), c.lines, c.fps, c.tone, c.shell,
    KNOBS.filter(k => c.knobs[k.id]).map(k => `${k.id}=${Math.round(c.knobs[k.id] * 100)}`).join(',')].join('|'),
  /** Returns null when the text is not a recipe. */
  read(text) {
    const p = text.trim().split('|'), whole = s => /^-?\d+$/.test(s) ? parseInt(s, 10) : NaN
    if (p.length !== 7 || p[0] !== 'crumb1' || !p[1].trim()) return null
    const lines = whole(p[2]), fps = whole(p[3]), tone = p[4].toLowerCase(), shell = p[5].toLowerCase()
    if (Number.isNaN(lines) || Number.isNaN(fps) || !TONES.some(t => t.id === tone)) return null
    const knobs = Object.fromEntries(KNOBS.map(k => [k.id, 0]))
    for (const s of p[6].split(',')) {
      const [n, v] = s.split('='), k = KNOBS.find(k => k.id === n?.toLowerCase())
      if (k && !Number.isNaN(whole(v ?? ''))) knobs[k.id] = clampTo(whole(v) / 100, k.lo, k.hi)
    }
    return { id: 'my-' + Date.now(), name: p[1].slice(0, 24), year: 'Yours', blurb: 'Your own recipe', lines: clampTo(lines, 96, 1200), fps: clampTo(fps, 2, 30), tone, shell: Object.hasOwn(SHELLS, shell) ? shell : 'pebble', knobs }
  },
}

/** Date stamp drawn from seven-segment strokes, so no font is needed. */
export function makeStamp(date = new Date()) {
  const SEG = { 0: 0x3F, 1: 0x06, 2: 0x5B, 3: 0x4F, 4: 0x66, 5: 0x6D, 6: 0x7D, 7: 0x07, 8: 0x7F, 9: 0x6F }
  const two = n => String(n).padStart(2, '0'), text = `${two(date.getDate())} ${two(date.getMonth() + 1)} '${two(date.getFullYear() % 100)}`
  const widths = [...text].map(ch => ch in SEG ? 7 : ch === ' ' ? 4 : 3)
  const c = newCanvas(widths.reduce((a, b) => a + b) + 2, 12), g = c.getContext('2d')
  for (const [style, grow] of [['rgba(255,154,60,.31)', 1], ['#ff9a3c', 0]]) {
    g.fillStyle = style; let x = 1
    ;[...text].forEach((ch, i) => {
      const r = (l, t, w, h) => g.fillRect(x + l - grow, 1 + t - grow, w + 2 * grow, h + 2 * grow), s = SEG[ch] ?? 0
      if (s & 1) r(1, 0, 3, 1); if (s & 2) r(4, 1, 1, 4); if (s & 4) r(4, 5, 1, 4); if (s & 8) r(1, 9, 3, 1)
      if (s & 16) r(0, 5, 1, 4); if (s & 32) r(0, 1, 1, 4); if (s & 64) r(1, 4.5, 3, 1)
      if (ch === "'") r(0, 0, 1, 2)
      x += widths[i]
    })
  }
  return c
}

export function enlarge(c, k) {
  if (k === 1) return c
  const out = newCanvas(Math.round(c.width * k), Math.round(c.height * k)), g = out.getContext('2d')
  g.imageSmoothingEnabled = k < 1; g.imageSmoothingQuality = 'high'; g.drawImage(c, 0, 0, out.width, out.height)
  return out
}

/** Four shots stacked with a white border. */
export function strip(shots) {
  const { width: w, height: h } = shots[0], gap = Math.max(4, Math.min(w, h) / 24 | 0), out = newCanvas(w + gap * 2, (h + gap) * shots.length + gap * 3), g = out.getContext('2d')
  g.fillStyle = '#fff'; g.fillRect(0, 0, out.width, out.height)
  shots.forEach((s, i) => g.drawImage(s, gap, gap + i * (h + gap)))
  return out
}

/** Two exposures on one frame. Each is held back a little so the sum does not wash out. */
export function double(a, b) {
  const { width: w, height: h } = b, out = newCanvas(w, h), g = out.getContext('2d')
  const dim = s => { const c = newCanvas(w, h), q = c.getContext('2d'); q.drawImage(s, 0, 0, w, h); q.fillStyle = 'rgba(0,0,0,.2)'; q.fillRect(0, 0, w, h); return c }
  g.drawImage(dim(a), 0, 0); g.globalCompositeOperation = 'screen'; g.drawImage(dim(b), 0, 0)
  return out
}

/** Animated GIF: fixed 6x7x6 palette with ordered dithering, which suits the subject. */
export async function gif(frames, delayMs) {
  const { width: w, height: h } = frames[0], BAYER = [0, 8, 2, 10, 12, 4, 14, 6, 3, 11, 1, 9, 15, 7, 13, 5], parts = []
  const short = v => [v & 255, v >> 8 & 255], text = s => [...s].map(c => c.charCodeAt(0)), put = a => parts.push(Uint8Array.from(a))
  const palette = []
  for (let i = 0; i < 256; i++) palette.push(...(i < 252 ? [(i / 42 | 0) * 51, (i / 6 | 0) % 7 * 255 / 6 | 0, i % 6 * 51] : [0, 0, 0]))
  put([...text('GIF89a'), ...short(w), ...short(h), 0xF7, 0, 0, ...palette, 0x21, 0xFF, 11, ...text('NETSCAPE2.0'), 3, 1, 0, 0, 0])
  const table = new Int16Array(4096 * 256), idx = new Uint8Array(w * h)
  const q = (c, n, t) => Math.min(n - 1, c / 255 * (n - 1) + t | 0)
  const packed = new Map()
  for (const f of frames) {
    // A loop plays forward and back, so every middle frame appears twice.
    if (!packed.has(f)) {
      const px = f.getContext('2d').getImageData(0, 0, w, h).data
      for (let i = 0; i < idx.length; i++) {
        const t = (BAYER[((i / w | 0) & 3) * 4 + (i % w & 3)] + .5) / 16, p = i * 4
        idx[i] = q(px[p], 6, t) * 42 + q(px[p + 1], 7, t) * 6 + q(px[p + 2], 6, t)
      }
      packed.set(f, lzw(idx, table)); await new Promise(r => setTimeout(r))
    }
    put([0x21, 0xF9, 4, 4, ...short(delayMs / 10 | 0), 0, 0, 0x2C, 0, 0, 0, 0, ...short(w), ...short(h), 0])
    parts.push(packed.get(f))
  }
  put([0x3B])
  return new Blob(parts, { type: 'image/gif' })
}

function lzw(px, table) {
  const out = [8]; let block = [], acc = 0, bits = 0
  const flush = () => { out.push(block.length); for (const b of block) out.push(b); block = [] }
  const byte = b => { block.push(b); if (block.length === 255) flush() }
  const code = (c, size) => { acc |= c << bits; bits += size; while (bits >= 8) { byte(acc & 255); acc >>>= 8; bits -= 8 } }
  table.fill(0)
  let size = 9, next = 258, cur = px[0]
  code(256, size)
  for (let i = 1; i < px.length; i++) {
    const key = cur << 8 | px[i], hit = table[key]
    if (hit) { cur = hit; continue }
    code(cur, size)
    if (next < 4096) { table[key] = next; if (next === 1 << size) size++; next++ } else { code(256, size); table.fill(0); size = 9; next = 258 }
    cur = px[i]
  }
  code(cur, size)
  if (next === 1 << size && size < 12) size++
  code(257, size)
  if (bits > 0) byte(acc & 255)
  if (block.length) flush()
  out.push(0)
  return Uint8Array.from(out)
}

/** Every sound is synthesized. Each camera body gets its own little voice. */
export function shutterSound(ctx, shell) {
  const R = 22050, order = Object.keys(SHELLS)
  const rest = s => new Float32Array(s * R | 0)
  const tone = (hz, s) => rest(s).map((_, i, a) => Math.sign(Math.sin(2 * Math.PI * hz * i / R)) * .16 * Math.min(1, (a.length - i) / (R * .008)) * Math.min(1, i / (R * .002)))
  const clack = (s, hz) => { let y = 0; const k = 1 - Math.exp(-2 * Math.PI * hz / R); return rest(s).map((_, i) => { y += k * (Math.random() * 2 - 1 - y); return y * Math.exp(-i / (R * s * .22)) * .9 }) }
  const parts = shell === 'tick' ? [tone(1240, .035)]
    : ['silver', 'nova', 'slab'].includes(shell) ? [clack(.09, 2600), rest(.05), clack(.07, 1800)]
    : ['tape', 'lobby'].includes(shell) ? [clack(.05, 700)]
    : shell === 'toybit' ? [tone(880, .05), tone(1320, .08)]
    : [tone(1560 + order.indexOf(shell) * 60, .05), rest(.03), clack(.1, 2100)]
  const buf = ctx.createBuffer(1, parts.reduce((n, p) => n + p.length, 0), R)
  let at = 0; for (const p of parts) { buf.copyToChannel(p, 0, at); at += p.length }
  const s = ctx.createBufferSource(); s.buffer = buf; s.connect(ctx.destination); s.start()
}

/** Little drawings of each made-up camera, as SVG. */
export function gadget(shell) {
  const p = SHELLS[shell]; let s = ''
  const r = (x, y, w, h, c, k = 1, a = 1) => { s += `<rect x="${x}" y="${y}" width="${w}" height="${h}" rx="${k}" fill="${c}" opacity="${a}"/>` }
  const o = (x, y, k, c) => { s += `<circle cx="${x}" cy="${y}" r="${k}" fill="${c}"/>` }
  const lens = (x, y, k) => { o(x, y, k, '#14181C'); o(x, y, k * .62, '#35506B'); o(x - k * .25, y - k * .25, k * .2, '#fff') }
  ;({
    brick() { r(7, 1, 2, 5, p.ink); r(6, 4, 12, 19, p.body, 2.5); r(8, 6.5, 8, 6, p.accent); lens(12, 17, 2.6) },
    pebble() { r(6, 1.5, 12, 10, p.body, 4); r(6, 12.5, 12, 10, p.body, 4); r(7, 11, 10, 2, p.accent); lens(12, 6.5, 2.4); for (let i = 0; i < 3; i++) for (let j = 0; j < 2; j++) r(8.4 + i * 2.8, 15.5 + j * 2.6, 1.7, 1.5, p.ink, .5) },
    slab() { r(6.5, 1.5, 11, 21, p.body, 1.6); r(8, 3, 8, 4.5, '#3A3F47'); lens(11, 5.2, 1.8); o(14.6, 5.2, .7, '#FFF1B8'); r(8, 18, 8, 1.6, p.accent, .4) },
    keyfob() { s += `<circle cx="12" cy="3.4" r="2.4" fill="none" stroke="${p.ink}" stroke-width="1.1"/>`; r(6, 6, 12, 16, p.body, 4); lens(12, 12, 3.2); o(12, 18.6, 1.3, p.accent) },
    webbie() { o(12, 10, 8, p.body); lens(12, 10, 4); r(11, 17, 2, 3, p.ink, 1, .28); r(6, 19.5, 12, 3, p.accent, 1.4) },
    silver() { r(1.5, 6, 21, 13, p.body, 1.8); r(4, 4.4, 4, 1.8, p.accent, .5); lens(14.5, 12.8, 4.6); r(3.4, 8, 4.4, 2.4, '#FDF7DC', .4) },
    nova() { r(1.5, 6, 21, 12.5, p.body, 4); lens(9, 12.3, 4); r(15, 8.2, 5, 3, '#FDF7DC'); o(17.5, 14.6, 1.2, p.accent) },
    tape() { r(1.5, 7, 15, 11, p.body, 1.4); r(16, 9, 6, 6, p.ink, .6); lens(20.8, 12, 1.8); o(5.6, 12.5, 2.2, p.accent); o(11.6, 12.5, 2.2, p.accent); r(3, 4, 9, 2, p.ink, 1, .7) },
    owl() { r(3, 4, 18, 16, p.body, 5); lens(8.4, 11, 3.4); lens(15.6, 11, 3.4); r(9.5, 16.4, 5, 1.6, p.accent, .8) },
    lobby() { r(2, 7, 16, 7, p.body, 1.2); r(1, 5.6, 18.5, 2, p.accent, .6); lens(18, 10.6, 2.8); r(7, 14, 2.4, 5, p.ink, 1, .28); r(4, 18.4, 8.4, 2, p.body) },
    toybit() { r(20, 10.5, 3, 3, p.accent, .6); r(2, 5, 18.5, 14, p.body, 5); lens(8.5, 12, 4); o(15.6, 9.4, 1.4, p.accent); o(15.6, 14.4, 1.4, p.ink); r(5, 19, 4, 2.4, p.ink); r(13.5, 19, 4, 2.4, p.ink) },
  })[shell]()
  return `<svg viewBox="0 0 24 24" aria-hidden="true">${s}</svg>`
}
