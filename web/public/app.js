// SPDX-License-Identifier: LicenseRef-MITNC-1.0
import { CAMERAS, KNOBS, SHAPES, SHELLS, TONES } from './core.js'
import { Pipeline, sizeFor } from './engine.js'
import { Recipe, double, enlarge, gadget, gif, makeStamp, shutterSound, strip } from './extras.js'

const $ = id => document.getElementById(id)
const wait = ms => new Promise(r => setTimeout(r, ms))
const MODES = [['photo', 'Photo'], ['video', 'Video'], ['loop', 'Loop'], ['strip', 'Strip'], ['double', 'Double']]
const wide = matchMedia('(min-width: 900px)').matches
const iOS = /iPad|iPhone|iPod/.test(navigator.userAgent) || (navigator.platform === 'MacIntel' && navigator.maxTouchPoints > 1)

const s = {
  cameras: [...CAMERAS], cam: CAMERAS[0], mode: 'photo', shape: SHAPES[matchMedia('(orientation: landscape)').matches ? 1 : 0], flash: false, timer: 0, date: false, sound: true, zoom: 1, crunchy: true,
  front: wide, tuning: false, group: 'Light', source: null, busy: false, counting: false, held: null, recorder: null, shots: [], at: 0,
}

// ---- sound ----
const audio = new (window.AudioContext || window.webkitAudioContext)()
// Loaded now rather than at first use, so the page keeps working after the connection is gone.
const lofiReady = audio.audioWorklet?.addModule('lofi.js').then(() => true, () => false) ?? Promise.resolve(false)
const beep = what => { if (s.sound) audio.resume().then(() => shutterSound(audio, what)).catch(() => {}) }

// ---- the picture ----
let pipe = null, stream = null, stillCanvas = null, due = 0, lastFrame = -1, stampCanvas = null
const asks = []
const video = Object.assign(document.createElement('video'), { muted: true, playsInline: true, autoplay: true })
video.setAttribute('playsinline', '')

function boot() { try { pipe = new Pipeline($('view')); return true } catch (e) { console.error(e); return false } }
$('view').addEventListener('webglcontextlost', e => { e.preventDefault(); pipe = null })
$('view').addEventListener('webglcontextrestored', () => { if (boot() && stillCanvas) pipe.upload(stillCanvas, stillCanvas.width, stillCanvas.height, true) })

function tick(now) {
  requestAnimationFrame(tick)
  if (!pipe || !s.source) return
  const live = s.source === 'camera'
  if (live && (video.readyState < 2 || !video.videoWidth)) return
  const cam = s.cam, lens = s.crunchy ? 1 : s.zoom, gap = 1000 / cam.fps, ready = now >= due - gap / 8
  const [w, h] = sizeFor(s.shape, cam.lines)
  try {
    pipe.size(w, h)
    if (live) {
      if (video.currentTime !== lastFrame) { lastFrame = video.currentTime; pipe.upload(video, video.videoWidth, video.videoHeight, false); pipe.expose(cam, lens) }
      else if (!pipe.have) pipe.expose(cam, lens)
    } else if (ready || asks.length) pipe.expose(cam, lens)
    if (!ready && !asks.length) return
    due = Math.max(due + gap, now - gap / 2)
    const ask = asks.shift()
    // The selfie view is mirrored, so its date stamp only goes on the saved picture.
    const stamp = s.date && (ask || !mirrored() || s.recorder) ? stampCanvas : null
    pipe.develop(cam, { time: now / 1000 % 1000, flash: !!ask?.flash, zoom: s.zoom / lens, stamp })
    pipe.show()
    ask?.done(pipe.picture())
  } catch (e) { console.error(e); s.source = null; cover('The picture stopped.', 'Reload the page to start again.', false) }
}
const mirrored = () => s.source === 'camera' && s.front
const grab = (flash = false) => new Promise((done, fail) => {
  const ask = { flash, done }; asks.push(ask)
  setTimeout(() => { const i = asks.indexOf(ask); if (i >= 0) { asks.splice(i, 1); fail(new Error('The camera is not ready yet')) } }, 5000)
})

// ---- camera and photos ----
function cover(title, text, buttons = true) { $('cover-title').textContent = title; $('cover-text').textContent = text; $('allow').hidden = $('still').hidden = !buttons; $('cover').hidden = false; draw() }
function stopCamera() { stream?.getTracks().forEach(t => t.stop()); stream = null; video.srcObject = null }

let opening = 0
async function openCamera() {
  const turn = ++opening
  if (!navigator.mediaDevices?.getUserMedia) return cover('This browser has no camera access.', 'Open the page in Safari or Chrome, or use a photo.')
  stopCamera()
  try {
    const got = await navigator.mediaDevices.getUserMedia({ audio: false, video: { facingMode: { ideal: s.front ? 'user' : 'environment' }, width: { ideal: 1600 }, height: { ideal: 1200 }, frameRate: { ideal: 30 } } })
    if (turn !== opening) return got.getTracks().forEach(t => t.stop())
    stream = got; const track = got.getVideoTracks()[0]
    // Laptops only have the one that faces you, whatever was asked for.
    const facing = track.getSettings?.().facingMode
    if (facing) s.front = facing === 'user'; else if (wide) s.front = true
    track.addEventListener('ended', () => { if (stream === got && !document.hidden) { s.source = null; cover('The camera was disconnected.', 'Allow it again to keep going.') } })
    video.srcObject = got; await video.play()
    if (turn !== opening) return
    stillCanvas = null; s.source = 'camera'; lastFrame = -1; pipe.forget(); $('cover').hidden = true
  } catch (e) {
    if (turn !== opening) return
    s.source = null
    const no = e.name === 'NotAllowedError', none = e.name === 'NotFoundError' || e.name === 'OverconstrainedError'
    cover(no ? 'The browser blocked the camera.' : none ? 'No camera found.' : 'The camera did not start.',
      no ? 'Allow it in the browser\'s site settings, then try again.' : none ? 'You can still use a photo.' : 'Another app may be using it. Close that app and try again.')
  }
  draw()
}

async function openPhoto(file) {
  if (!file) return
  const url = URL.createObjectURL(file)
  try {
    const img = new Image(); img.src = url; await img.decode()
    const k = Math.min(1, 2400 / Math.max(img.naturalWidth, img.naturalHeight))
    const c = document.createElement('canvas'); c.width = Math.round(img.naturalWidth * k); c.height = Math.round(img.naturalHeight * k)
    c.getContext('2d').drawImage(img, 0, 0, c.width, c.height)
    opening++; stopCamera(); stillCanvas = c
    // Pick the shape that crops the least.
    s.shape = SHAPES.reduce((a, b) => Math.abs(Math.log(b.w / b.h * c.height / c.width)) < Math.abs(Math.log(a.w / a.h * c.height / c.width)) ? b : a)
    if (s.mode === 'strip' || s.mode === 'video') s.mode = 'photo'
    pipe.upload(c, c.width, c.height, true); pipe.forget(); s.source = 'photo'; s.zoom = 1; $('cover').hidden = true; draw()
  } catch { toast('That file did not open as a picture.') } finally { URL.revokeObjectURL(url) }
}

// ---- taking pictures ----
const toBlob = (c, type = 'image/jpeg') => new Promise((ok, no) => c.toBlob(b => b ? ok(b) : no(new Error('The browser could not make the file')), type, .95))
const exportSize = c => Math.min(c.width, c.height) >= 900 ? 1 : 2
function blink() { beep(s.cam.shell); $('frame').classList.add('blink'); setTimeout(() => $('frame').classList.remove('blink'), 90) }

function keep(blob, ext, thumb) {
  const d = new Date(), p = n => String(n).padStart(2, '0')
  const name = `Crumbcam-${s.cam.name.replace(/[^\p{L}\p{N}]+/gu, '-')}-${d.getFullYear()}${p(d.getMonth() + 1)}${p(d.getDate())}-${p(d.getHours())}${p(d.getMinutes())}${p(d.getSeconds())}.${ext}`
  if (!s.shots.length) toast('Tap the small picture to see it and save it.')
  s.shots.unshift({ file: new File([blob], name, { type: blob.type }), url: URL.createObjectURL(blob), thumb: thumb.toDataURL('image/jpeg', .7), saved: false })
}
const keepPicture = async c => keep(await toBlob(enlarge(c, exportSize(c))), 'jpg', enlarge(c, 160 / Math.min(c.width, c.height)))

const torch = async on => { try { await stream?.getVideoTracks()[0]?.applyConstraints({ advanced: [{ torch: on }] }) } catch {} }
const hasTorch = () => !!stream?.getVideoTracks()[0]?.getCapabilities?.().torch
async function lit() {
  if (!s.flash || s.source !== 'camera') { const c = await grab(s.flash); blink(); return c }
  try {
    if (s.front) $('white').hidden = false; else await torch(true)
    await wait(s.front ? 550 : 420)
    const c = await grab(true); blink(); return c
  } finally { $('white').hidden = true; if (!s.front) torch(false) }
}
let cancelled = false
async function countdown(n) {
  s.counting = true
  for (; n > 0 && !cancelled; n--) { $('count').textContent = n; beep('tick'); await wait(1000) }
  $('count').textContent = ''; s.counting = false
  if (cancelled) throw new Error('cancelled')
}

async function shutter() {
  if (s.recorder) return stopVideo()
  if (s.counting) { cancelled = true; return }
  if (skipMic) return skipMic()
  if (s.busy || !s.source) return
  if (hush()) dials()
  s.busy = true; cancelled = false; stampCanvas = makeStamp(); draw()
  try {
    await countdown(s.timer)
    if (s.mode === 'photo') await keepPicture(await lit())
    else if (s.mode === 'video') await startVideo()
    else if (s.mode === 'loop') {
      const step = Math.max(110, 1000 / s.cam.fps), frames = []; blink()
      for (let i = 0; i < 14; i++) {
        tag(`Hold still or move, ${14 - i}`); const c = await grab(), m = Math.min(c.width, c.height)
        frames.push(enlarge(c, m > 480 ? 480 / m : Math.max(1, 480 / m | 0))); await wait(Math.max(0, step - 1000 / s.cam.fps))
      }
      tag(''); $('saving').hidden = false
      keep(await gif([...frames, ...frames.slice(1, -1).reverse()], step), 'gif', enlarge(frames[0], 160 / Math.min(frames[0].width, frames[0].height)))
    } else if (s.mode === 'strip') {
      const four = []
      for (let i = 1; i <= 4; i++) { tag(`Photo ${i} of 4`); if (i > 1 || !s.timer) await countdown(2); four.push(await lit()) }
      await keepPicture(strip(four))
    } else {
      const c = await lit()
      if (!s.held) { s.held = c; const g = $('held'); g.width = c.width; g.height = c.height; g.getContext('2d').drawImage(c, 0, 0) }
      else { const a = s.held; s.held = null; await keepPicture(double(a, c)) }
    }
  } catch (e) { if (e.message !== 'cancelled') { console.error(e); toast(e.message || 'That one did not work.') } }
  s.busy = false; $('saving').hidden = true; tag(''); draw()
}

const lofi = () => new AudioWorkletNode(audio, 'lofi', { numberOfOutputs: 1, outputChannelCount: [1], channelCount: 1, channelCountMode: 'explicit', processorOptions: { knobs: s.cam.knobs } })

// "Hear it": records three seconds of the plain microphone, then loops them through the camera while the sliders move.
const RAW = { echoCancellation: false, noiseSuppression: false, autoGainControl: false }
let hear = null
function hush() { const h = hear; hear = null; h?.end?.(); h?.mic?.getTracks().forEach(t => t.stop()); h?.from?.stop(); h?.node?.disconnect(); return !!h }
async function hearIt() {
  if (hush()) return dials()
  const h = hear = { text: 'Allow the microphone' }, say = t => { h.text = t; if (hear === h) dials() }
  say(h.text)
  try {
    if (!window.MediaRecorder || !await lofiReady) throw new Error('This browser cannot play the camera sound here. Videos still have it.')
    const on = audio.resume(), got = await navigator.mediaDevices.getUserMedia({ audio: RAW })
    if (hear !== h) return got.getTracks().forEach(t => t.stop())
    h.mic = got; const rec = new MediaRecorder(got), chunks = []
    rec.ondataavailable = e => chunks.push(e.data)
    const over = new Promise(r => { rec.onstop = r }); rec.start()
    for (let n = 3; n > 0 && hear === h; n--) { say(`Say something, ${n}`); await Promise.race([wait(1000), new Promise(r => { h.end = r })]) }
    rec.stop(); await over; got.getTracks().forEach(t => t.stop())
    if (hear !== h) return
    const clip = await audio.decodeAudioData(await new Blob(chunks, { type: rec.mimeType }).arrayBuffer()); await Promise.race([on, wait(1500)])
    if (hear !== h) return
    h.node = lofi(); h.from = new AudioBufferSourceNode(audio, { buffer: clip, loop: true }); h.from.connect(h.node).connect(audio.destination); h.from.start()
    say('Stop')
  } catch (e) { if (hear !== h) return; hush(); dials(); toast(e.name === 'NotAllowedError' ? 'The browser blocked the microphone.' : e.name === 'NotFoundError' ? 'No microphone found.' : e.message || 'That did not work.') }
}

let mic = null, clock = 0, skipMic = null
/** Asks for the microphone. A second tap on the shutter stops waiting for an answer. */
async function askMic() {
  tag('Allow the microphone, or tap again for no sound')
  const asked = navigator.mediaDevices.getUserMedia({ audio: RAW })
  let skipped = false
  asked.then(m => { if (skipped) m.getTracks().forEach(t => t.stop()) }, () => {})
  try { return await Promise.race([asked, new Promise((_, no) => { skipMic = () => { skipped = true; no(new Error('skipped')) } })]) } finally { skipMic = null; tag('') }
}
async function startVideo() {
  if (!window.MediaRecorder || !$('view').captureStream) throw new Error('This browser cannot record video. Photos and loops still work.')
  const type = ['video/mp4;codecs=avc1.42E01E,mp4a.40.2', 'video/mp4', 'video/webm;codecs=vp9,opus', 'video/webm'].find(t => MediaRecorder.isTypeSupported(t))
  const out = $('view').captureStream(30), chunks = []
  let node = null
  try {
    mic = await askMic()
    await Promise.race([audio.resume(), wait(1500)])
    if (audio.state !== 'running') throw new Error('no audio')
    const from = audio.createMediaStreamSource(mic), to = audio.createMediaStreamDestination()
    if (await lofiReady) { node = lofi(); from.connect(node).connect(to) } else from.connect(to)
    out.addTrack(to.stream.getAudioTracks()[0])
  } catch { mic?.getTracks().forEach(t => t.stop()); mic = null; toast('Recording without sound.') }
  const rec = new MediaRecorder(out, { mimeType: type, videoBitsPerSecond: 6e6 }), thumb = enlarge(await grab(), .5)
  rec.ondataavailable = e => { if (e.data.size) chunks.push(e.data) }
  rec.onstop = () => {
    clearInterval(clock); mic?.getTracks().forEach(t => t.stop()); mic = null; node?.disconnect(); out.getTracks().forEach(t => t.stop()); torch(false)
    const blob = new Blob(chunks, { type: (rec.mimeType || type).split(';')[0] })
    s.recorder = null; beep('tick')
    if (blob.size) keep(blob, blob.type.includes('mp4') ? 'mp4' : 'webm', thumb); else toast('That clip was too short to save.')
    draw()
  }
  if (s.flash && !s.front) torch(true)
  rec.start(500); s.recorder = rec
  const t0 = Date.now(), show = () => { const n = (Date.now() - t0) / 1000 | 0; tag(`Recording ${n / 60 | 0}:${String(n % 60).padStart(2, '0')}`, true) }
  clock = setInterval(show, 250)
}
function stopVideo() { if (s.recorder?.state === 'recording') s.recorder.stop() }

// ---- your pictures ----
function showShot() {
  const x = s.shots[s.at], box = $('picture')
  if (!x) return $('viewer').close()
  const clip = x.file.type.startsWith('video'), el = document.createElement(clip ? 'video' : 'img')
  if (clip) Object.assign(el, { controls: true, playsInline: true, loop: true }); else el.alt = x.file.name
  el.src = x.url; box.replaceChildren(el)
  $('where').textContent = `${s.at + 1} of ${s.shots.length}`; $('newer').disabled = s.at === 0; $('older').disabled = s.at === s.shots.length - 1
  $('note').textContent = x.saved ? 'Saved' : 'Only in this tab until you save it'
}
async function save() {
  const x = s.shots[s.at]
  // Downloads on an iPhone land in Files. The share sheet offers Photos.
  if (iOS && navigator.canShare?.({ files: [x.file] })) {
    try { await navigator.share({ files: [x.file] }) } catch (e) { if (e.name === 'AbortError') return; $('note').textContent = 'Sharing did not open. Press and hold the picture to save it.'; return }
  } else { const a = document.createElement('a'); a.href = x.url; a.download = x.file.name; document.body.append(a); a.click(); a.remove() }
  x.saved = true; showShot()
}

// ---- interface ----
let toastTimer = 0
function toast(t) { $('toast').textContent = t; $('toast').hidden = false; clearTimeout(toastTimer); toastTimer = setTimeout(() => { $('toast').hidden = true }, 4000) }
function tag(t, live = false) {
  if (!t && s.mode === 'double' && s.source) t = s.held ? 'Now the second, on top' : 'Take the first exposure'
  $('tag').textContent = t; $('tag').hidden = !t; $('tag').classList.toggle('live', live)
}
const key = (text, on, click) => { const b = document.createElement('button'); b.className = 'key' + (on ? ' on' : ''); b.textContent = text; if (on !== null) b.setAttribute('aria-pressed', on); b.onclick = click; return b }
const original = () => s.cameras.find(c => c.id === s.cam.id)
const tweaked = () => s.cam !== original()
function pick(c) { s.cam = c; pipe?.forget(); hear?.node?.port.postMessage(c.knobs); draw() }

function shelf() {
  $('shelf').replaceChildren(...s.cameras.map(c => {
    const make = (tag, text = '') => Object.assign(document.createElement(tag), { textContent: text }), b = make('button'), tray = make('span'), words = make('div')
    b.className = 'cam'; b.dataset.id = c.id; tray.innerHTML = gadget(c.shell)
    words.append(make('b', c.name), ' ', make('small', c.year), make('p', c.blurb)); b.append(tray, words)
    b.onclick = () => { pick(c); $('picker').close() }; return b
  }))
}

function dial(label, v, lo, hi, step, shown, change) {
  const row = document.createElement('label'), n = document.createElement('span'), r = document.createElement('input'), o = document.createElement('output')
  row.className = 'dial'; n.textContent = label; Object.assign(r, { type: 'range', min: lo, max: hi, step }); r.value = v; o.textContent = shown(v)
  r.oninput = () => { change(+r.value); o.textContent = shown(+r.value); groups(); title() }
  row.append(n, r, o); return row
}
function groups() {
  const names = [...new Set(KNOBS.map(k => k.group)), 'Body']
  $('groups').replaceChildren(...names.map(g => key(g, g === s.group, () => { if (g !== 'Sound') hush(); s.group = g; groups(); dials() })),
    ...(tweaked() ? [key('Reset', null, () => { pick(original()); dials() })] : []),
    key('Copy recipe link', null, copyRecipe), key('Paste recipe', null, () => $('paste').showModal()))
}
function dials() {
  const tweak = o => { s.cam = { ...s.cam, ...o }; hear?.node?.port.postMessage(s.cam.knobs) }, more = []
  if (s.group === 'Sound') { const b = key(hear?.text ?? 'Hear it', !!hear, hearIt), n = document.createElement('p'); b.id = 'hear'; n.textContent = 'Videos use this sound.'; const row = document.createElement('div'); row.className = 'hear'; row.append(b, n); more.push(row) }
  if (s.group !== 'Body') return $('dials').replaceChildren(...more, ...KNOBS.filter(k => k.group === s.group).map(k =>
    dial(k.label, s.cam.knobs[k.id], k.lo, k.hi, .01, v => Math.round(v * 100), v => tweak({ knobs: { ...s.cam.knobs, [k.id]: v } }))))
  const tones = document.createElement('div'); tones.className = 'scroll'
  tones.append(...TONES.map(t => key(t.label, s.cam.tone === t.id, () => { tweak({ tone: t.id }); draw(); dials() })))
  $('dials').replaceChildren(
    dial('Sensor lines', s.cam.lines, 96, 1200, 16, v => sizeFor(SHAPES[0], v).join('×'), v => tweak({ lines: v })),
    dial('Frames a second', s.cam.fps, 2, 30, 1, v => v, v => tweak({ fps: v })), tones)
}
async function copyRecipe() {
  // The recipe sits after the #, a part of the address that browsers never send to the server.
  const link = `${location.origin}${location.pathname}#${encodeURIComponent(Recipe.write(s.cam))}`
  try { await navigator.clipboard.writeText(link); toast('Link copied. Anyone who opens it gets this camera.') } catch { $('recipe').value = Recipe.write(s.cam); $('paste').showModal(); $('recipe').select() }
}
function readRecipe(text) {
  let t = text.trim(); if (t.includes('#')) t = t.slice(t.indexOf('#') + 1)
  try { t = decodeURIComponent(t) } catch {}
  const c = Recipe.read(t); if (!c) return false
  s.cameras.unshift(c); shelf(); pick(c); if (s.tuning) dials(); return true
}

const noPictures = $('last').firstElementChild
function title() { $('name').textContent = s.cam.name; $('blurb').textContent = tweaked() ? 'Changed from the original' : '' }
const label = (id, text) => { $(id).title = text; $(id).setAttribute('aria-label', text) }
function set(id, on, text) { const e = $(id); e.classList.toggle('on', on); if (text) label(id, text); else e.setAttribute('aria-checked', on) }
function draw() {
  const p = SHELLS[s.cam.shell], css = document.documentElement.style, rec = !!s.recorder, locked = rec || s.busy
  css.setProperty('--body', p.body); css.setProperty('--ink', p.ink); css.setProperty('--accent', p.accent)
  const [r, g, b] = [1, 3, 5].map(i => parseInt(p.accent.slice(i, i + 2), 16) / 255); css.setProperty('--on-accent', r * .3 + g * .59 + b * .11 > .55 ? '#14181C' : '#fff')
  document.querySelector('meta[name=theme-color]').content = p.body
  title(); label('kit', `Camera: ${s.cam.name}. Choose another`); if ($('kit').dataset.shell !== s.cam.shell) { $('kit').dataset.shell = s.cam.shell; $('kit').innerHTML = gadget(s.cam.shell) }
  set('flash', s.flash, s.flash ? 'Flash on' : 'Flash off'); set('timer', !!s.timer, s.timer ? `Timer, ${s.timer} seconds` : 'Timer off'); set('tune', s.tuning, s.tuning ? 'Done tuning' : 'Tune this camera')
  set('date', s.date); set('sound', s.sound); set('crunchy', s.crunchy); showZoom()
  $('timer').lastElementChild.textContent = s.timer ? `${s.timer}s` : ''; $('shape').lastElementChild.textContent = `${s.shape.w}:${s.shape.h}`; label('shape', `Shape, ${s.shape.label}`)
  $('frame').style.setProperty('--r', s.shape.w / s.shape.h); $('frame').classList.toggle('mirror', mirrored()); $('frame').classList.toggle('off', !$('cover').hidden)
  $('held').hidden = !s.held; $('held').style.transform = mirrored() ? 'scaleX(-1)' : ''
  for (const e of $('shelf').children) { const on = e.dataset.id === s.cam.id; e.classList.toggle('on', on); e.setAttribute('aria-pressed', on); e.disabled = locked }
  $('modes').replaceChildren(...MODES.map(([id, label]) => { const k = key(label, s.mode === id, () => { s.mode = id; s.held = null; draw() }); k.disabled = locked || (s.source === 'photo' && ['video', 'strip'].includes(id)); return k }))
  $('modes').hidden = s.tuning; $('tuning').hidden = !s.tuning
  for (const id of ['burger', 'kit', 'shape', 'tune', 'flip', 'last', 'timer', 'flash']) $(id).disabled = locked
  $('flip').classList.toggle('photo', s.source === 'photo'); label('flip', s.source === 'photo' ? 'Back to the camera' : s.front ? 'Switch to the back camera' : 'Switch to the selfie camera')
  $('shutter').disabled = !s.source; $('shutter').className = (s.mode === 'video' ? 'video' : '') + (rec ? ' live' : ''); $('shutter').setAttribute('aria-label', rec ? 'Stop recording' : s.mode === 'video' ? 'Start recording' : 'Take photo')
  const top = s.shots[0], img = $('last').querySelector('img')
  if (!top) $('last').replaceChildren(noPictures)
  else if (img?.src !== top.thumb) { const i = new Image(); i.src = top.thumb; i.alt = ''; $('last').replaceChildren(i) }
  if (!rec && !s.busy) tag('')
}

// ---- zoom, by pinch, wheel, keys or the button ----
function showZoom() { const t = `${s.zoom.toFixed(1).replace('.0', '')}×`; $('zoom').textContent = t; $('zoom').hidden = !s.source || !$('cover').hidden; label('zoom', `Zoom ${t}`) }
function zoomTo(z) { if (!s.source) return; s.zoom = Math.min(8, Math.max(1, z)); showZoom() }
const fingers = new Map()
const spread = () => { const [a, b] = [...fingers.values()]; return Math.hypot(a.x - b.x, a.y - b.y) }
$('frame').addEventListener('pointerdown', e => { if (e.pointerType === 'touch') fingers.set(e.pointerId, { x: e.clientX, y: e.clientY }) })
addEventListener('pointermove', e => {
  if (!fingers.has(e.pointerId)) return
  const was = fingers.size === 2 && spread(); fingers.set(e.pointerId, { x: e.clientX, y: e.clientY })
  if (was > 10) zoomTo(s.zoom * spread() / was)
})
for (const end of ['pointerup', 'pointercancel']) addEventListener(end, e => fingers.delete(e.pointerId))
// A pinch on a trackpad arrives as a wheel with ctrl held, in smaller steps.
$('frame').addEventListener('wheel', e => { if (s.source) { e.preventDefault(); zoomTo(s.zoom * Math.exp(-e.deltaY * (e.deltaMode ? 16 : 1) * (e.ctrlKey ? .01 : .002))) } }, { passive: false })
$('zoom').onclick = () => zoomTo(s.zoom < 1.95 ? 2 : s.zoom < 3.95 ? 4 : s.zoom < 7.95 ? 8 : 1)
$('crunchy').onclick = () => { s.crunchy = !s.crunchy; draw() }

$('allow').onclick = openCamera
$('still').onclick = $('import').onclick = () => $('file').click()
$('file').onchange = e => { openPhoto(e.target.files[0]); e.target.value = '' }
$('flash').onclick = () => { s.flash = !s.flash; if (s.flash && s.source === 'camera' && !s.front && !hasTorch()) { s.flash = false; toast('This browser cannot switch on the light. Selfies can use a white screen instead.') } draw() }
$('timer').onclick = () => { s.timer = { 0: 3, 3: 10, 10: 0 }[s.timer]; draw() }
$('shape').onclick = () => { s.shape = SHAPES[(SHAPES.indexOf(s.shape) + 1) % SHAPES.length]; s.held = null; draw() }
$('date').onclick = () => { s.date = !s.date; stampCanvas = makeStamp(); draw() }
$('sound').onclick = () => { s.sound = !s.sound; draw() }
$('tune').onclick = () => { hush(); s.tuning = !s.tuning; draw(); if (s.tuning) { groups(); dials() } }
$('flip').onclick = () => { if (s.source !== 'photo') s.front = !s.front; s.flash = false; s.held = null; s.zoom = 1; openCamera() }
$('shutter').onclick = shutter
$('last').onclick = () => { if (s.shots.length) { s.at = 0; showShot(); $('viewer').showModal() } else toast('Pictures you take show up here.') }
$('newer').onclick = () => { s.at--; showShot() }
$('older').onclick = () => { s.at++; showShot() }
$('save').onclick = save
$('delete').onclick = () => { const [x] = s.shots.splice(s.at, 1); URL.revokeObjectURL(x.url); s.at = Math.min(s.at, s.shots.length - 1); showShot(); draw() }
$('viewer').addEventListener('close', () => $('picture').replaceChildren())
$('private').onclick = () => $('about').showModal()
$('kit').onclick = () => { $('picker').showModal(); const on = $('shelf').querySelector('.on'); on?.scrollIntoView({ block: 'nearest' }); on?.focus({ preventScroll: true }) }
$('picker').addEventListener('click', e => { if (e.target === $('picker')) $('picker').close() })
$('paste-open').onclick = () => $('paste').showModal()
$('burger').onclick = () => {
  const m = $('menu'), at = $('burger').getBoundingClientRect(); m.showModal()
  m.style.left = `${Math.max(8, Math.min(at.left, innerWidth - m.offsetWidth - 8))}px`; m.style.top = `${Math.max(8, Math.min(at.bottom + 6, innerHeight - m.offsetHeight - 8))}px`
}
// Switches stay open so the change can be seen. Everything else, and a tap outside, closes the menu.
$('menu').addEventListener('click', e => { if (e.target === $('menu') || e.target.closest('button:not([role=switch]), a')) $('menu').close() })
addEventListener('resize', () => $('menu').close())
$('use-recipe').onclick = () => { if (readRecipe($('recipe').value)) { $('recipe').value = ''; $('paste').close() } else toastIn('That is not a Crumbcam recipe.') }
function toastIn(t) { $('paste-title').textContent = t; setTimeout(() => { $('paste-title').textContent = 'Paste a recipe' }, 3000) }
document.querySelectorAll('[data-close]').forEach(b => { b.onclick = () => b.closest('dialog').close() })
addEventListener('keydown', e => { if (!e.ctrlKey && !e.metaKey && !e.target.closest('input, textarea, dialog') && ['+', '=', '-'].includes(e.key)) zoomTo(s.zoom * (e.key === '-' ? .8 : 1.25)) })
addEventListener('keydown', e => { if (e.code === 'Space' && !e.target.closest('button, a, input, textarea, dialog')) { e.preventDefault(); shutter() } })
addEventListener('beforeunload', e => { if (s.recorder || s.shots.some(x => !x.saved)) e.preventDefault() })
addEventListener('hashchange', () => { if (location.hash) readRecipe(location.hash) })
document.addEventListener('visibilitychange', () => { if (document.hidden && hear?.from) { hush(); dials() } if (!document.hidden && s.source === 'camera') { if (stream?.getVideoTracks()[0]?.readyState === 'ended') openCamera(); else video.play().catch(() => {}) } })

// Turning the phone turns the picture too.
matchMedia('(orientation: landscape)').addEventListener('change', e => {
  if (s.recorder || s.busy || s.source === 'photo') return
  const to = (e.matches ? { tall: 'wide', phone: 'cinema' } : { wide: 'tall', cinema: 'phone' })[s.shape.id]
  if (to) { s.shape = SHAPES.find(x => x.id === to); s.held = null; draw() }
})

// ---- home screen and offline ----
const installed = matchMedia('(display-mode: standalone)').matches || navigator.standalone === true
$('home-open').hidden = installed
const device = iOS ? 'ios' : /Android/.test(navigator.userAgent) ? 'android' : 'desktop'
document.querySelectorAll('#home section').forEach(x => { x.hidden = device !== 'desktop' && x.dataset.for !== device })
if (device === 'desktop') $('home').querySelector('section').before($('home').querySelector('[data-for=desktop]'))
let offer = null
addEventListener('beforeinstallprompt', e => { e.preventDefault(); offer = e; $('home-add').hidden = false })
addEventListener('appinstalled', () => { $('home-add').hidden = true; $('home-open').hidden = true; $('home').close() })
$('home-add').onclick = async () => { const o = offer; offer = null; $('home-add').hidden = true; await o?.prompt() }
$('home-open').onclick = () => $('home').showModal()
const helper = navigator.serviceWorker
if (helper) {
  const first = !helper.controller
  helper.ready.then(() => { $('home-ready').textContent = 'Ready: this copy already works offline.'; if (first && installed) toast('Crumbcam now works offline.') })
  const keep = () => helper.register('sw.js', { updateViaCache: 'none' }).catch(() => {})
  if (document.readyState === 'complete') keep(); else addEventListener('load', keep)
}

shelf(); draw()
if (location.hash) readRecipe(location.hash)
if (boot()) requestAnimationFrame(tick); else cover('This browser cannot run the cameras.', 'Crumbcam needs WebGL 2. Try a newer Safari, Chrome or Firefox.', false)
