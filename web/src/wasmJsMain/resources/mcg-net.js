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
    ch.onclose = () => onClose();
  }
  window.mcgRtc = {
    createOffer(onOffer, onOpen, onMessage, onClose) {
      const id = 'p' + (nextId++);
      const pc = new RTCPeerConnection({ iceServers: STUN });
      peers.set(id, { pc: pc, ch: null });
      wire(id, pc.createDataChannel('mcg', { ordered: true }), onOpen, onMessage, onClose);
      pc.createOffer().then(o => pc.setLocalDescription(o)).then(() => waitIce(pc))
        .then(() => onOffer(id, btoa(JSON.stringify(pc.localDescription))))
        .catch(() => onOffer(id, ''));
      return id;
    },
    acceptOffer(offerB64, onAnswer, onOpen, onMessage, onClose) {
      const id = 'p' + (nextId++);
      const pc = new RTCPeerConnection({ iceServers: STUN });
      peers.set(id, { pc: pc, ch: null });
      pc.ondatachannel = (e) => wire(id, e.channel, onOpen, onMessage, onClose);
      let offer;
      try { offer = JSON.parse(atob(offerB64)); } catch (e) { setTimeout(() => onAnswer(id, ''), 0); return id; }
      pc.setRemoteDescription(offer).then(() => pc.createAnswer()).then(a => pc.setLocalDescription(a))
        .then(() => waitIce(pc)).then(() => onAnswer(id, btoa(JSON.stringify(pc.localDescription))))
        .catch(() => onAnswer(id, ''));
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
    scan(cb) {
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
      const finish = (text) => {
        if (done) return; done = true;
        if (stream) stream.getTracks().forEach(t => t.stop());
        overlay.remove(); cb(text || '');
      };
      cancel.onclick = () => finish('');
      const detector = new BarcodeDetector({ formats: ['qr_code'] });
      navigator.mediaDevices.getUserMedia({ video: { facingMode: 'environment' } }).then(s => {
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
    read(cb) {
      try {
        const reader = new NDEFReader();
        const ctl = new AbortController();
        reader.onreading = (ev) => {
          const dec = new TextDecoder();
          for (const r of ev.message.records) {
            if (r.recordType === 'url' || r.recordType === 'text') { ctl.abort(); cb(dec.decode(r.data)); return; }
          }
        };
        reader.scan({ signal: ctl.signal }).catch(() => cb(''));
      } catch (e) { cb(''); }
    }
  };
})();
