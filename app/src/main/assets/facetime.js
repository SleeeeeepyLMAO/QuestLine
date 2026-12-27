// Runs inside FaceTime's own page. When it asks for a camera it gets the headset's view, and when it
// asks for a microphone it gets the headset's mic with the game's sound mixed in.
(() => {
  if (window !== top || window.__questline || !window.questline) return; window.__questline = true;
  const md = navigator.mediaDevices, realMedia = md.getUserMedia.bind(md), realList = md.enumerateDevices.bind(md), Peer = RTCPeerConnection;
  const me = '__NAME__', peers = new Set();
  const line = 'mc_' + Math.random().toString(36).slice(2, 12), ID = 'questline-view';
  let pc, view, sound, queue = [], answered, retry, seen; let ready = new Promise(r => seen = r);
  const tell = (type, payload) => questline.postMessage(JSON.stringify({type, payload: {...payload, connectionId: line}}));

  async function link() {
    answered = false; queue = []; pc = new Peer();
    pc.addTransceiver('audio', {direction: 'recvonly'}); pc.addTransceiver('video', {direction: 'recvonly'});
    pc.ontrack = e => { try { e.receiver.playoutDelayHint = 0; e.receiver.jitterBufferTarget = 0; } catch (_) {}  if (e.track.kind === 'video') { view = e.track; view.muted ? view.addEventListener('unmute', () => seen(), {once: true}) : seen(); } else { sound = new MediaStream([e.track]); join(); } };
    pc.onicecandidate = e => e.candidate && tell('CANDIDATE', {candidate: e.candidate.toJSON()});
    pc.onconnectionstatechange = () => { if (pc.connectionState === 'failed') { clearTimeout(retry); retry = setTimeout(link, 800); } };
    await pc.setLocalDescription(await pc.createOffer()); tell('OFFER', {sdp: {type: 'offer', sdp: pc.localDescription.sdp}});
  }
  questline.onmessage = async e => { const m = JSON.parse(e.data), p = m.payload || {};
    if (m.type === 'ANSWER') { await pc.setRemoteDescription(p.sdp); answered = true; queue.forEach(c => pc.addIceCandidate(c)); queue = []; }
    else if (m.type === 'CANDIDATE') answered ? pc.addIceCandidate(p.candidate) : queue.push(p.candidate); };

  // FaceTime reads a camera's details, so the view answers like one.
  function camera(t) {
    const settings = t.getSettings.bind(t), copy = t.clone.bind(t);
    Object.defineProperty(t, 'label', {value: 'Headset view'});
    t.getSettings = () => ({width: 1280, height: 720, frameRate: 30, ...settings(), deviceId: ID, groupId: ID});
    t.getCapabilities = () => ({deviceId: ID, groupId: ID, width: {min: 1, max: 1280}, height: {min: 1, max: 720}, frameRate: {min: 1, max: 30}, facingMode: []});
    // FaceTime marks its video as "detail", which keeps faces sharp by skipping frames. A game needs the opposite.
    try { t.contentHint = 'motion'; Object.defineProperty(t, 'contentHint', {get: () => 'motion', set() {}}); } catch (_) {}
    t.applyConstraints = async () => {}; t.clone = () => camera(copy()); return t;
  }

  let ctx, out, gameNode, tap;
  function mixer() { if (!ctx) { ctx = new AudioContext({latencyHint: 'interactive'}); join(); } ctx.resume(); return ctx; }
  function join() { if (!ctx || !sound) return; tap = tap || Object.assign(new Audio(), {muted: true}); tap.srcObject = sound; tap.play().catch(() => {}); gameNode && gameNode.disconnect(); gameNode = ctx.createMediaStreamSource(sound); buses.forEach(b => gameNode.connect(b)); }
  const buses = new Set();
  async function voice(want) {
    const mic = (await realMedia({audio: want})).getAudioTracks()[0], c = mixer(), bus = c.createMediaStreamDestination();
    c.createMediaStreamSource(new MediaStream([mic])).connect(bus); buses.add(bus); gameNode && gameNode.connect(bus);
    const t = bus.stream.getAudioTracks()[0], stop = t.stop.bind(t);
    Object.defineProperty(t, 'label', {value: mic.label}); t.getSettings = () => mic.getSettings(); t.getCapabilities = () => mic.getCapabilities(); t.applyConstraints = x => mic.applyConstraints(x);
    t.stop = () => { stop(); mic.stop(); buses.delete(bus); }; mic.addEventListener('ended', () => t.dispatchEvent(new Event('ended'))); return t;
  }

  let spoken, was; setInterval(() => { const m = !!spoken && (!spoken.enabled || spoken.readyState === 'ended'); if (m !== was) { was = m; tell('MUTED', {muted: m}); } }, 250);
  md.getUserMedia = async want => {
    const got = [];
    if (want && want.audio) got.push(spoken = await voice(want.audio));
    if (want && want.video) { await Promise.race([ready, new Promise((_, no) => setTimeout(() => no(new DOMException('The headset view is not ready', 'NotReadableError')), 15000))]); got.push(camera(view.clone())); }
    if (!got.length) return realMedia(want);
    return new MediaStream(got);
  };
  md.enumerateDevices = async () => { const l = (await realList()).filter(d => d.kind !== 'videoinput'); l.push({kind: 'videoinput', deviceId: ID, groupId: ID, label: 'Headset view', toJSON() { return {...this}; }}); return l; };
  link();

  // FaceTime sends up to three sizes at once: small, medium and large. It normally asks the camera to shrink
  // the picture for each. This view can't, so the sender does it, or all three would go out full size.
  const setup = RTCRtpSender.prototype.setParameters, area = rate => rate <= 60000 ? 192 * 192 : rate <= 250000 ? 320 * 320 : 720 * 720;
  RTCRtpSender.prototype.setParameters = function (p) {
    try { if (view && p && p.degradationPreference === 'maintain-resolution') { const size = view.getSettings(), full = Math.max((size.width || 960) * (size.height || 540), 960 * 540);
      p = {...p, degradationPreference: 'maintain-framerate', encodings: p.encodings.map(e => ({...e, scaleResolutionDownBy: Math.max(1, Math.sqrt(full / area(e.maxBitrate || 800000))), maxFramerate: e.maxFramerate === 30 && e.maxBitrate > 250000 ? 40 : e.maxFramerate}))}; } } catch (_) {}
    return setup.call(this, p);
  };

  // How the picture leaves for Apple, so a slow step can be found.
  const local = Peer.prototype.setLocalDescription; Peer.prototype.setLocalDescription = function (...a) { if (this !== pc) peers.add(this); return local.apply(this, a); };
  setInterval(async () => { for (const p of peers) { if (p.connectionState === 'closed') { peers.delete(p); continue; }
    try { const all = [...(await p.getStats()).values()], v = all.filter(s => s.type === 'outbound-rtp' && s.kind === 'video' && s.framesPerSecond).sort((a, b) => b.frameWidth - a.frameWidth)[0], r = all.find(s => s.type === 'candidate-pair' && s.nominated);
      if (v) tell('STATS', {text: `${Math.round(v.framesPerSecond)} to FaceTime at ${v.frameWidth}x${v.frameHeight}, held back by ${v.qualityLimitationReason || 'nothing'}, encoder ${v.encoderImplementation || '?'}, delay ${r ? Math.round((r.currentRoundTripTime || 0) * 1000) : '?'} ms`}); } catch (_) {} } }, 10000);

  // Types your saved name and presses Join, so accepting a call is one press. Only once each, and never after you typed something.
  const done = new Set(), shown = e => e && e.offsetParent !== null && !e.disabled;
  const press = names => { const b = [...document.querySelectorAll('button,[role=button]')].find(b => shown(b) && names.includes((b.innerText || b.ariaLabel || '').trim().toLowerCase())); if (b) { b.click(); return true; } };
  const auto = setInterval(() => {
    const box = [...document.querySelectorAll('input:not([type]),input[type=text]')].find(shown);
    if (box && me && !box.value && !done.has('name')) { done.add('name'); Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value').set.call(box, me); box.dispatchEvent(new Event('input', {bubbles: true})); box.dispatchEvent(new Event('change', {bubbles: true})); }
    else if (box && box.value === me && done.has('name') && !done.has('go')) { if (press(['continue'])) done.add('go'); }
    else if (!box && !done.has('join')) { if (press(['join', 'join call'])) { done.add('join'); clearInterval(auto); } }
  }, 700);
  setTimeout(() => clearInterval(auto), 90000);
})();
