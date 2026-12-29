// SPDX-License-Identifier: LicenseRef-MITNC-1.0
// The WebGL 2 twin of Pipeline.kt. Same passes, same order, same shaders.
import { SHADERS, TONES } from './core.js'

const LAYERS = 5
const round16 = x => Math.max(16, Math.round(x / 16) * 16)

/** Picture size for a shape. Both sides are multiples of 16 so JPEG blocks and video encoders line up. */
export function sizeFor(shape, lines) {
  const s = round16(lines)
  return shape.w <= shape.h ? [s, round16(s * shape.h / shape.w)] : [round16(s * shape.w / shape.h), s]
}

export class Pipeline {
  constructor(canvas) {
    const gl = canvas.getContext('webgl2', { alpha: false, antialias: false, depth: false, powerPreference: 'high-performance' })
    if (!gl) throw new Error('no-webgl')
    this.gl = gl
    this.half = !!(gl.getExtension('EXT_color_buffer_float') || gl.getExtension('EXT_color_buffer_half_float'))
    this.programs = Object.fromEntries(Object.keys(SHADERS).filter(n => n !== 'vertex').map(n => [n, this.program(n)]))
    gl.bindVertexArray(gl.createVertexArray())
    gl.disable(gl.BLEND); gl.disable(gl.DEPTH_TEST); gl.disable(gl.DITHER)
    this.w = this.h = this.head = this.have = 0
    this.stampTex = gl.createTexture(); this.stamp = null
    gl.bindTexture(gl.TEXTURE_2D, this.stampTex)
    gl.texImage2D(gl.TEXTURE_2D, 0, gl.RGBA, 1, 1, 0, gl.RGBA, gl.UNSIGNED_BYTE, new Uint8Array(4)); this.clamp(gl.TEXTURE_2D, false)
  }

  program(name) {
    const gl = this.gl, id = gl.createProgram()
    for (const [type, src] of [[gl.VERTEX_SHADER, SHADERS.vertex], [gl.FRAGMENT_SHADER, SHADERS[name]]]) {
      const s = gl.createShader(type); gl.shaderSource(s, src); gl.compileShader(s)
      if (!gl.getShaderParameter(s, gl.COMPILE_STATUS) && !gl.isContextLost()) throw new Error(`Shader ${name}: ${gl.getShaderInfoLog(s)}`)
      gl.attachShader(id, s); gl.deleteShader(s)
    }
    gl.linkProgram(id)
    if (!gl.getProgramParameter(id, gl.LINK_STATUS) && !gl.isContextLost()) throw new Error(`Link ${name}: ${gl.getProgramInfoLog(id)}`)
    const at = new Map()
    const loc = n => { if (!at.has(n)) at.set(n, gl.getUniformLocation(id, n)); return at.get(n) }
    return {
      id,
      f: (n, ...v) => gl[`uniform${v.length}f`](loc(n), ...v),
      i: (n, v) => gl.uniform1i(loc(n), v),
      u: (n, v) => gl.uniform1ui(loc(n), v >>> 0),
      m: (n, v) => gl.uniformMatrix4fv(loc(n), false, v),
      tex: (n, unit, t, target = gl.TEXTURE_2D) => { gl.activeTexture(gl.TEXTURE0 + unit); gl.bindTexture(target, t); gl.uniform1i(loc(n), unit) },
    }
  }

  clamp(target, linear) {
    const gl = this.gl, f = linear ? gl.LINEAR : gl.NEAREST
    gl.texParameteri(target, gl.TEXTURE_MIN_FILTER, f); gl.texParameteri(target, gl.TEXTURE_MAG_FILTER, f)
    gl.texParameteri(target, gl.TEXTURE_WRAP_S, gl.CLAMP_TO_EDGE); gl.texParameteri(target, gl.TEXTURE_WRAP_T, gl.CLAMP_TO_EDGE)
  }

  target(w, h, half) {
    const gl = this.gl, tex = gl.createTexture(), fbo = gl.createFramebuffer()
    gl.activeTexture(gl.TEXTURE0); gl.bindTexture(gl.TEXTURE_2D, tex)
    gl.texStorage2D(gl.TEXTURE_2D, 1, half ? gl.RGBA16F : gl.RGBA8, w, h); this.clamp(gl.TEXTURE_2D, true)
    gl.bindFramebuffer(gl.FRAMEBUFFER, fbo)
    gl.framebufferTexture2D(gl.FRAMEBUFFER, gl.COLOR_ATTACHMENT0, gl.TEXTURE_2D, tex, 0)
    return { w, h, tex, fbo }
  }

  size(w, h) {
    if (w === this.w && h === this.h) return
    const gl = this.gl
    this.free(); this.w = w; this.h = h
    this.ring = gl.createTexture(); gl.activeTexture(gl.TEXTURE0); gl.bindTexture(gl.TEXTURE_2D_ARRAY, this.ring)
    gl.texStorage3D(gl.TEXTURE_2D_ARRAY, 1, gl.RGBA8, w, h, LAYERS); this.clamp(gl.TEXTURE_2D_ARRAY, false)
    this.ringFbo = gl.createFramebuffer()
    const half = this.half, gw = Math.max(w / 6 | 0, 16), gh = Math.max(h / 6 | 0, 16), sw = Math.max(w / 4 | 0, 16)
    this.t = {
      a: this.target(w, h, half), b: this.target(w, h, half), spare: this.target(w, h, half), out: this.target(w, h, false),
      g1: this.target(gw, gh, half), g2: this.target(gw, gh, half), spots: this.target(sw, 160, half), col: this.target(sw, 160, half),
    }
    this.forget()
  }

  forget() { this.have = 0; this.head = 0 }

  /** Loads a video frame or picture. Stills get mipmaps, because they can be far bigger than the sensor. */
  upload(source, w, h, still) {
    const gl = this.gl
    if (this.srcTex && this.srcStill !== still) { gl.deleteTexture(this.srcTex); this.srcTex = null }
    const fresh = !this.srcTex
    if (fresh) { this.srcTex = gl.createTexture(); this.srcStill = still }
    gl.activeTexture(gl.TEXTURE0); gl.bindTexture(gl.TEXTURE_2D, this.srcTex)
    gl.pixelStorei(gl.UNPACK_FLIP_Y_WEBGL, false); gl.pixelStorei(gl.UNPACK_PREMULTIPLY_ALPHA_WEBGL, false)
    gl.texImage2D(gl.TEXTURE_2D, 0, gl.RGBA, gl.RGBA, gl.UNSIGNED_BYTE, source)
    if (fresh) this.clamp(gl.TEXTURE_2D, true)
    if (still) { gl.generateMipmap(gl.TEXTURE_2D); gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MIN_FILTER, gl.LINEAR_MIPMAP_LINEAR) }
    this.srcW = w; this.srcH = h
  }

  /** Exposes the loaded picture onto the sensor, cropped to fill it. A lens above 1 crops closer, for clean zoom. */
  expose(cam, lens = 1) {
    const gl = this.gl, { w, h } = this, p = this.programs.lens
    this.head = (this.head + 1) % LAYERS; this.have = Math.min(this.have + 1, LAYERS)
    gl.useProgram(p.id); p.tex('uTex', 0, this.srcTex)
    gl.bindFramebuffer(gl.FRAMEBUFFER, this.ringFbo)
    gl.framebufferTextureLayer(gl.FRAMEBUFFER, gl.COLOR_ATTACHMENT0, this.ring, 0, this.head)
    gl.viewport(0, 0, w, h)
    const k = Math.min(this.srcW / w, this.srcH / h) / lens, x = w * k / this.srcW, y = -h * k / this.srcH
    p.m('uM', [x, 0, 0, 0, 0, y, 0, 0, 0, 0, 1, 0, .5 - .5 * x, .5 - .5 * y, 0, 1])
    p.f('uSize', w, h); p.i('uClean', 0)
    p.f('uBlur', cam.knobs.blur); p.f('uDistort', cam.knobs.distort); p.f('uFringe', cam.knobs.fringe)
    gl.drawArrays(gl.TRIANGLES, 0, 3)
  }

  run(name, to, from, setup) {
    const gl = this.gl, p = this.programs[name]
    gl.useProgram(p.id)
    if (from) p.tex('uTex', 0, from.tex)
    p.f('uSize', to.w, to.h); setup?.(p)
    gl.bindFramebuffer(gl.FRAMEBUFFER, to.fbo); gl.viewport(0, 0, to.w, to.h)
    gl.drawArrays(gl.TRIANGLES, 0, 3)
  }

  develop(cam, { time, seed = Math.random() * 2 ** 32, flash = false, zoom = 1, stamp = null }) {
    const gl = this.gl, k = cam.knobs, { a, b, out, spare, g1, g2, spots, col } = this.t
    const tone = TONES.findIndex(t => t.id === cam.tone)
    this.run('readout', a, null, p => {
      p.tex('uRing', 0, this.ring, gl.TEXTURE_2D_ARRAY); p.i('uHead', this.head); p.i('uHave', this.have); p.i('uLayers', LAYERS)
      p.f('uJello', k.jello); p.f('uGhost', k.ghost); p.f('uInterlace', k.interlace)
    })
    this.run('glow', g2, a, p => { p.i('uFirst', 1); p.f('uDir', 1 / g2.w, 0) })
    this.run('glow', g1, g2, p => { p.i('uFirst', 0); p.f('uDir', 0, 1 / g1.h) })
    if (k.smear > 0) { this.run('lights', spots, a, p => p.f('uAspect', this.h / this.w)); this.run('streak', col, spots) }
    // Slow, wandering auto white balance.
    const d = k.wb_drift * .16, wander = Math.sin(time * .7) * .6 + Math.sin(time * 1.9 + 1) * .4
    this.run('sensor', b, a, p => {
      p.tex('uGlow', 1, g1.tex); p.tex('uStreak', 2, col.tex); p.u('uSeed', seed); p.f('uTime', time)
      p.f('uWb', 1 + d * wander, 1 + d * .4 * Math.sin(time * 1.1 + 2), 1 - d * wander)
      p.f('uExposure', k.exposure); p.f('uClip', k.clip); p.f('uBloom', k.bloom); p.f('uSmear', k.smear)
      p.f('uSmudge', k.smudge); p.f('uVignette', k.vignette); p.f('uFlash', flash ? Math.max(k.flash_falloff, .01) : 0)
      p.f('uNoise', k.noise * (flash ? .6 : 1)); p.f('uBanding', k.banding); p.f('uHot', k.hot_pixels)
    })
    this.run('develop', a, b, p => {
      p.u('uSeed', seed); p.i('uTone', tone); p.f('uMosaic', k.mosaic); p.f('uBlotch', k.blotch)
      p.f('uSaturation', k.saturation); p.f('uWarmth', k.warmth); p.f('uTint', k.tint); p.f('uContrast', k.contrast)
    })
    const jpeg = k.jpeg > .01 && this.half
    this.run('finish', jpeg ? b : out, a, p => {
      p.u('uSeed', seed); p.i('uTone', tone); p.f('uZoom', zoom); p.f('uTime', time)
      p.f('uSharpen', k.sharpen); p.f('uChroma', k.chroma); p.f('uLevels', k.levels); p.f('uInterlace', k.interlace); p.f('uTape', k.tape)
      this.placeStamp(p, stamp)
    })
    if (jpeg) [b, a, spare, a].forEach((from, step) => this.run('dct', [a, spare, a, out][step], from, p => { p.i('uStep', step); p.f('uJpeg', k.jpeg) }))
  }

  placeStamp(p, s) {
    const gl = this.gl, { w, h } = this
    p.tex('uStamp', 3, this.stampTex)
    if (!s) return p.f('uStampRect', 0, 0, 0, 0)
    if (s !== this.stamp) {
      gl.pixelStorei(gl.UNPACK_FLIP_Y_WEBGL, false); gl.pixelStorei(gl.UNPACK_PREMULTIPLY_ALPHA_WEBGL, true)
      gl.texImage2D(gl.TEXTURE_2D, 0, gl.RGBA, gl.RGBA, gl.UNSIGNED_BYTE, s); this.stamp = s
    }
    // Whole-pixel scale so the segments stay crisp.
    const k = Math.max(1, Math.min(w, h) / 220 | 0), sw = s.width * k, sh = s.height * k, gap = 6 * k
    p.f('uStampRect', (w - sw - gap) / w, gap / h, sw / w, sh / h)
  }

  /** Draws the developed picture to the canvas, which is a whole multiple of the picture's size. */
  show() {
    const gl = this.gl, c = gl.canvas, p = this.programs.show, k = Math.max(1, Math.ceil(640 / Math.min(this.w, this.h)))
    if (c.width !== this.w * k || c.height !== this.h * k) { c.width = this.w * k; c.height = this.h * k }
    gl.bindFramebuffer(gl.FRAMEBUFFER, null); gl.viewport(0, 0, c.width, c.height)
    gl.useProgram(p.id); p.tex('uTex', 0, this.t.out.tex)
    gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MIN_FILTER, gl.NEAREST); gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MAG_FILTER, gl.NEAREST)
    p.i('uTurn', 0); p.i('uFlip', 0)
    gl.drawArrays(gl.TRIANGLES, 0, 3)
  }

  /** The developed picture as a 2D canvas, right way up. */
  picture() {
    const gl = this.gl, { w, h } = this, px = new Uint8Array(w * h * 4), img = new ImageData(w, h)
    gl.bindFramebuffer(gl.FRAMEBUFFER, this.t.out.fbo); gl.readPixels(0, 0, w, h, gl.RGBA, gl.UNSIGNED_BYTE, px)
    for (let y = 0; y < h; y++) img.data.set(px.subarray((h - 1 - y) * w * 4, (h - y) * w * 4), y * w * 4)
    const c = document.createElement('canvas'); c.width = w; c.height = h; c.getContext('2d').putImageData(img, 0, 0)
    return c
  }

  free() {
    if (!this.w) return
    const gl = this.gl
    for (const t of Object.values(this.t)) { gl.deleteTexture(t.tex); gl.deleteFramebuffer(t.fbo) }
    gl.deleteTexture(this.ring); gl.deleteFramebuffer(this.ringFbo)
  }
}
