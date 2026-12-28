// SPDX-License-Identifier: LicenseRef-MITNC-1.0
package app.crumbcam

/**
 * The simulated camera, stage by stage, in the order light travels through a real one:
 * lens -> readout -> (glow, streaks) -> sensor -> develop -> finish -> JPEG.
 */
object Shaders {
    const val VERTEX = """#version 300 es
out vec2 uv;
void main() {
    vec2 p = vec2(float((gl_VertexID << 1) & 2), float(gl_VertexID & 2));
    uv = p; gl_Position = vec4(p * 2.0 - 1.0, 0.0, 1.0);
}"""

    private const val HEAD = """#version 300 es
precision highp float; precision highp int; precision highp sampler2DArray;
in vec2 uv; out vec4 o;
uniform vec2 uSize;
float lum(vec3 c) { return dot(c, vec3(0.299, 0.587, 0.114)); }
uint pcg(uint v) { uint s = v * 747796405u + 2891336453u; uint w = ((s >> ((s >> 28u) + 4u)) ^ s) * 277803737u; return (w >> 22u) ^ w; }
float rnd(ivec2 p, uint s) { return float(pcg(uint(p.x) + pcg(uint(p.y) + pcg(s))) & 0xffffffu) / 16777216.0; }
float gauss(ivec2 p, uint s) { return sqrt(-2.0 * log(rnd(p, s) + 1e-6)) * cos(6.2831853 * rnd(p, s + 101u)); }
float vnoise(vec2 p, uint s) {
    ivec2 i = ivec2(floor(p)); vec2 f = fract(p); f = f * f * (3.0 - 2.0 * f);
    return mix(mix(rnd(i, s), rnd(i + ivec2(1, 0), s), f.x), mix(rnd(i + ivec2(0, 1), s), rnd(i + ivec2(1, 1), s), f.x), f.y);
}
vec3 toLin(vec3 c) { return pow(max(c, 0.0), vec3(2.2)); }
vec3 toGam(vec3 c) { return pow(max(c, 0.0), vec3(1.0 / 2.2)); }
"""

    /** Resamples the scene to the sensor grid through a cheap lens. Output is sqrt-encoded linear light. */
    fun lens(external: Boolean) = (if (external) HEAD.replace("#version 300 es", "#version 300 es\n#extension GL_OES_EGL_image_external_essl3 : require") else HEAD) + """
uniform ${if (external) "samplerExternalOES" else "sampler2D"} uTex;
uniform mat4 uM; uniform bool uClean;
uniform float uBlur, uDistort, uFringe;
vec2 bend(vec2 p, float k) { float a = uSize.x / uSize.y; vec2 q = vec2(p.x * a, p.y) / length(vec2(a, 1.0)) * 2.0; return p * (1.0 + k * (dot(q, q) - 1.0)); }
vec3 at(vec2 p) { return toLin(texture(uTex, (uM * vec4(p + 0.5, 0.0, 1.0)).xy).rgb); }
void main() {
    vec2 c = uv - 0.5; vec2 px = 1.0 / uSize;
    float edge = 0.35 + 1.3 * dot(c, c) * 2.0;
    float spread = 1.0 + uBlur * 3.2 * edge * max(1.0, uSize.y / 900.0);
    float k = uDistort * 0.30; float f = uFringe * 0.006;
    vec3 s = vec3(0.0);
    for (int y = 0; y < 4; y++) for (int x = 0; x < 4; x++) {
        vec2 d = (vec2(float(x), float(y)) + 0.5) / 4.0 - 0.5;
        vec2 p = c + d * px * spread;
        if (uFringe > 0.0) s += vec3(at(bend(p * (1.0 - f), k)).r, at(bend(p, k)).g, at(bend(p * (1.0 + f), k)).b);
        else s += at(bend(p, k));
    }
    s /= 16.0;
    o = vec4(uClean ? toGam(s) : sqrt(s), 1.0);
}"""

    /** Reads rows out one after another from recent frames, which is what makes moving things lean. */
    val READOUT = HEAD + """
uniform sampler2DArray uRing; uniform int uHead, uHave, uLayers;
uniform float uJello, uGhost, uInterlace;
vec3 layer(int back) { back = min(back, uHave - 1); vec3 c = texelFetch(uRing, ivec3(ivec2(gl_FragCoord.xy), (uHead - back + uLayers) % uLayers), 0).rgb; return c * c; }
vec3 past(float d) { int i = int(floor(d)); return mix(layer(i), layer(i + 1), fract(d)); }
void main() {
    float d = uJello * 2.4 * uv.y;
    if (uInterlace > 0.0 && (int(gl_FragCoord.y) & 1) == 1) d += uInterlace;
    vec3 c = past(d);
    if (uGhost > 0.0) c = mix(c, (past(d + 1.0) + past(d + 2.0)) * 0.5, uGhost * 0.7);
    // Phones hand over tone-mapped video. Pushing the top end back up gives glow and clipping something to work with.
    c *= 1.0 + 1.6 * pow(lum(c), 3.0);
    o = vec4(c, 1.0);
}"""

    val GLOW = HEAD + """
uniform sampler2D uTex; uniform vec2 uDir; uniform bool uFirst;
void main() {
    vec3 s = vec3(0.0); float w = 0.0;
    for (int i = -7; i <= 7; i++) {
        float g = exp(-float(i * i) / 18.0); vec3 c = texture(uTex, uv + uDir * float(i)).rgb;
        if (uFirst) c *= smoothstep(0.55, 1.3, lum(c));
        s += c * g; w += g;
    }
    o = vec4(s / w, 1.0);
}"""

    /**
     * CCD smear, step one: find small, clipped lights. Real smear shows up as a thin line through a lamp or a glint.
     * Broad bright areas such as windows and sky are left out, otherwise whole columns of the picture wash out.
     */
    val LIGHTS = HEAD + """
uniform sampler2D uTex; uniform float uAspect;
float hot(vec2 p) { return smoothstep(1.3, 2.2, lum(texture(uTex, p).rgb)); }
void main() {
    vec3 s = vec3(0.0); vec2 cell = 1.0 / uSize;
    for (int y = 0; y < 4; y++) for (int x = 0; x < 4; x++) {
        vec2 p = uv + ((vec2(float(x), float(y)) + 0.5) / 4.0 - 0.5) * cell;
        s += texture(uTex, p).rgb * hot(p);
    }
    float around = 0.0; vec2 reach = vec2(uAspect, 1.0) * 0.14;
    for (int y = 0; y < 8; y++) for (int x = 0; x < 8; x++) around += hot(uv + ((vec2(float(x), float(y)) + 0.5) / 8.0 - 0.5) * reach);
    o = vec4(s / 16.0 * (1.0 - smoothstep(0.05, 0.12, around / 64.0)), 1.0);
}"""

    /** Step two: leak each light up and down its own column, strongest at the light and fading away from it. */
    val STREAK = HEAD + """
uniform sampler2D uTex;
void main() {
    ivec2 p = ivec2(gl_FragCoord.xy); int n = int(uSize.y); vec3 s = vec3(0.0);
    for (int y = 0; y < n; y++) s += texelFetch(uTex, ivec2(p.x, y), 0).rgb * exp(-abs(float(y - p.y)) / (uSize.y * 0.09));
    o = vec4(min(s * 0.18, vec3(0.8)), 1.0);
}"""

    /** Photons to numbers. rgb = each channel measured everywhere, a = the single value a mosaic sensor really gets. */
    val SENSOR = HEAD + """
uniform sampler2D uTex, uGlow, uStreak; uniform uint uSeed; uniform float uTime; uniform vec3 uWb;
uniform float uExposure, uClip, uBloom, uSmear, uSmudge, uVignette, uFlash, uNoise, uBanding, uHot;
void main() {
    ivec2 p = ivec2(gl_FragCoord.xy); vec2 c = uv - 0.5; float r2 = dot(c, c) * 2.0;
    vec3 s = texture(uTex, uv).rgb; vec3 g = texture(uGlow, uv).rgb;
    s += g * uBloom * 1.1 + g * uSmudge * 0.5;
    if (uSmudge > 0.0) {
        float film = vnoise(uv * vec2(3.0, 5.0) + 4.0, 5u);
        s = mix(s, texture(uGlow, uv + 0.02).rgb * 0.5 + s * 0.85 + 0.02, uSmudge * film * 0.6);
    }
    if (uSmear > 0.0) s += texture(uStreak, uv).rgb * uSmear;
    if (uFlash > 0.0) s *= mix(vec3(1.25), vec3(0.22) + vec3(2.2, 2.25, 2.4) * exp(-r2 * 4.0), uFlash);
    s *= 1.0 - uVignette * 0.85 * smoothstep(0.1, 1.05, r2);
    s *= exp2(uExposure * 2.0) * uWb;
    float full = mix(1.35, 0.72, uClip);
    if (uBanding > 0.0) {
        float row = gauss(ivec2(0, p.y), uSeed) * 0.012 + (rnd(ivec2(p.x, 3), 9u) - 0.5) * 0.014;
        float mains = sin(uv.y * 21.0 + uTime * 7.0) * 0.05;
        s = s * (1.0 + mains * uBanding) + row * uBanding * (0.35 + sqrt(lum(s)));
    }
    float k = uNoise * uNoise;
    vec3 sigma = sqrt(max(s, 0.0) * 0.020 * k + 0.0011 * k);
    s += sigma * vec3(gauss(p, uSeed + 1u), gauss(p, uSeed + 2u) * 0.8, gauss(p, uSeed + 3u) * 1.25);
    s += uNoise * 0.006;
    if (rnd(p, 77u) > 1.0 - uHot * 0.0006) { float w = rnd(p, 78u); s += vec3(w, fract(w * 7.0), fract(w * 13.0)) * 0.8; }
    s = clamp(s / full, 0.0, 1.0);
    int cell = (p.x & 1) + (p.y & 1) * 2;
    o = vec4(s, cell == 0 ? s.b : cell == 3 ? s.r : s.g);
}"""

    /** Rebuilds color from the mosaic the quick way old firmware did, then applies the color recipe. */
    val DEVELOP = HEAD + """
uniform sampler2D uTex; uniform uint uSeed; uniform int uTone;
uniform float uMosaic, uBlotch, uSaturation, uWarmth, uTint, uContrast;
float raw(ivec2 p) { ivec2 m = ivec2(uSize) - 1; p = abs(p); p = m - abs(m - p); return texelFetch(uTex, p, 0).a; }
void main() {
    ivec2 p = ivec2(gl_FragCoord.xy); vec3 c = texelFetch(uTex, p, 0).rgb;
    if (uMosaic > 0.0) {
        float h = (raw(p - ivec2(1, 0)) + raw(p + ivec2(1, 0))) * 0.5, v = (raw(p - ivec2(0, 1)) + raw(p + ivec2(0, 1))) * 0.5;
        float x = (raw(p + ivec2(-1, -1)) + raw(p + ivec2(1, -1)) + raw(p + ivec2(-1, 1)) + raw(p + ivec2(1, 1))) * 0.25, m = raw(p);
        int cell = (p.x & 1) + (p.y & 1) * 2;
        vec3 d = cell == 0 ? vec3(x, (h + v) * 0.5, m) : cell == 3 ? vec3(m, (h + v) * 0.5, x) : cell == 1 ? vec3(v, m, h) : vec3(h, m, v);
        c = mix(c, d, uMosaic);
    }
    float l = lum(c);
    if (uBlotch > 0.0) {
        vec2 q = gl_FragCoord.xy / max(uSize.y / 110.0, 2.5); float dark = 1.0 - smoothstep(0.0, 0.5, l);
        vec3 n = vec3(vnoise(q, uSeed + 11u), vnoise(q, uSeed + 12u), vnoise(q, uSeed + 13u)) - 0.5;
        n -= lum(n); c += n * uBlotch * (0.03 + sqrt(max(l, 0.0)) * 0.10) * (0.35 + dark);
    }
    c *= vec3(1.0 + 0.32 * uWarmth + 0.12 * uTint * -1.0, 1.0 + 0.16 * uTint, 1.0 - 0.36 * uWarmth - 0.12 * uTint);
    c = toGam(c);
    float k = 1.0 + uContrast * 2.2;
    c = mix(c, 1.0 / (1.0 + exp(-k * 3.2 * (c - 0.47))), clamp(uContrast * 1.15, 0.0, 1.0));
    l = lum(c);
    if (uTone == 0) c = l + (c - l) * uSaturation;
    else if (uTone == 2) c = mix(vec3(0.02, 0.07, 0.04), vec3(0.72, 1.0, 0.74), l);
    else c = vec3(l);
    o = vec4(clamp(c, 0.0, 1.0), 1.0);
}"""

    /** Sharpening halos, smeared color, tape faults, palette and the date stamp. */
    val FINISH = HEAD + """
uniform sampler2D uTex, uStamp; uniform uint uSeed; uniform int uTone; uniform vec4 uStampRect; uniform float uZoom, uTime;
uniform float uSharpen, uChroma, uLevels, uInterlace, uTape;
vec3 at(vec2 p) { return texture(uTex, (p - 0.5) / uZoom + 0.5).rgb; }
void main() {
    vec2 px = 1.0 / uSize; vec2 p = uv; ivec2 ip = ivec2(gl_FragCoord.xy); float drop = 0.0;
    if (uTape > 0.0) {
        float row = floor(gl_FragCoord.y);
        float wob = (vnoise(vec2(row * 0.045, uTime * 5.0), 21u) - 0.5) * 0.010 + (rnd(ivec2(int(row), 0), uSeed) - 0.5) * 0.0022;
        float foot = smoothstep(0.035, 0.0, uv.y); wob += foot * (vnoise(vec2(row * 0.5, uTime * 9.0), 22u) - 0.2) * 0.12;
        p.x += wob * uTape;
        float hit = step(1.0 - 0.007 * uTape, rnd(ivec2(int(row), 5), uSeed));
        drop = hit * step(0.55, vnoise(vec2(uv.x * 9.0, row), uSeed)) + foot * 0.5 * step(0.7, rnd(ivec2(ip.x / 6, ip.y), uSeed));
    }
    vec3 c = at(p); float l = lum(c);
    vec3 ch = c - l;
    if (uChroma > 0.0 || uTape > 0.0) {
        vec3 s = vec3(0.0); float reach = (uChroma * 0.011 + uTape * 0.004) / 5.0; float lag = uChroma * uTape * 0.006;
        for (int i = -5; i <= 5; i++) { vec3 q = at(vec2(p.x + float(i) * max(reach, px.x * uChroma * 0.6) - lag, p.y + float(i % 3) * px.y * uChroma)); s += q - lum(q); }
        ch = mix(ch, s / 11.0, clamp(uChroma * 1.4, 0.0, 1.0));
    }
    if (uSharpen > 0.0) {
        float r = max(1.0, uSize.y / 700.0);
        float n = lum(at(p + vec2(px.x * r, 0.0))) + lum(at(p - vec2(px.x * r, 0.0))) + lum(at(p + vec2(0.0, px.y * r))) + lum(at(p - vec2(0.0, px.y * r)));
        l += clamp(l - n * 0.25, -0.22, 0.22) * uSharpen * 2.2;
    }
    c = l + ch;
    if (uInterlace > 0.0) c *= 1.0 - 0.10 * uInterlace * float(ip.y & 1);
    c = mix(c, vec3(0.92), drop * uTape);
    if (uLevels > 0.0) {
        float n = mix(40.0, 5.0, sqrt(uLevels)); float t = rnd(ip & 3, 31u);
        c = floor(clamp(c, 0.0, 1.0) * n + mix(0.5, t, 0.6)) / n;
    }
    if (uTone == 3) {
        int m[16] = int[16](0, 8, 2, 10, 12, 4, 14, 6, 3, 11, 1, 9, 15, 7, 13, 5);
        int s = int(clamp(floor(lum(c) * 3.0 + (float(m[(ip.y & 3) * 4 + (ip.x & 3)]) + 0.5) / 16.0), 0.0, 3.0));
        c = s == 0 ? vec3(0.13, 0.09, 0.25) : s == 1 ? vec3(0.42, 0.32, 0.58) : s == 2 ? vec3(0.78, 0.67, 0.70) : vec3(0.97, 0.94, 0.80);
    }
    if (uStampRect.z > 0.0) {
        vec2 q = (uv - uStampRect.xy) / uStampRect.zw;
        if (all(greaterThanEqual(q, vec2(0.0))) && all(lessThan(q, vec2(1.0)))) { vec4 s = texture(uStamp, vec2(q.x, 1.0 - q.y)); c = c * (1.0 - s.a) + s.rgb; }
    }
    o = vec4(clamp(c, 0.0, 1.0), 1.0);
}"""

    /** A real 8x8 DCT with quantization, so the live view has the same blocks a bad JPEG would. */
    val DCT = HEAD + """
uniform sampler2D uTex; uniform int uStep; uniform float uJpeg;
const mat3 YCC = mat3(0.299, -0.168736, 0.5, 0.587, -0.331264, -0.418688, 0.114, 0.5, -0.081312);
float basis(int x, int k) { return (k == 0 ? 0.35355339 : 0.5) * cos(float((2 * x + 1) * k) * 0.19634954); }
void main() {
    ivec2 p = ivec2(gl_FragCoord.xy); ivec2 b = p & 7; bool across = uStep == 0 || uStep == 3; bool forward = uStep < 2;
    ivec2 base = across ? ivec2(p.x - b.x, p.y) : ivec2(p.x, p.y - b.y); int n = across ? b.x : b.y;
    vec3 s = vec3(0.0);
    for (int i = 0; i < 8; i++) {
        vec3 c = texelFetch(uTex, base + (across ? ivec2(i, 0) : ivec2(0, i)), 0).rgb;
        if (uStep == 0) c = YCC * c - vec3(0.5, 0.0, 0.0);
        s += c * (forward ? basis(i, n) : basis(n, i));
    }
    if (uStep == 1) {
        float q = 0.15 + 5.0 * uJpeg * uJpeg; float f = float(b.x + b.y);
        vec3 t = vec3(10.0 + 8.0 * f, vec2(15.0 + 14.0 * f)) / 255.0 * q;
        s = sign(s) * floor(abs(s) / t + 0.5) * t;
    }
    if (uStep == 3) {
        s.x += 0.5;
        s = vec3(s.x + 1.402 * s.z, s.x - 0.344136 * s.y - 0.714136 * s.z, s.x + 1.772 * s.y);
        o = vec4(clamp(s, 0.0, 1.0), 1.0); return;
    }
    o = vec4(s, 1.0);
}"""

    val SHOW = HEAD + """
uniform sampler2D uTex; uniform int uTurn; uniform bool uFlip;
void main() {
    vec2 c = uv - 0.5; if (uFlip) c.x = -c.x;
    c = uTurn == 1 ? vec2(c.y, -c.x) : uTurn == 2 ? -c : uTurn == 3 ? vec2(-c.y, c.x) : c;
    o = vec4(texture(uTex, c + 0.5).rgb, 1.0);
}"""
}
