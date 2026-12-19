/* Lightweight WebGL renderer for the launcher's 3D assistant.
 * No dependencies. Loads model.json + model.bin + textures produced by the bake step.
 * Animates: slow hair sway, eye saccades, blinking, smile, talking mouth, head motion, breathing.
 * API: const a = await Assistant.create(canvas, baseUrl, {zoom}); a.setState('idle'|'listen'|'think'|'talk'); a.setLow(bool)
 */
(function (global) {
  'use strict';

  var VS = [
    'attribute vec3 aPos; attribute vec4 aNor; attribute vec2 aUv; attribute vec4 aAnim;',
    'uniform mat4 uPV; uniform mat3 uHeadRot; uniform vec3 uPivot; uniform mat3 uEyeRot;',
    'uniform vec3 uEyeA; uniform vec3 uEyeB; uniform float uTime; uniform float uHair; uniform vec3 uBob; uniform vec3 uJawPivot; uniform float uJaw; uniform float uDogOn; uniform mat4 uDogM; uniform mat3 uBodyRot; uniform vec3 uBodyC; uniform mat3 uSpin; uniform vec3 uSpinC; uniform float uLaughBob;',
    'varying vec3 vN; varying vec2 vUv; varying vec3 vP;',
    'void main(){',
    '  vec3 p = aPos; vec3 n = aNor.xyz;',
    '  if (aAnim.y > 0.5) { vec3 c = (p.x < (uEyeA.x + uEyeB.x) * 0.5) ? (uEyeA.x < uEyeB.x ? uEyeA : uEyeB) : (uEyeA.x < uEyeB.x ? uEyeB : uEyeA);',
    '    p = c + uEyeRot * (p - c); n = uEyeRot * n; }',
    '  bool dog = uDogOn > 0.5 && aAnim.w > 0.4 && aAnim.w < 0.6;',
    '  if (uDogOn < 0.5 && aAnim.w > 0.0) { float a = uJaw * aAnim.w; vec3 d = p - uJawPivot; float c = cos(a), sn = sin(a);',
    '    p = uJawPivot + vec3(d.x, d.y * c - d.z * sn, d.y * sn + d.z * c); n = vec3(n.x, n.y * c - n.z * sn, n.y * sn + n.z * c); }',
    '  float h = aAnim.z * uHair;',
    '  if (h > 0.0) {',
    '    float t = uTime;',
    '    p += h * vec3(0.006 * sin(t * 0.8 + p.y * 7.0) + 0.004 * sin(t * 0.37 + p.z * 5.0),',
    '                  0.0025 * sin(t * 0.6 + p.x * 6.0),',
    '                  0.005 * cos(t * 0.55 + p.y * 6.0) + 0.003 * sin(t * 0.29));',
    '  }',
    '  float hw = aAnim.x;',
    '  vec3 pr = uPivot + uHeadRot * (p - uPivot);',
    '  p = mix(p, pr, hw); n = normalize(mix(n, uHeadRot * n, hw) + 1e-5);',
    '  if (uDogOn > 0.5 && !dog) { p = uBodyC + uBodyRot * (p - uBodyC); n = uBodyRot * n; }',
    '  if (!dog) p += (uBob + vec3(0.0, uLaughBob, 0.0)) * clamp((p.y - uPivot.y + 0.35) * 2.0, 0.0, 1.0);',
    '  p = uSpinC + uSpin * (p - uSpinC); n = uSpin * n;',
    '  vN = n; vUv = aUv; vP = p;',
    '  gl_Position = uPV * vec4(p, 1.0);',
    '}'
  ].join('\n');

  var FS = [
    'precision mediump float;',
    'varying vec3 vN; varying vec2 vUv; varying vec3 vP;',
    'uniform sampler2D uTex; uniform vec4 uColor; uniform float uCut; uniform int uMode; uniform int uHasTex; uniform vec3 uEye;',
    'uniform vec3 uRim; uniform float uAlphaMul;',
    'void main(){',
    '  vec4 c = uColor; if (uHasTex == 1) c *= texture2D(uTex, vUv);',
    '  if (uMode == 1 && c.a < uCut) discard;',
    '  vec3 N = normalize(vN); vec3 V = normalize(uEye - vP);',
    '  if (dot(N, V) < -0.2) N = -N;',
    '  vec3 L = normalize(vec3(0.35, 0.55, 0.9)); vec3 L2 = normalize(vec3(-0.7, 0.2, 0.4));',
    '  float d = max(dot(N, L), 0.0) * 0.62 + max(dot(N, L2), 0.0) * 0.18;',
    '  vec3 hemi = mix(vec3(0.62, 0.66, 0.76), vec3(0.98, 0.98, 1.0), N.y * 0.5 + 0.5);',
    '  vec3 col = c.rgb * (hemi * 0.55 + d * vec3(1.0, 0.98, 0.95));',
    '  float s = pow(max(dot(N, normalize(L + V)), 0.0), 48.0);',
    '  float rim = pow(1.0 - max(dot(N, V), 0.0), 3.0);',
    '  col += s * 0.12 + rim * uRim;',
    '  float a = (uMode == 2) ? c.a : 1.0;',
    '  gl_FragColor = vec4(col * a * uAlphaMul, a * uAlphaMul);',
    '}'
  ].join('\n');

  function persp(fovy, aspect, near, far) {
    var f = 1 / Math.tan(fovy / 2), nf = 1 / (near - far);
    return [f / aspect, 0, 0, 0, 0, f, 0, 0, 0, 0, (far + near) * nf, -1, 0, 0, 2 * far * near * nf, 0];
  }
  function lookAt(e, c, u) {
    var z = norm(sub(e, c)), x = norm(cross(u, z)), y = cross(z, x);
    return [x[0], y[0], z[0], 0, x[1], y[1], z[1], 0, x[2], y[2], z[2], 0, -dot(x, e), -dot(y, e), -dot(z, e), 1];
  }
  function mul(a, b) {
    var o = new Array(16);
    for (var i = 0; i < 4; i++) for (var j = 0; j < 4; j++) {
      var s = 0; for (var k = 0; k < 4; k++) s += a[k * 4 + j] * b[i * 4 + k]; o[i * 4 + j] = s;
    }
    return o;
  }
  function sub(a, b) { return [a[0] - b[0], a[1] - b[1], a[2] - b[2]]; }
  function dot(a, b) { return a[0] * b[0] + a[1] * b[1] + a[2] * b[2]; }
  function cross(a, b) { return [a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0]]; }
  function norm(a) { var l = Math.hypot(a[0], a[1], a[2]) || 1; return [a[0] / l, a[1] / l, a[2] / l]; }
  // yaw (Y), pitch (X), roll (Z) -> column-major mat3
  function rot(yaw, pitch, roll) {
    var cy = Math.cos(yaw), sy = Math.sin(yaw), cp = Math.cos(pitch), sp = Math.sin(pitch), cr = Math.cos(roll), sr = Math.sin(roll);
    var Ry = [cy, 0, -sy, 0, 1, 0, sy, 0, cy], Rx = [1, 0, 0, 0, cp, sp, 0, -sp, cp], Rz = [cr, sr, 0, -sr, cr, 0, 0, 0, 1];
    return m3(Ry, m3(Rx, Rz));
  }
  function m3(a, b) {
    var o = new Array(9);
    for (var i = 0; i < 3; i++) for (var j = 0; j < 3; j++) {
      var s = 0; for (var k = 0; k < 3; k++) s += a[k * 3 + j] * b[i * 3 + k]; o[i * 3 + j] = s;
    }
    return o;
  }
  function lerp(a, b, t) { return a + (b - a) * t; }
  function smooth(cur, target, rate, dt) { return cur + (target - cur) * (1 - Math.exp(-rate * dt)); }

  function compile(gl, type, src) {
    var s = gl.createShader(type); gl.shaderSource(s, src); gl.compileShader(s);
    if (!gl.getShaderParameter(s, gl.COMPILE_STATUS)) throw new Error(gl.getShaderInfoLog(s));
    return s;
  }

  function loadImage(url) {
    return new Promise(function (res, rej) {
      var im = new Image(); im.crossOrigin = 'anonymous';
      im.onload = function () { res(im); }; im.onerror = function () { rej(new Error('image ' + url)); }; im.src = url;
    });
  }

  function Assistant(canvas, man, bin, images, opts) {
    var gl = canvas.getContext('webgl', { alpha: true, premultipliedAlpha: true, antialias: true });
    if (!gl) throw new Error('WebGL not available');
    this.gl = gl; this.canvas = canvas; this.man = man; this.opts = opts || {};
    this.ext32 = gl.getExtension('OES_element_index_uint');
    var prog = gl.createProgram();
    gl.attachShader(prog, compile(gl, gl.VERTEX_SHADER, VS));
    gl.attachShader(prog, compile(gl, gl.FRAGMENT_SHADER, FS));
    gl.bindAttribLocation(prog, 0, 'aPos');
    gl.linkProgram(prog);
    if (!gl.getProgramParameter(prog, gl.LINK_STATUS)) throw new Error(gl.getProgramInfoLog(prog));
    this.prog = prog;
    var U = {}; ['uSpin', 'uSpinC', 'uLaughBob', 'uDogOn', 'uDogM', 'uBodyRot', 'uBodyC', 'uJawPivot', 'uJaw', 'uPV', 'uHeadRot', 'uPivot', 'uEyeRot', 'uEyeA', 'uEyeB', 'uTime', 'uHair', 'uBob', 'uTex', 'uColor', 'uCut', 'uMode', 'uHasTex', 'uEye', 'uRim', 'uAlphaMul']
      .forEach(function (n) { U[n] = gl.getUniformLocation(prog, n); });
    this.U = U;
    this.A = { pos: 0, nor: gl.getAttribLocation(prog, 'aNor'), uv: gl.getAttribLocation(prog, 'aUv'), anim: gl.getAttribLocation(prog, 'aAnim') };

    var texs = {};
    for (var k in images) {
      var t = gl.createTexture(); gl.bindTexture(gl.TEXTURE_2D, t);
      gl.pixelStorei(gl.UNPACK_FLIP_Y_WEBGL, false);
      gl.texImage2D(gl.TEXTURE_2D, 0, gl.RGBA, gl.RGBA, gl.UNSIGNED_BYTE, images[k]);
      var pot = (images[k].width & (images[k].width - 1)) === 0 && (images[k].height & (images[k].height - 1)) === 0;
      gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MIN_FILTER, pot ? gl.LINEAR_MIPMAP_LINEAR : gl.LINEAR);
      gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MAG_FILTER, gl.LINEAR);
      if (pot) gl.generateMipmap(gl.TEXTURE_2D);
      else { gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_WRAP_S, gl.CLAMP_TO_EDGE); gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_WRAP_T, gl.CLAMP_TO_EDGE); }
      texs[k] = t;
    }

    var self = this;
    this.prims = man.prims.map(function (e) {
      function buf(target, arr) { var b = gl.createBuffer(); gl.bindBuffer(target, b); gl.bufferData(target, arr, gl.STATIC_DRAW); return b; }
      var pos = new Float32Array(bin, e.pos, e.n * 3);
      var p = {
        e: e, n: e.n,
        pos: gl.createBuffer(),
        nor: buf(gl.ARRAY_BUFFER, new Int8Array(bin, e.nor, e.n * 4)),
        uv: buf(gl.ARRAY_BUFFER, new Float32Array(bin, e.uv, e.n * 2)),
        anim: buf(gl.ARRAY_BUFFER, new Uint8Array(bin, e.anim, e.n * 4)),
        idx: buf(gl.ELEMENT_ARRAY_BUFFER, e.i16 ? new Uint16Array(bin, e.idx, e.ni) : new Uint32Array(bin, e.idx, e.ni)),
        tex: e.tex ? texs[e.tex] : null,
        mode: e.alpha === 'MASK' ? 1 : e.alpha === 'BLEND' ? 2 : 0,
        base: pos, morphs: {}
      };
      gl.bindBuffer(gl.ARRAY_BUFFER, p.pos);
      var hasMorph = Object.keys(e.morph).length > 0;
      gl.bufferData(gl.ARRAY_BUFFER, hasMorph ? new Float32Array(pos) : pos, hasMorph ? gl.DYNAMIC_DRAW : gl.STATIC_DRAW);
      if (hasMorph) {
        p.work = new Float32Array(pos);
        for (var name in e.morph) {
          var m = e.morph[name];
          p.morphs[name] = { i: new Uint32Array(bin, m.i, m.n), d: new Float32Array(bin, m.d, m.n * 3) };
        }
      }
      if (!e.i16 && !self.ext32) p.skip = true;
      return p;
    }).filter(function (p) { return !p.skip; });
    // draw order: opaque, mask, blend
    this.prims.sort(function (a, b) { return a.mode - b.mode; });

    this.state = 'idle'; this.low = false; this.alpha = 0;
    this.w = { jaw: 0, blinkL: 0, blinkR: 0, mouthWide: 0, mouthRound: 0, mouthSmile: 0, mouthPress: 0, upperLipUp: 0 };
    this.applied = {};
    this.head = { yaw: 0, pitch: 0, roll: 0 }; this.eye = { yaw: 0, pitch: 0 }; this.eyeT = { yaw: 0, pitch: 0 };
    this.nextSaccade = 1; this.nextBlink = 2; this.blinkT = -1; this.smileT = 0.12; this.nextSmile = 6;
    this.t0 = performance.now(); this.last = this.t0; this.frameGap = 0;
    this.spin = { yaw: 0, vel: 0, phase: 'idle', since: 0, laugh: 0, dragging: false };
    this.now = 0;
    if (man.dog) {
      this.dog = true;
      this.body = { yaw: 0, target: 0, next: 5 };
      // room for the figure seen from any side while spinning
      var bc = man.dog.body, ext = 0.42;
      man.frame = { bmin: [bc[0] - ext, man.bmin[1], bc[2] - ext], bmax: [bc[0] + ext, man.bmax[1], bc[2] + ext] };
    }
    this._loop = this.loop.bind(this);
    requestAnimationFrame(this._loop);
  }

  Assistant.prototype.setState = function (s) { this.state = s || 'idle'; };
  Assistant.prototype.setLow = function (on) { this.low = !!on; };

  Assistant.prototype.update = function (t, dt) {
    var st = this.state, w = this.w;
    this.now = t; this.lastDt = dt;
    this.updateSpin(t, dt);
    this.updateDog(t, dt);
    var L = this.spin.laugh;
    // head motion: slow, layered sines; listening tilts, talking nods a little
    var tilt = st === 'listen' ? 0.07 : 0, nod = st === 'talk' ? 0.025 * Math.sin(t * 5.3) : 0;
    var yawT = 0.09 * Math.sin(t * 0.31) + 0.04 * Math.sin(t * 0.13 + 1.3);
    var pitchT = 0.035 * Math.sin(t * 0.23 + 0.5) + nod + (st === 'think' ? -0.06 : 0);
    var rollT = 0.025 * Math.sin(t * 0.17 + 2.1) + tilt;
    if (L > 0) { pitchT = -0.16 * L + 0.05 * L * Math.sin(t * 17); rollT += 0.06 * L * Math.sin(t * 6); yawT *= 1 - L; }
    this.head.yaw = smooth(this.head.yaw, yawT, L > 0 ? 9 : 3, dt);
    this.head.pitch = smooth(this.head.pitch, pitchT, L > 0 ? 12 : 3, dt);
    this.head.roll = smooth(this.head.roll, rollT, L > 0 ? 9 : 3, dt);
    // eye saccades
    if (t > this.nextSaccade) {
      if (st === 'think') { this.eyeT.yaw = 0.18; this.eyeT.pitch = -0.12; }
      else if (st === 'listen' || st === 'talk') { this.eyeT.yaw = (Math.random() - 0.5) * 0.06; this.eyeT.pitch = (Math.random() - 0.5) * 0.03; }
      else { this.eyeT.yaw = (Math.random() - 0.5) * 0.32; this.eyeT.pitch = (Math.random() - 0.5) * 0.12; }
      this.nextSaccade = t + 0.8 + Math.random() * 2.6;
    }
    this.eye.yaw = smooth(this.eye.yaw, this.eyeT.yaw - this.head.yaw * 0.6, 22, dt);
    this.eye.pitch = smooth(this.eye.pitch, this.eyeT.pitch - this.head.pitch * 0.6, 22, dt);
    // blinking
    if (this.blinkT < 0 && t > this.nextBlink) { this.blinkT = 0; this.nextBlink = t + 2.2 + Math.random() * 4; if (Math.random() < 0.15) this.nextBlink = t + 0.35; }
    var b = 0;
    if (this.blinkT >= 0) { this.blinkT += dt; var x = this.blinkT / 0.17; b = x < 0.5 ? x * 2 : Math.max(0, 2 - x * 2); if (x >= 1) this.blinkT = -1; }
    w.blinkL = w.blinkR = Math.max(b, 0.55 * L);
    // smile: gentle base, occasional bigger smile
    if (t > this.nextSmile) { this.smileT = Math.random() < 0.5 ? 0.55 : 0.15; this.nextSmile = t + 3 + Math.random() * 5; }
    var smileTarget = st === 'listen' ? 0.35 : st === 'talk' ? 0.25 : st === 'think' ? 0.05 : this.smileT;
    if (L > 0) smileTarget = Math.max(smileTarget, 0.95 * L);
    w.mouthSmile = smooth(w.mouthSmile, smileTarget, 2.5, dt);
    w.mouthPress = smooth(w.mouthPress, st === 'think' ? 0.3 : 0, 3, dt);
    // talking mouth
    if (st === 'talk' || L > 0.05) {
      var v = L > 0.05 ? L * (0.55 + 0.45 * Math.sin(t * 19)) : Math.max(0, Math.sin(t * 11.0) * 0.5 + Math.sin(t * 7.3 + 1) * 0.35 + 0.15);
      w.mouthWide = smooth(w.mouthWide, v * 0.55, 18, dt);
      w.mouthRound = smooth(w.mouthRound, Math.max(0, Math.sin(t * 3.1)) * 0.35, 10, dt);
      w.upperLipUp = smooth(w.upperLipUp, v * 0.2, 14, dt);
      w.jaw = smooth(w.jaw, v * 0.2, 16, dt);
    } else {
      w.jaw = smooth(w.jaw, 0, 10, dt);
      w.mouthWide = smooth(w.mouthWide, 0, 10, dt); w.mouthRound = smooth(w.mouthRound, 0, 10, dt); w.upperLipUp = smooth(w.upperLipUp, 0, 10, dt);
    }
  };

  Assistant.prototype.updateDog = function (t, dt) {
    var b = this.body;
    if (!b) return;
    // the dog stays where it is; the woman sometimes turns a little, then back to you
    if (t > b.next) {
      b.target = (this.state === 'idle' && Math.random() < 0.65) ? (Math.random() - 0.5) * 0.8 : 0;
      b.next = t + 4 + Math.random() * 7;
    }
    if (this.state !== 'idle' || this.spin.phase !== 'idle') b.target = 0;
    b.yaw = smooth(b.yaw, b.target, 0.9, dt);
  };

  /* finger spin: drag rotates 360°, 5 s after letting go the assistant laughs, then turns back */
  Assistant.prototype.spinStart = function () { var sp = this.spin; sp.dragging = true; sp.phase = 'drag'; sp.vel = 0; };
  Assistant.prototype.spinBy = function (frac) {
    var sp = this.spin, d = frac * Math.PI * 2.2;
    sp.yaw += d; sp.vel = d / Math.max(1 / 60, this.lastDt || 1 / 60);
  };
  Assistant.prototype.spinEnd = function () { var sp = this.spin; sp.dragging = false; sp.phase = 'wait'; sp.since = this.now; };
  Assistant.prototype.updateSpin = function (t, dt) {
    var sp = this.spin;
    if (sp.phase === 'wait') {
      sp.vel *= Math.exp(-3 * dt); sp.yaw += sp.vel * dt;           // a little inertia
      if (t - sp.since > 5) { sp.phase = 'laugh'; sp.since = t; }
    } else if (sp.phase === 'laugh') {
      if (t - sp.since > 2.4) {
        sp.phase = 'return';
        sp.yaw = Math.atan2(Math.sin(sp.yaw), Math.cos(sp.yaw));    // shortest way home
      }
    } else if (sp.phase === 'return') {
      sp.yaw = smooth(sp.yaw, 0, 2.2, dt);
      if (Math.abs(sp.yaw) < 0.002) { sp.yaw = 0; sp.phase = 'idle'; }
    }
    sp.laugh = sp.phase === 'laugh' ? Math.sin(Math.min(1, (t - sp.since) / 2.4) * Math.PI) : 0;
  };

  Assistant.prototype.applyMorphs = function () {
    var gl = this.gl, w = this.w;
    for (var i = 0; i < this.prims.length; i++) {
      var p = this.prims[i]; if (!p.work) continue;
      var changed = false;
      for (var k in p.morphs) if (Math.abs((p.applied && p.applied[k] || 0) - (w[k] || 0)) > 0.004) { changed = true; break; }
      if (!changed) continue;
      p.applied = p.applied || {};
      var work = p.work, base = p.base;
      // reset only touched vertices, then add active targets
      for (k in p.morphs) { var m = p.morphs[k]; for (var j = 0; j < m.i.length; j++) { var vi = m.i[j] * 3; work[vi] = base[vi]; work[vi + 1] = base[vi + 1]; work[vi + 2] = base[vi + 2]; } }
      for (k in p.morphs) {
        var wt = w[k] || 0; p.applied[k] = wt; if (wt < 0.001) continue;
        var mm = p.morphs[k], d = mm.d;
        for (j = 0; j < mm.i.length; j++) { vi = mm.i[j] * 3; work[vi] += d[j * 3] * wt; work[vi + 1] += d[j * 3 + 1] * wt; work[vi + 2] += d[j * 3 + 2] * wt; }
      }
      gl.bindBuffer(gl.ARRAY_BUFFER, p.pos); gl.bufferSubData(gl.ARRAY_BUFFER, 0, work);
    }
  };

  Assistant.prototype.render = function (t) {
    var gl = this.gl, c = this.canvas, man = this.man, U = this.U, A = this.A;
    var dpr = Math.min(global.devicePixelRatio || 1, this.low ? 1 : 1.75);
    var W = Math.max(1, Math.round(c.clientWidth * dpr)), H = Math.max(1, Math.round(c.clientHeight * dpr));
    if (c.width !== W || c.height !== H) { c.width = W; c.height = H; }
    gl.viewport(0, 0, W, H);
    gl.clearColor(0, 0, 0, 0); gl.clear(gl.COLOR_BUFFER_BIT | gl.DEPTH_BUFFER_BIT);
    var o = this.opts, head = man.head;
    var span = o.span || 0.62, fov = 22 * Math.PI / 180;
    var target = [head[0], head[1] + (o.centerY != null ? o.centerY : -0.11), head[2]];
    if (o.full) { // whole figure: frame the bounding box
      var fr = man.frame || man, bmin = fr.bmin, bmax = fr.bmax;
      target = [(bmin[0] + bmax[0]) / 2, (bmin[1] + bmax[1]) / 2, (bmin[2] + bmax[2]) / 2];
      span = Math.max(bmax[1] - bmin[1], (bmax[0] - bmin[0]) * H / W) * (o.pad || 1.08);
    }
    var dist = (span / 2) / Math.tan(fov / 2) * Math.max(1, (H / W) * 0.82);
    var eye = [target[0], target[1] + 0.03, target[2] + dist];
    var PV = mul(persp(fov, W / H, 0.05, 20), lookAt(eye, target, [0, 1, 0]));
    gl.useProgram(this.prog);
    gl.uniformMatrix4fv(U.uPV, false, new Float32Array(PV));
    gl.uniformMatrix3fv(U.uHeadRot, false, new Float32Array(rot(this.head.yaw, this.head.pitch, this.head.roll)));
    gl.uniform3fv(U.uPivot, man.neck);
    gl.uniformMatrix3fv(U.uEyeRot, false, new Float32Array(rot(this.eye.yaw, this.eye.pitch, 0)));
    var ea = man.eyes[0] || head, eb = man.eyes[1] || head;
    gl.uniform3fv(U.uEyeA, ea); gl.uniform3fv(U.uEyeB, eb);
    gl.uniform1f(U.uTime, t);
    gl.uniform1f(U.uDogOn, this.dog ? 1 : 0);
    gl.uniformMatrix3fv(U.uBodyRot, false, new Float32Array(rot(this.body ? this.body.yaw : 0, 0, 0)));
    gl.uniform3fv(U.uBodyC, this.dog ? man.dog.body : head);
    gl.uniformMatrix3fv(U.uSpin, false, new Float32Array(rot(this.spin.yaw, 0, 0)));
    gl.uniform3fv(U.uSpinC, this.dog ? man.dog.body : [head[0], head[1], head[2] - 0.03]);
    gl.uniform1f(U.uLaughBob, 0.006 * this.spin.laugh * Math.abs(Math.sin(t * 17)));
    gl.uniform3fv(U.uJawPivot, man.jaw || head); gl.uniform1f(U.uJaw, this.w.jaw || 0);
    gl.uniform1f(U.uHair, o.hair != null ? o.hair : 1);
    gl.uniform3f(U.uBob, 0, 0.004 * Math.sin(t * 1.25), 0);
    gl.uniform3fv(U.uEye, eye);
    gl.uniform3fv(U.uRim, o.rim || [0.28, 0.42, 0.62]);
    gl.uniform1f(U.uAlphaMul, Math.min(1, this.alpha));
    gl.uniform1i(U.uTex, 0);
    gl.enable(gl.DEPTH_TEST);
    gl.enableVertexAttribArray(A.pos); gl.enableVertexAttribArray(A.nor); gl.enableVertexAttribArray(A.uv); gl.enableVertexAttribArray(A.anim);
    for (var i = 0; i < this.prims.length; i++) {
      var p = this.prims[i], e = p.e;
      if (p.mode === 2) { gl.enable(gl.BLEND); gl.blendFunc(gl.ONE, gl.ONE_MINUS_SRC_ALPHA); gl.depthMask(false); }
      else { gl.disable(gl.BLEND); gl.depthMask(true); }
      if (this.alpha < 1) { gl.enable(gl.BLEND); gl.blendFunc(gl.ONE, gl.ONE_MINUS_SRC_ALPHA); }
      if (e.double) gl.disable(gl.CULL_FACE); else { gl.enable(gl.CULL_FACE); gl.cullFace(gl.BACK); }
      gl.bindBuffer(gl.ARRAY_BUFFER, p.pos); gl.vertexAttribPointer(A.pos, 3, gl.FLOAT, false, 0, 0);
      gl.bindBuffer(gl.ARRAY_BUFFER, p.nor); gl.vertexAttribPointer(A.nor, 4, gl.BYTE, true, 0, 0);
      gl.bindBuffer(gl.ARRAY_BUFFER, p.uv); gl.vertexAttribPointer(A.uv, 2, gl.FLOAT, false, 0, 0);
      gl.bindBuffer(gl.ARRAY_BUFFER, p.anim); gl.vertexAttribPointer(A.anim, 4, gl.UNSIGNED_BYTE, true, 0, 0);
      gl.uniform4fv(U.uColor, e.color); gl.uniform1f(U.uCut, e.cutoff); gl.uniform1i(U.uMode, p.mode);
      gl.activeTexture(gl.TEXTURE0);
      if (p.tex) { gl.bindTexture(gl.TEXTURE_2D, p.tex); gl.uniform1i(U.uHasTex, 1); } else gl.uniform1i(U.uHasTex, 0);
      gl.bindBuffer(gl.ELEMENT_ARRAY_BUFFER, p.idx);
      gl.drawElements(gl.TRIANGLES, e.ni, e.i16 ? gl.UNSIGNED_SHORT : gl.UNSIGNED_INT, 0);
    }
    gl.depthMask(true);
  };

  Assistant.prototype.frameAt = function (t) { // deterministic render for previews
    this.alpha = 1; this.update(t, 1 / 30); this.applyMorphs(); this.render(t);
  };

  Assistant.prototype.loop = function (now) {
    if (this.stopped) return;
    requestAnimationFrame(this._loop);
    var dt = Math.min(0.1, (now - this.last) / 1000);
    if (this.low) { this.frameGap += dt; if (this.frameGap < 1 / 12) return; dt = this.frameGap; this.frameGap = 0; }
    this.last = now;
    var t = (now - this.t0) / 1000;
    this.alpha = Math.min(1, this.alpha + dt * 2.5);
    this.update(t, dt); this.applyMorphs(); this.render(t);
  };

  function parseGLB(buf) {
    var dv = new DataView(buf);
    if (dv.getUint32(0, true) !== 0x46546C67) throw new Error('not a glb');
    var jl = dv.getUint32(12, true);
    var json = JSON.parse(new TextDecoder().decode(new Uint8Array(buf, 20, jl)));
    var bo = 20 + jl, bl = dv.getUint32(bo, true);
    return { man: json.extras.assistant, bin: buf.slice(bo + 8, bo + 8 + bl) };
  }

  /* base: folder holding model.glb + textures, or opts.files: {"model.glb": url, "tex0.webp": url, ...} */
  Assistant.create = function (canvas, base, opts) {
    base = (base || '').replace(/\/?$/, '/');
    var files = (opts && opts.files) || {};
    function url(n) { return files[n] || base + n; }
    return fetch(url('model.glb')).then(function (r) { if (!r.ok) throw new Error('model ' + r.status); return r.arrayBuffer(); }).then(function (buf) {
      var g = parseGLB(buf), man = g.man;
      var names = {}; man.prims.forEach(function (p) { if (p.tex) names[p.tex] = 1; });
      return Promise.all(Object.keys(names).map(function (n) { return loadImage(url(n)).then(function (im) { return [n, im]; }); }))
        .then(function (list) {
          var images = {}; list.forEach(function (x) { images[x[0]] = x[1]; });
          return new Assistant(canvas, man, g.bin, images, opts);
        });
    });
  };

  global.Assistant = Assistant;
})(window);
