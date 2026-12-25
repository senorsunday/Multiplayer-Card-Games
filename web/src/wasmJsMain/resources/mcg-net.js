// Multiplayer Card Games: browser networking helpers (MIT).
// WebCrypto end-to-end encryption that matches the Android relay transport byte for byte:
// ephemeral ECDH P-256 (SPKI keys, base64url), SHA-256 key derivation over
// "MCG-PEER-E2E-V1:" + sorted peer ids, and AES-256-GCM with a 12-byte IV prefix.
(function () {
  const enc = new TextEncoder();
  const keyPairs = new Map();
  const aesKeys = new Map();
  let nextId = 1;

  function b64urlToBytes(s) {
    s = s.replace(/-/g, '+').replace(/_/g, '/');
    while (s.length % 4) s += '=';
    const bin = atob(s); const out = new Uint8Array(bin.length);
    for (let i = 0; i < bin.length; i++) out[i] = bin.charCodeAt(i);
    return out;
  }
  function bytesToB64(bytes) {
    let s = '';
    for (let i = 0; i < bytes.length; i += 0x8000) s += String.fromCharCode.apply(null, bytes.subarray(i, i + 0x8000));
    return btoa(s);
  }
  function b64ToBytes(s) {
    const bin = atob(s); const out = new Uint8Array(bin.length);
    for (let i = 0; i < bin.length; i++) out[i] = bin.charCodeAt(i);
    return out;
  }
  function concat(parts) {
    const len = parts.reduce((n, p) => n + p.length, 0);
    const out = new Uint8Array(len); let o = 0;
    for (const p of parts) { out.set(p, o); o += p.length; }
    return out;
  }

  window.mcgE2E = {
    newKeyPair(cb) {
      // Relay play needs WebCrypto, which browsers only offer in a secure context (HTTPS or localhost).
      // Report the failure through the callback instead of throwing before the handler is set.
      if (!window.isSecureContext || !(window.crypto && crypto.subtle)) { cb('', ''); return; }
      crypto.subtle.generateKey({ name: 'ECDH', namedCurve: 'P-256' }, true, ['deriveBits'])
        .then(kp => crypto.subtle.exportKey('spki', kp.publicKey).then(spki => {
          const id = 'kp' + (nextId++);
          keyPairs.set(id, kp);
          const pub = bytesToB64(new Uint8Array(spki)).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '');
          cb(id, pub);
        })).catch(() => cb('', ''));
    },
    derive(kpId, remotePub, peerA, peerB, cb) {
      const kp = keyPairs.get(kpId);
      if (!kp) { cb(''); return; }
      crypto.subtle.importKey('spki', b64urlToBytes(remotePub), { name: 'ECDH', namedCurve: 'P-256' }, false, [])
        .then(remote => crypto.subtle.deriveBits({ name: 'ECDH', public: remote }, kp.privateKey, 256))
        .then(bits => {
          const raw = new Uint8Array(bits);
          if (!raw.some(b => b !== 0)) throw new Error('degenerate');
          const first = peerA <= peerB ? peerA : peerB;
          const second = peerA <= peerB ? peerB : peerA;
          const material = concat([enc.encode('MCG-PEER-E2E-V1:'), enc.encode(first), new Uint8Array([0]), enc.encode(second), new Uint8Array([0]), raw]);
          return crypto.subtle.digest('SHA-256', material);
        })
        .then(digest => crypto.subtle.importKey('raw', digest, { name: 'AES-GCM' }, false, ['encrypt', 'decrypt']))
        .then(key => { const id = 'k' + (nextId++); aesKeys.set(id, key); cb(id); })
        .catch(() => cb(''));
    },
    encrypt(keyId, plainB64, aad, cb) {
      const key = aesKeys.get(keyId);
      if (!key) { cb(''); return; }
      const iv = crypto.getRandomValues(new Uint8Array(12));
      crypto.subtle.encrypt({ name: 'AES-GCM', iv: iv, additionalData: enc.encode(aad), tagLength: 128 }, key, b64ToBytes(plainB64))
        .then(ct => cb(bytesToB64(concat([iv, new Uint8Array(ct)]))))
        .catch(() => cb(''));
    },
    decrypt(keyId, packetB64, aad, cb) {
      const key = aesKeys.get(keyId);
      const packet = b64ToBytes(packetB64);
      if (!key || packet.length <= 28) { cb(''); return; }
      crypto.subtle.decrypt({ name: 'AES-GCM', iv: packet.subarray(0, 12), additionalData: enc.encode(aad), tagLength: 128 }, key, packet.subarray(12))
        .then(pt => cb(bytesToB64(new Uint8Array(pt))))
        .catch(() => cb(''));
    },
    forget(id) { keyPairs.delete(id); aesKeys.delete(id); }
  };

  // Minimal WebSocket registry so Kotlin/Wasm can hold sockets by id.
  const sockets = new Map();
  window.mcgSocket = {
    open(url, onOpen, onMessage, onClose) {
      const id = 's' + (nextId++);
      try {
        const ws = new WebSocket(url);
        sockets.set(id, ws);
        ws.onopen = () => onOpen();
        ws.onmessage = (e) => onMessage(typeof e.data === 'string' ? e.data : '');
        ws.onclose = (e) => { sockets.delete(id); onClose(e.code || 0); };
        ws.onerror = () => {};
      } catch (e) { setTimeout(() => onClose(0), 0); }
      return id;
    },
    send(id, text) { const ws = sockets.get(id); if (!ws || ws.readyState !== 1) return false; ws.send(text); return true; },
    close(id) { const ws = sockets.get(id); if (ws) ws.close(1000, 'closed'); sockets.delete(id); }
  };

  // Bluetooth tables on Android hosts. Browsers can only connect out, to a phone the player picks from the
  // browser's own list, and only after a click. Bytes cross to Kotlin/Wasm as Base64.
  const phones = new Map();
  window.mcgBluetooth = {
    available() { return !!(window.isSecureContext && navigator.bluetooth && navigator.bluetooth.requestDevice); },
    // cb(id, reason): an empty id means no phone was picked, and why: 'off', 'cancelled' or the browser's own words.
    pick(service, cb) {
      const bluetooth = navigator.bluetooth;
      // Asked first and not waited for: waiting could use up the click that requestDevice needs.
      const on = bluetooth.getAvailability ? bluetooth.getAvailability().catch(() => true) : Promise.resolve(true);
      bluetooth.requestDevice({ filters: [{ services: [service] }] }).then(device => {
        const id = 'b' + (nextId++);
        phones.set(id, { device: device, end: null, toHost: null });
        cb(id, '');
      }).catch(e => on.then(isOn => cb('', !isOn ? 'off' : e && e.name === 'NotFoundError' ? 'cancelled' : String((e && e.message) || e))));
    },
    // One connection. onClose runs once, however it ends, unless disconnect() ended it.
    connect(id, service, toHostId, toGuestId, onOpen, onPacket, onClose) {
      const phone = phones.get(id);
      if (!phone) { setTimeout(onClose, 0); return; }
      const device = phone.device;
      const listeners = new AbortController();
      let ended = false;
      const end = (report) => {
        if (ended) return;
        ended = true;
        clearTimeout(timer);
        listeners.abort();
        if (phone.end === end) { phone.end = null; phone.toHost = null; }
        try { device.gatt.disconnect(); } catch (e) {}
        if (report) onClose();
      };
      phone.end = end;
      const timer = setTimeout(() => end(true), 20000);
      const live = (value) => { if (ended) throw new Error('ended'); return value; };
      device.addEventListener('gattserverdisconnected', () => end(true), { signal: listeners.signal });
      (async () => {
        const server = live(await device.gatt.connect());
        const table = live(await server.getPrimaryService(service));
        const toHost = live(await table.getCharacteristic(toHostId));
        const toGuest = live(await table.getCharacteristic(toGuestId));
        toGuest.addEventListener('characteristicvaluechanged', () => {
          const v = toGuest.value;
          if (!ended && v) onPacket(bytesToB64(new Uint8Array(v.buffer, v.byteOffset, v.byteLength)));
        }, { signal: listeners.signal });
        live(await toGuest.startNotifications());
        const size = live(await toHost.readValue());
        clearTimeout(timer);
        phone.toHost = toHost;
        onOpen(size.byteLength >= 2 ? size.getUint16(0) : 0);
      })().catch(() => end(true));
    },
    // Waits for the phone to confirm the packet, so the next one can't overtake it.
    write(id, b64, cb) {
      const phone = phones.get(id);
      if (!phone || !phone.toHost) { cb(false); return; }
      phone.toHost.writeValueWithResponse(b64ToBytes(b64)).then(() => cb(true)).catch(() => cb(false));
    },
    // drop() reports the end to onClose; disconnect() is the player leaving, so it doesn't.
    drop(id) { const phone = phones.get(id); if (phone && phone.end) phone.end(true); },
    disconnect(id) { const phone = phones.get(id); if (phone && phone.end) phone.end(false); phones.delete(id); }
  };

  // WebRTC data channels for browser-to-browser direct invites (no server).
  // Offers and answers carry the full SDP after ICE gathering, so one copy-paste each way is enough.
  const peers = new Map();
  const STUN = [{ urls: 'stun:stun.l.google.com:19302' }];
  function waitIce(pc) {
    return new Promise(res => {
      if (pc.iceGatheringState === 'complete') return res();
      const done = () => { if (pc.iceGatheringState === 'complete') { pc.removeEventListener('icegatheringstatechange', done); res(); } };
      pc.addEventListener('icegatheringstatechange', done);
      setTimeout(res, 4000);
    });
  }
  function wire(id, ch, onOpen, onMessage, onClose) {
    const p = peers.get(id); p.ch = ch;
    ch.onopen = () => onOpen();
    ch.onmessage = (e) => onMessage(typeof e.data === 'string' ? e.data : '');
    let closed = false;
    const closeOnce = () => { if (!closed) { closed = true; onClose(); } };
    ch.onclose = closeOnce;
    // A connection that fails before its channel opens never closes the channel: report it too.
    p.pc.addEventListener('connectionstatechange', () => {
      const s = p.pc.connectionState;
      if (s === 'failed' || s === 'closed') closeOnce();
    });
  }
  window.mcgRtc = {
    createOffer(onOffer, onOpen, onMessage, onClose) {
      const id = 'p' + (nextId++);
      const pc = new RTCPeerConnection({ iceServers: STUN });
      peers.set(id, { pc: pc, ch: null });
      wire(id, pc.createDataChannel('mcg', { ordered: true }), onOpen, onMessage, onClose);
      pc.createOffer().then(o => pc.setLocalDescription(o)).then(() => waitIce(pc))
        .then(() => onOffer(id, btoa(JSON.stringify(pc.localDescription))))
        .catch(() => { try { pc.close(); } catch (e) {} peers.delete(id); onOffer(id, ''); });
      return id;
    },
    acceptOffer(offerB64, onAnswer, onOpen, onMessage, onClose) {
      const id = 'p' + (nextId++);
      const pc = new RTCPeerConnection({ iceServers: STUN });
      peers.set(id, { pc: pc, ch: null });
      pc.ondatachannel = (e) => wire(id, e.channel, onOpen, onMessage, onClose);
      // A bad invite closes its connection, so retrying doesn't pile up open ones.
      const fail = () => { try { pc.close(); } catch (e) {} peers.delete(id); onAnswer(id, ''); };
      let offer;
      try { offer = JSON.parse(atob(offerB64)); } catch (e) { setTimeout(fail, 0); return id; }
      pc.setRemoteDescription(offer).then(() => pc.createAnswer()).then(a => pc.setLocalDescription(a))
        .then(() => waitIce(pc)).then(() => onAnswer(id, btoa(JSON.stringify(pc.localDescription))))
        .catch(fail);
      return id;
    },
    completeOffer(id, answerB64, cb) {
      const p = peers.get(id);
      if (!p) { cb(false); return; }
      let answer;
      try { answer = JSON.parse(atob(answerB64)); } catch (e) { cb(false); return; }
      p.pc.setRemoteDescription(answer).then(() => cb(true)).catch(() => cb(false));
    },
    send(id, text) { const p = peers.get(id); if (!p || !p.ch || p.ch.readyState !== 'open') return false; p.ch.send(text); return true; },
    close(id) { const p = peers.get(id); if (p) { try { p.pc.close(); } catch (e) {} } peers.delete(id); }
  };
})();

// QR scanning with the camera (BarcodeDetector, where the browser has it) and Web NFC tags.
(function () {
  window.mcgScan = {
    available() { return 'BarcodeDetector' in window && !!(navigator.mediaDevices && navigator.mediaDevices.getUserMedia); },
    current: null,
    // Closes the scan in progress (the screen that asked has gone): camera off, no result reported.
    cancel() { const c = this.current; this.current = null; if (c) c(); },
    scan(cb) {
      this.cancel();
      let done = false;
      const overlay = document.createElement('div');
      overlay.setAttribute('role', 'dialog');
      overlay.setAttribute('aria-label', 'Scan a QR code');
      overlay.style.cssText = 'position:fixed;inset:0;background:rgba(0,0,0,.92);z-index:9999;display:flex;flex-direction:column;align-items:center;justify-content:center;gap:16px';
      const video = document.createElement('video');
      video.setAttribute('playsinline', ''); video.muted = true;
      video.style.cssText = 'max-width:92vw;max-height:70vh;border-radius:12px';
      const cancel = document.createElement('button');
      cancel.textContent = 'Cancel';
      cancel.style.cssText = 'font:16px sans-serif;padding:10px 24px;border-radius:20px;border:0';
      overlay.append(video, cancel);
      document.body.append(overlay);
      let stream = null;
      const close = () => {
        if (done) return false; done = true;
        if (stream) stream.getTracks().forEach(t => t.stop());
        overlay.remove();
        if (this.current === silent) this.current = null;
        return true;
      };
      const finish = (text) => { if (close()) cb(text || ''); };
      const silent = () => { close(); };
      this.current = silent;
      cancel.onclick = () => finish('');
      const detector = new BarcodeDetector({ formats: ['qr_code'] });
      navigator.mediaDevices.getUserMedia({ video: { facingMode: 'environment' } }).then(s => {
        // Cancelled while the permission prompt was open: turn the camera straight off.
        if (done) { s.getTracks().forEach(t => t.stop()); return; }
        stream = s; video.srcObject = s; return video.play();
      }).then(() => {
        const tick = () => {
          if (done) return;
          detector.detect(video).then(codes => {
            if (codes.length && codes[0].rawValue) finish(codes[0].rawValue); else setTimeout(tick, 250);
          }).catch(() => setTimeout(tick, 500));
        };
        tick();
      }).catch(() => finish(''));
    }
  };
  window.mcgNfc = {
    available() { return 'NDEFReader' in window; },
    write(text, cb) {
      try { new NDEFReader().write({ records: [{ recordType: 'url', data: text }] }).then(() => cb(true)).catch(() => cb(false)); }
      catch (e) { cb(false); }
    },
    current: null,
    // One read at a time: a new read replaces the last, and cancel() (called when the screen closes)
    // stops it. A cancelled read never calls back.
    read(cb) {
      this.cancel();
      try {
        const reader = new NDEFReader();
        const ctl = new AbortController();
        this.current = ctl;
        const live = () => this.current === ctl && !ctl.signal.aborted;
        reader.onreading = (ev) => {
          if (!live()) return;
          const dec = new TextDecoder();
          for (const r of ev.message.records) {
            if (r.recordType === 'url' || r.recordType === 'text') { this.cancel(); cb(dec.decode(r.data)); return; }
          }
        };
        reader.scan({ signal: ctl.signal }).catch(() => { if (live()) { this.current = null; cb(''); } });
      } catch (e) { this.current = null; cb(''); }
    },
    cancel() {
      if (this.current) { this.current.abort(); this.current = null; }
    }
  };
  // Audio modem I/O for the shared 4-FSK modem in :core. Samples cross the Wasm boundary as
  // Base64 of 16-bit little-endian PCM at 44.1 kHz, the rate the modem is built for.
  window.mcgAudio = {
    RATE: 44100,
    ctx: null, stream: null, source: null, proc: null, request: 0,
    available() { return !!(window.AudioContext || window.webkitAudioContext); },
    micAvailable() { return !!(navigator.mediaDevices && navigator.mediaDevices.getUserMedia) && window.isSecureContext; },
    context() {
      if (!this.ctx) {
        const C = window.AudioContext || window.webkitAudioContext;
        try { this.ctx = new C({ sampleRate: this.RATE }); } catch (e) { this.ctx = new C(); }
      }
      if (this.ctx.state === 'suspended') this.ctx.resume();
      return this.ctx;
    },
    play(b64, done) {
      try {
        const ctx = this.context();
        const bin = atob(b64);
        const n = bin.length >> 1;
        const buf = ctx.createBuffer(1, n, this.RATE);
        const ch = buf.getChannelData(0);
        for (let i = 0; i < n; i++) {
          let v = bin.charCodeAt(2 * i) | (bin.charCodeAt(2 * i + 1) << 8);
          if (v >= 32768) v -= 65536;
          ch[i] = v / 32768;
        }
        const src = ctx.createBufferSource();
        src.buffer = buf;
        src.connect(ctx.destination);
        src.onended = () => done(true);
        src.start();
      } catch (e) { done(false); }
    },
    listen(onChunk, onError) {
      this.stop();
      const req = this.request;
      let ctx;
      // No usable AudioContext: say so instead of leaving the screen on "Listening…".
      try { ctx = this.context(); } catch (e) { onError(String((e && e.message) || e)); return; }
      navigator.mediaDevices.getUserMedia({ audio: { echoCancellation: false, noiseSuppression: false, autoGainControl: false } })
        .then((stream) => {
          // Stopped (or replaced) before permission came back: release the microphone at once.
          if (req !== this.request) { stream.getTracks().forEach((t) => t.stop()); return; }
          this.stream = stream;
          try {
          this.source = ctx.createMediaStreamSource(stream);
          this.proc = ctx.createScriptProcessor(4096, 1, 1);
          const ratio = ctx.sampleRate / this.RATE;
          let t = 0;      // read position in the current input block; -1 is the previous block's last sample
          let prev = 0;
          this.proc.onaudioprocess = (e) => {
            const d = e.inputBuffer.getChannelData(0);
            const at = (k) => (k < 0 ? prev : d[k]);
            let s = '';
            // Linear resample to 44.1 kHz when the device runs at another rate.
            while (t <= d.length - 1) {
              const i = Math.floor(t), f = t - i;
              const x = f === 0 ? at(i) : at(i) * (1 - f) + at(i + 1) * f;
              let v = Math.round(Math.max(-1, Math.min(1, x)) * 32767);
              if (v < 0) v += 65536;
              s += String.fromCharCode(v & 255, v >> 8);
              t += ratio;
            }
            t -= d.length;
            prev = d[d.length - 1];
            onChunk(btoa(s));
          };
          this.source.connect(this.proc);
          this.proc.connect(ctx.destination);
          } catch (e) {
            // Release the microphone and any half-built nodes before reporting the failure.
            this.stop();
            onError(String((e && e.message) || e));
          }
        })
        .catch((e) => { if (req === this.request) onError(String((e && e.message) || e)); });
    },
    stop() {
      this.request++;
      if (this.proc) { this.proc.disconnect(); this.proc.onaudioprocess = null; this.proc = null; }
      if (this.source) { this.source.disconnect(); this.source = null; }
      if (this.stream) { this.stream.getTracks().forEach((t) => t.stop()); this.stream = null; }
    }
  };
})();
