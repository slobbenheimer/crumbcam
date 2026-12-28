// SPDX-License-Identifier: LicenseRef-MITNC-1.0
// Makes a good microphone sound like a pinhole one: narrow band, low sample rate, 8-bit companding, hiss.
registerProcessor('lofi', class extends AudioWorkletProcessor {
  constructor({ processorOptions: { amount } }) {
    super()
    const a = amount, rate = sampleRate
    this.a = a; this.hp = this.last = this.held = this.phase = 0; this.gain = 1; this.lp = [0, 0, 0, 0]
    this.step = Math.min(8000 / rate, 1) ** a
    this.hpK = 1 / (1 + 2 * Math.PI * (40 + 380 * a) / rate)
    this.lpK = 1 - Math.exp(-2 * Math.PI * 16000 * (3000 / 16000) ** a / rate)
    this.steps = 2 ** (15 - 9 * a)
  }
  process([input], [output]) {
    const x = input[0], out = output[0], a = this.a
    if (!x) return true
    for (let i = 0; i < x.length; i++) {
      if (a <= .01) { out[i] = x[i]; continue }
      this.hp = this.hpK * (this.hp + x[i] - this.last); this.last = x[i]
      let y = this.hp
      for (let j = 0; j < 4; j++) y = this.lp[j] += this.lpK * (y - this.lp[j])
      this.gain = Math.abs(y) * this.gain > .7 ? this.gain * .995 : Math.min(this.gain * 1.00002, 1 + 3 * a)
      y *= this.gain; this.phase += this.step
      if (this.phase >= 1) {
        this.phase -= 1; y += (Math.random() - .5) * .012 * a
        const q = Math.round(Math.sign(y) * Math.log(1 + 255 * Math.min(Math.abs(y), 1)) / Math.log(256) * this.steps) / this.steps
        this.held = Math.sign(q) * (256 ** Math.abs(q) - 1) / 255
      }
      out[i] = Math.max(-1, Math.min(1, this.held))
    }
    return true
  }
})
