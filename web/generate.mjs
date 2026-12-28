// SPDX-License-Identifier: LicenseRef-MITNC-1.0
// Writes public/core.js from the Android app's own source, so both versions run the same cameras and shaders.
// Run with --check to fail when core.js is out of date.
import { readFileSync, writeFileSync } from 'node:fs'

const here = new URL('.', import.meta.url)
const read = f => readFileSync(new URL('../app/src/main/java/app/crumbcam/' + f, here), 'utf8')
const cams = read('Cameras.kt'), glsl = read('Shaders.kt')
const num = s => parseFloat(s)
const need = (list, n, what) => { if (list.length !== n) throw new Error(`Expected ${n} ${what}, found ${list.length}`); return list }
const block = (from, to) => { const i = cams.indexOf(from), j = cams.indexOf(to, i); if (i < 0 || j < 0) throw new Error('Missing ' + from); return cams.slice(i, j) }

const knobs = [...block('enum class Knob', '/** How the finished').matchAll(/^ {4}([A-Z_]+)\("([^"]+)", "([^"]+)"(?:, (-?[\d.]+)f, (-?[\d.]+)f)?\)/gm)]
  .map(m => ({ id: m[1].toLowerCase(), label: m[2], group: m[3], lo: num(m[4] ?? '0'), hi: num(m[5] ?? '1') }))
need(knobs, 29, 'knobs')
const tones = [...block('enum class Tone', '/** A camera').matchAll(/([A-Z]+)\("([^"]+)"\)/g)].map(m => ({ id: m[1].toLowerCase(), label: m[2] }))
need(tones, 4, 'tones')
const shells = Object.fromEntries(need([...block('enum class Shell', 'private fun cam').matchAll(/([A-Z]+)\(0x(\w{6}), 0x(\w{6}), 0x(\w{6})\)/g)], 11, 'shells')
  .map(m => [m[1].toLowerCase(), { body: '#' + m[2], ink: '#' + m[3], accent: '#' + m[4] }]))
const shapes = need([...block('enum class Shape', 'fun size').matchAll(/([A-Z]+)\("([^"]+)", (\d+), (\d+)\)/g)], 5, 'shapes')
  .map(m => ({ id: m[1].toLowerCase(), label: m[2], w: +m[3], h: +m[4] }))
const cameras = need(block('val builtIn', 'fun find').split(/\bcam\(/).slice(1), 11, 'cameras').map(s => {
  const h = s.match(/^"([^"]+)", "([^"]+)", "([^"]+)", "([^"]+)", (\d+), (\d+), Shell\.([A-Z]+), Tone\.([A-Z]+)/)
  if (!h) throw new Error('Cannot read camera: ' + s.slice(0, 60))
  const v = Object.fromEntries(knobs.map(k => [k.id, k.id === 'saturation' ? 1 : 0]))
  for (const k of s.matchAll(/Knob\.([A-Z_]+) to (-?[\d.]+)f/g)) {
    if (!(k[1].toLowerCase() in v)) throw new Error('Unknown knob ' + k[1])
    v[k[1].toLowerCase()] = num(k[2])
  }
  return { id: h[1], name: h[2], year: h[3], blurb: h[4], lines: +h[5], fps: +h[6], shell: h[7].toLowerCase(), tone: h[8].toLowerCase(), knobs: v }
})

const raw = name => { const m = glsl.match(new RegExp(`val ${name} = (HEAD \\+ )?"""([\\s\\S]*?)"""`)); if (!m) throw new Error('Missing shader ' + name); return (m[1] ? head : '') + m[2] }
const head = glsl.match(/val HEAD = """([\s\S]*?)"""/)[1]
const lens = head + glsl.slice(glsl.indexOf('fun lens')).match(/else HEAD\) \+ """([\s\S]*?)"""/)[1].replace(/\$\{if \(external\)[^}]*\}/, 'sampler2D')
const shaders = { vertex: raw('VERTEX'), lens }
for (const n of ['READOUT', 'GLOW', 'LIGHTS', 'STREAK', 'SENSOR', 'DEVELOP', 'FINISH', 'DCT', 'SHOW']) shaders[n.toLowerCase()] = raw(n)
for (const [n, s] of Object.entries(shaders)) if (s.includes('${') || !s.startsWith('#version 300 es')) throw new Error('Bad shader ' + n)

const out = `// SPDX-License-Identifier: LicenseRef-MITNC-1.0
// Generated from the Android source by generate.mjs. Do not edit by hand.
export const KNOBS = ${JSON.stringify(knobs, null, 1)}
export const TONES = ${JSON.stringify(tones)}
export const SHELLS = ${JSON.stringify(shells, null, 1)}
export const SHAPES = ${JSON.stringify(shapes)}
export const CAMERAS = ${JSON.stringify(cameras, null, 1)}
export const SHADERS = {
${Object.entries(shaders).map(([k, v]) => `${k}: \`${v}\``).join(',\n')}
}
`
const file = new URL('public/core.js', here)
if (process.argv.includes('--check')) {
  if (readFileSync(file, 'utf8') !== out) { console.error('core.js is out of date. Run: node generate.mjs'); process.exit(1) }
  console.log('core.js matches the Android source')
} else { writeFileSync(file, out); console.log('Wrote core.js') }
