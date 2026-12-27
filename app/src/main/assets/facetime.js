// Runs inside FaceTime's own page. When it asks for a camera it gets the headset's view, and when it
// asks for a microphone it gets the headset's mic with the game's sound mixed in.
(() => {
  if (window !== top || window.__questline || !window.questline) return; window.__questline = true;
  const md = navigator.mediaDevices, realMedia = md.getUserMedia.bind(md), realList = md.enumerateDevices.bind(md), Peer = RTCPeerConnection;
  const line = 'mc_' + Math.random().toString(36).slice(2, 12), ID = 'questline-view';
  let pc, view, sound, queue = [], answered, retry, seen; let ready = new Promise(r => seen = r);
  const tell = (type, payload) => questline.postMessage(JSON.stringify({type, payload: {...payload, connectionId: line}}));

  async function link() {
    answered = false; queue = []; pc = new Peer();
    pc.addTransceiver('audio', {direction: 'recvonly'}); pc.addTransceiver('video', {direction: 'recvonly'});
    pc.ontrack = e => { if (e.track.kind === 'video') { view = e.track; view.muted ? view.addEventListener('unmute', () => seen(), {once: true}) : seen(); } else { sound = new MediaStream([e.track]); join(); } };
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
})();
