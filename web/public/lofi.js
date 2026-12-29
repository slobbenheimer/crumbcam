// SPDX-License-Identifier: LicenseRef-MITNC-1.0
// The sound half of a camera. In order: tape wobble and pitch, a pinhole microphone (narrow band, low sample
// rate, 8-bit companding), crunch, hum, hiss and dropouts. LoFi.kt is the same thing for Android.
registerProcessor('lofi', class extends AudioWorkletProcessor {
  constructor({ processorOptions: { knobs } }) {
    super()
    this.hp = this.last = this.held = this.phase = this.grain = this.head = this.clock = this.drop = 0; this.gain = this.level = 1
    this.lp = [0, 0, 0, 0]; this.tape = new Float32Array(1 << 14)
    this.set(knobs); this.port.onmessage = e => this.set(e.data)
  }
  set(knobs) {
    const a = knobs.mic, rate = sampleRate; this.k = knobs
    this.step = Math.min(8000 / rate, 1) ** a
    this.hpK = 1 / (1 + 2 * Math.PI * (40 + 380 * a) / rate)
    this.lpK = 1 - Math.exp(-2 * Math.PI * 16000 * (3000 / 16000) ** a / rate)
    this.steps = 2 ** (15 - 9 * a)
    this.window = rate * .05; this.glide = (1 - 2 ** (knobs.pitch * 8 / 12)) / this.window
  }
  /** Reads the sound from d samples ago, between samples. */
  tap(d) {
    const whole = Math.floor(d), f = d - whole, m = this.tape.length - 1
    return this.tape[this.head - whole & m] * (1 - f) + this.tape[this.head - whole - 1 & m] * f
  }
  process([input], [output]) {
    const x = input[0], out = output[0], { mic: a, pitch, wobble, crunch, hiss, hum, dropout } = this.k, rate = sampleRate, tau = 2 * Math.PI, { sin, abs, random } = Math
    if (!x) return true
    for (let i = 0; i < x.length; i++) {
      const t = this.clock++ / rate
      this.head = this.head + 1 & this.tape.length - 1; this.tape[this.head] = x[i]
      // A slow drift and a fast flutter, like a tired motor.
      const lag = wobble > .01 ? rate * wobble * (.0078 + .007 * sin(tau * .9 * t) + .00025 * sin(tau * 7.3 * t)) : 0
      let y
      if (abs(pitch) > .01) {
        // Two reading heads slide along the tape and fade into each other.
        this.grain += this.glide; this.grain -= Math.floor(this.grain)
        const w = 1 - abs(2 * this.grain - 1)
        y = this.tap(lag + this.grain * this.window) * w + this.tap(lag + (this.grain + .5) % 1 * this.window) * (1 - w)
      } else y = this.tap(lag)
      if (a > .01) {
        this.hp = this.hpK * (this.hp + y - this.last); this.last = y; y = this.hp
        for (let j = 0; j < 4; j++) y = this.lp[j] += this.lpK * (y - this.lp[j])
        // Cheap automatic gain: jumps down on loud sounds, creeps back up.
        this.gain = abs(y) * this.gain > .7 ? this.gain * .995 : Math.min(this.gain * 1.00002, 1 + 3 * a)
        y *= this.gain
      }
      if (crunch > .01) y = Math.tanh(y * (1 + 11 * crunch)) * (1 - .5 * crunch)
      if (a > .01) {
        this.phase += this.step
        if (this.phase >= 1) {
          this.phase -= 1; y += (random() - .5) * .012 * a
          const q = Math.round(Math.sign(y) * Math.log(1 + 255 * Math.min(abs(y), 1)) / Math.log(256) * this.steps) / this.steps
          this.held = Math.sign(q) * (256 ** abs(q) - 1) / 255
        }
        y = this.held
      }
      if (hum > .01) y += .09 * hum * (.4 * sin(tau * 50 * t) + .35 * sin(tau * 150 * t) + .25 * sin(tau * 250 * t))
      if (hiss > .01) y += (random() - .5) * .16 * hiss
      if (dropout > .01) {
        if (this.drop > 0) this.drop--; else if (random() < 1.5 * dropout / rate) this.drop = rate * (.03 + .14 * random()) | 0
        this.level += ((this.drop > 0 ? .04 : 1) - this.level) * 150 / rate; y *= this.level
      }
      out[i] = Math.max(-1, Math.min(1, y))
    }
    return true
  }
})
