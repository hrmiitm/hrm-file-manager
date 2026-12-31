/**
 * Shows the phone's screen and sends mouse, touch and keyboard to it.
 * The picture comes over WebRTC directly from the phone. Two data channels carry the input: "control"
 * keeps the order and loses nothing, "moves" is for pointer positions, where only the newest counts.
 */
(function () {
  'use strict';

  const $ = id => document.getElementById(id);
  const show = (element, visible) => element.classList.toggle('hidden', !visible);

  const theme = localStorage.getItem('hrm_theme') || (matchMedia('(prefers-color-scheme: light)').matches ? 'light' : 'dark');
  document.body.className = `theme-${theme}`;

  const video = $('video');
  const picture = $('picture');
  const screen = $('screen');
  const typing = $('typing');

  let connection = null; // { peer, control, moves, ready }
  let phone = null; // The last "state" message
  let attempt = 0;
  let retryTimer = 0;
  let leaving = false;

  // ---- Reaching the phone ----

  class HttpError extends Error {
    constructor(status, body) {
      super(body.error || `Error ${status}`);
      this.status = status;
      this.pinRequired = status === 401;
    }
  }

  async function request(path, options = {}) {
    const response = await fetch(path, { cache: 'no-store', ...options });
    const body = await response.json().catch(() => ({}));
    if (!response.ok) throw new HttpError(response.status, body);
    return body;
  }

  const post = (path, body) => request(path, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(body)
  });

  function showCard(title, text = '', { code = '', button = '', onClick = null, pin = false } = {}) {
    show($('card'), true);
    $('cardTitle').textContent = title;
    $('cardText').textContent = text;
    $('cardCode').textContent = code;
    show($('cardCode'), !!code);
    show($('pinForm'), pin);
    if (pin) $('pin').focus();
    $('cardButton').textContent = button;
    $('cardButton').onclick = onClick;
    show($('cardButton'), !!button);
  }

  function setStatus(text) {
    $('status').textContent = text;
  }

  function retry(delay) {
    clearTimeout(retryTimer);
    retryTimer = setTimeout(start, delay);
  }

  // One browser has one connection. Without this, two tabs would take it from each other again and again.
  const tabs = new BroadcastChannel('hrm_remote');
  tabs.onmessage = () => {
    clearTimeout(retryTimer);
    attempt++;
    disconnect();
    setStatus('Not connected');
    showCard('Open in another tab', 'This browser shows the phone in another tab or window.', { button: 'Show It Here', onClick: start });
  };

  async function start() {
    clearTimeout(retryTimer);
    const mine = ++attempt;
    try {
      const state = await request('/api/remote/state');
      if (mine !== attempt) return;
      if (state.device) {
        $('device').textContent = state.device;
        document.title = state.device;
      }
      if (!state.on) {
        disconnect();
        setStatus('Off');
        showCard('Remote control is off', 'On the phone, open HRM File Manager, choose Remote Control and turn it on. This page connects by itself.');
        retry(2500);
      } else if (!state.approved) {
        setStatus('Not allowed yet');
        showCard('Ask the phone?', 'The first time, somebody has to allow this browser on the phone.', { button: 'Ask the Phone', onClick: () => pair(mine) });
      } else {
        setStatus('Connecting…');
        await connect(mine);
      }
    } catch (error) {
      if (mine !== attempt) return;
      disconnect();
      if (error.pinRequired) {
        setStatus('PIN needed');
        showCard('Enter the PIN', 'This share is protected. The PIN is shown on the phone.', { pin: true });
      } else {
        setStatus('Not connected');
        showCard('The phone cannot be reached', error instanceof HttpError ? error.message : 'Is it on, and in the same Wi-Fi? Trying again…');
        retry(3000);
      }
    }
  }

  $('pinForm').addEventListener('submit', async event => {
    event.preventDefault();
    const pin = $('pin').value;
    $('pin').value = '';
    try {
      await post('/api/auth', { pin });
      start();
    } catch (error) {
      $('cardText').textContent = error.message;
    }
  });

  async function pair(mine) {
    const again = { button: 'Ask Again', onClick: () => pair(mine) };
    try {
      const asked = await post('/api/remote/pair', {});
      showCard('Allow this browser on the phone', 'Check that the phone shows the same code, then tap Allow there.', { code: asked.code });
      let answer = 'WAITING';
      while (answer === 'WAITING') {
        await new Promise(resolve => setTimeout(resolve, 700));
        if (mine !== attempt) return;
        answer = (await request(`/api/remote/pair?id=${asked.id}`)).answer;
      }
      if (answer === 'ALLOWED') start();
      else if (answer === 'DENIED') showCard('The phone said no', 'Ask again only if this was a mistake.', again);
      else showCard('Nobody answered', 'The question on the phone is gone after two minutes.', again);
    } catch (error) {
      if (mine === attempt) showCard('Not possible now', error.message, again);
    }
  }

  // ---- The connection ----

  // Phones encode H.264 with their video chip and everything else with the processor. The phone answers
  // in the order asked for here; one without such a chip leaves H.264 out, and VP8 is next.
  function preferH264(transceiver) {
    const codecs = RTCRtpReceiver.getCapabilities?.('video')?.codecs;
    if (!codecs || !transceiver.setCodecPreferences) return;
    const isH264 = codec => codec.mimeType.toLowerCase() === 'video/h264';
    transceiver.setCodecPreferences([...codecs.filter(isH264), ...codecs.filter(codec => !isH264(codec))]);
  }

  async function connect(mine) {
    disconnect();
    tabs.postMessage('connecting');
    // No servers: phone and laptop find each other in the local network.
    const peer = new RTCPeerConnection({ bundlePolicy: 'max-bundle' });
    const current = {
      peer,
      control: peer.createDataChannel('control'),
      moves: peer.createDataChannel('moves', { ordered: false, maxRetransmits: 0 }),
      pictures: peer.createDataChannel('pictures')
    };
    connection = current;
    const transceiver = peer.addTransceiver('video', { direction: 'recvonly' });
    const receiver = transceiver.receiver;
    preferH264(transceiver);
    // Show every frame at once. The usual buffer makes films smooth, but here it is only delay.
    if ('jitterBufferTarget' in receiver) receiver.jitterBufferTarget = 0;
    if ('playoutDelayHint' in receiver) receiver.playoutDelayHint = 0;

    peer.ontrack = event => { video.srcObject = new MediaStream([event.track]); };
    current.control.onmessage = event => { if (connection === current) onMessage(JSON.parse(event.data)); };
    receivePictures(current.pictures);

    const lost = () => {
      if (connection !== current || leaving) return;
      disconnect();
      setStatus('Connection lost');
      showCard('Connection lost', 'Connecting again…');
      retry(500);
    };
    let waiting = 0;
    peer.onconnectionstatechange = () => {
      clearTimeout(waiting);
      if (peer.connectionState === 'failed') lost();
      // Wi-Fi often comes back within moments.
      if (peer.connectionState === 'disconnected') waiting = setTimeout(lost, 2500);
    };
    current.control.onclose = lost;

    await peer.setLocalDescription();
    await gathered(peer);
    const { sdp } = await post('/api/remote/offer', { sdp: peer.localDescription.sdp });
    if (mine !== attempt || connection !== current) return;
    await peer.setRemoteDescription({ type: 'answer', sdp });
    setTimeout(() => { if (peer.connectionState !== 'connected') lost(); }, 12000);
  }

  function gathered(peer) {
    return new Promise(resolve => {
      const check = () => { if (peer.iceGatheringState === 'complete') resolve(); };
      peer.addEventListener('icegatheringstatechange', check);
      setTimeout(resolve, 1000);
      check();
    });
  }

  function disconnect() {
    const old = connection;
    connection = null;
    phone = null;
    pointers.clear();
    lastStats = null;
    encoder = null;
    $('numbers').textContent = '';
    if (old) old.peer.close();
    video.srcObject = null;
    update();
  }

  function send(message) {
    const channel = connection && connection.control;
    if (!channel || channel.readyState !== 'open') return false;
    channel.send(JSON.stringify(message));
    return true;
  }

  function onMessage(message) {
    switch (message.t) {
      case 'state':
        phone = message;
        update();
        break;
      case 'stats':
        encoder = { previous: encoder && encoder.now, now: message };
        break;
      case 'unlock':
        showUnlock(message);
        break;
      case 'bye':
        disconnect();
        start();
        break;
    }
  }

  // Leaving the page frees the control for another browser at once.
  addEventListener('pagehide', () => {
    leaving = true;
    send({ t: 'bye' });
  });
  addEventListener('pageshow', event => { if (event.persisted) location.reload(); });

  // ---- What the page shows ----

  const inControl = () => !!phone && phone.control === 'you' && phone.input === 'READY';

  function update() {
    const hasImage = !!phone && (phone.video || phone.pictures);
    show(screen, hasImage);
    show($('tools'), !!phone);
    show($('phoneKeys'), inControl());
    show(video, !!phone && phone.video);
    show(picture, !!phone && !phone.video && phone.pictures);
    if (!phone || !phone.locked) show($('unlock'), false);
    show($('pattern'), !$('unlock').classList.contains('hidden') && patternArea !== null);
    if (!phone) {
      show($('hint'), false);
      return;
    }
    $('quality').value = phone.quality;
    $('quality').disabled = $('dim').disabled = phone.control !== 'you';
    $('dim').setAttribute('aria-pressed', String(phone.dim));
    $('handOver').textContent = phone.control === 'you' ? 'Stop controlling' : 'Take control';
    show($('handOver'), phone.control !== 'other');
    setStatus(phone.control === 'you' ? 'Connected' : phone.control === 'other' ? 'Watching; another browser controls' : 'Watching');

    if (hasImage) show($('card'), false);
    else if (phone.locked) showCard('The phone is locked', phone.input === 'READY' ? '' : 'Unlock it by hand to see it again.');
    else {
      showCard('The phone does not show its screen', 'Android wants the permission again. Confirm it on the phone.',
        phone.control === 'you' ? { button: 'Ask on the Phone', onClick: () => send({ t: 'consent' }) } : {});
    }
    updateHint();
    layout();
  }

  function updateHint() {
    let text = '';
    let button = '';
    let onClick = null;
    if (phone.input !== 'READY') {
      text = 'You can watch. To click and type, turn on control on the phone: open Remote Control in HRM File Manager.';
    } else if (phone.control === 'nobody') {
      text = 'Nobody controls the phone. Click its screen to take over.';
    } else if (phone.locked && phone.control === 'you') {
      text = 'The phone is locked.';
      button = 'Unlock…';
      onClick = () => send({ t: 'unlock' });
    } else if (!phone.awake) {
      text = 'The phone\'s screen is off.';
      if (phone.control === 'you') {
        button = 'Switch On';
        onClick = () => send({ t: 'wake' });
      }
    } else if (!phone.video && phone.pictures) {
      text = 'Slow picture: Android wants the permission for the live picture again.';
      if (phone.control === 'you') {
        button = 'Ask on the Phone';
        onClick = () => send({ t: 'consent' });
      }
    }
    $('hintText').textContent = text;
    $('hintButton').textContent = button;
    $('hintButton').onclick = onClick;
    show($('hintButton'), !!button);
    show($('hint'), !!text);
  }

  /** Fits the phone's screen into the window. The borders that the video has around it stay outside. */
  function layout() {
    if (!phone || screen.classList.contains('hidden')) return;
    const shape = phone.screen;
    const stage = $('stage').getBoundingClientRect();
    const scale = Math.min(stage.width / shape.w, stage.height / shape.h);
    // Whole pixels, so that text is not blurred when it is shown at its real size.
    const pixel = value => Math.round(value * devicePixelRatio) / devicePixelRatio;
    const width = pixel(shape.w * scale);
    const height = pixel(shape.h * scale);
    Object.assign(screen.style, {
      left: `${pixel((stage.width - width) / 2)}px`, top: `${pixel((stage.height - height) / 2)}px`,
      width: `${width}px`, height: `${height}px`
    });
    const x = width / shape.width;
    const y = height / shape.height;
    Object.assign(video.style, {
      left: `${-shape.left * x}px`, top: `${-shape.top * y}px`, width: `${shape.frameW * x}px`, height: `${shape.frameH * y}px`
    });
    Object.assign(picture.style, { left: 0, top: 0, width: '100%', height: '100%' });
    if (patternArea) {
      Object.assign($('pattern').style, {
        left: `${patternArea.left / shape.w * 100}%`, top: `${patternArea.top / shape.h * 100}%`,
        width: `${(patternArea.right - patternArea.left) / shape.w * 100}%`,
        height: `${(patternArea.bottom - patternArea.top) / shape.h * 100}%`
      });
    }
  }
  new ResizeObserver(layout).observe($('stage'));

  /** Single pictures of the lock screen: first their size as text, then the bytes in pieces. */
  function receivePictures(channel) {
    channel.binaryType = 'arraybuffer';
    let pieces = [];
    let missing = 0;
    channel.onmessage = event => {
      if (typeof event.data === 'string') {
        pieces = [];
        missing = Number(event.data);
        return;
      }
      pieces.push(event.data);
      missing -= event.data.byteLength;
      if (missing !== 0) return;
      const old = picture.src;
      picture.src = URL.createObjectURL(new Blob(pieces, { type: 'image/jpeg' }));
      if (old) URL.revokeObjectURL(old);
    };
  }

  // ---- Mouse and touch ----

  const pointers = new Map(); // The browser's pointer id -> finger 0 to 9 on the phone
  let counter = 0;
  let middleClickAt = -Infinity;

  /** A place in the window as a pixel on the phone. */
  function toPhone(event) {
    const box = screen.getBoundingClientRect();
    const place = (value, start, length, size) =>
      Math.round(Math.min(Math.max((value - start) / length, 0), 1) * (size - 1) * 10) / 10;
    return {
      x: place(event.clientX, box.left, box.width, phone.screen.w),
      y: place(event.clientY, box.top, box.height, phone.screen.h)
    };
  }

  screen.addEventListener('pointerdown', event => {
    event.preventDefault();
    typing.focus({ preventScroll: true });
    if (phone && phone.control === 'nobody') send({ t: 'take' });
    if (!inControl()) return;
    if (event.pointerType === 'mouse' && event.button !== 0) {
      if (event.button === 1) send({ t: 'go', a: 'home' });
      if (event.button === 2) send({ t: 'go', a: 'back' });
      return;
    }
    let finger = 0;
    while ([...pointers.values()].includes(finger)) finger++;
    if (finger > 9) return;
    screen.setPointerCapture(event.pointerId);
    pointers.set(event.pointerId, finger);
    send({ t: 'down', i: finger, n: ++counter, ...toPhone(event) });
  });

  screen.addEventListener('pointermove', event => {
    const finger = pointers.get(event.pointerId);
    const channel = connection && connection.moves;
    if (finger === undefined || !phone || !channel || channel.readyState !== 'open') return;
    // The browser collects positions between two frames. A few of them keep fast strokes round.
    const all = event.getCoalescedEvents ? event.getCoalescedEvents() : [];
    const events = all.length ? all : [event];
    let last = -Infinity;
    events.forEach((each, index) => {
      if (index < events.length - 1 && each.timeStamp - last < 4) return;
      last = each.timeStamp;
      const { x, y } = toPhone(each);
      channel.send(`${++counter} ${finger} ${x} ${y}`);
    });
  });

  screen.addEventListener('pointerup', event => {
    if (event.button === 1) middleClickAt = performance.now();
    const finger = pointers.get(event.pointerId);
    if (finger === undefined) return;
    pointers.delete(event.pointerId);
    if (phone) send({ t: 'up', i: finger, ...toPhone(event) });
  });

  function letGo() {
    if (pointers.size === 0) return;
    pointers.clear();
    send({ t: 'cancel' });
  }
  screen.addEventListener('pointercancel', letGo);
  addEventListener('blur', letGo);
  screen.addEventListener('contextmenu', event => event.preventDefault());

  let wheel = null;
  screen.addEventListener('wheel', event => {
    event.preventDefault(); // Also keeps Ctrl+wheel from zooming the page
    if (!inControl()) return;
    const unit = event.deltaMode === 1 ? 32 : event.deltaMode === 2 ? innerHeight * 0.8 : 1;
    if (!wheel) {
      wheel = { dx: 0, dy: 0, zoom: 0 };
      requestAnimationFrame(sendWheel);
    }
    wheel.at = event;
    if (event.ctrlKey) wheel.zoom += event.deltaY * unit;
    else {
      // Shift turns the wheel sideways; some browsers have done that already.
      const sideways = event.shiftKey && !event.deltaX;
      wheel.dx += (sideways ? event.deltaY : event.deltaX) * unit;
      wheel.dy += (sideways ? 0 : event.deltaY) * unit;
    }
  }, { passive: false });

  function sendWheel() {
    const { at, dx, dy, zoom } = wheel;
    wheel = null;
    if (!phone) return;
    const perPixel = phone.screen.w / screen.clientWidth;
    if (dx || dy) send({ t: 'wheel', ...toPhone(at), dx: Math.round(dx * perPixel), dy: Math.round(dy * perPixel) });
    // A touchpad sends many small steps, a mouse wheel one of about 100.
    if (zoom) send({ t: 'zoom', ...toPhone(at), f: Math.exp(-Math.max(-100, Math.min(100, zoom)) * 0.004) });
  }

  // ---- Keyboard ----

  const SPECIAL = new Set(['Enter', 'Backspace', 'Delete', 'Tab', 'Escape', 'ArrowUp', 'ArrowDown', 'ArrowLeft',
    'ArrowRight', 'Home', 'End', 'PageUp', 'PageDown']);
  const SHIFT = 0x1;
  const CTRL = 0x1000;

  typing.addEventListener('keydown', event => {
    // 229: the key belongs to an input method. Safari reports its Enter only this way.
    if (event.isComposing || event.key === 'Process' || event.keyCode === 229 || !inControl()) return;
    const ctrl = event.ctrlKey || event.metaKey;
    const meta = (event.shiftKey ? SHIFT : 0) | (ctrl ? CTRL : 0);
    if (SPECIAL.has(event.key) && !event.altKey) {
      event.preventDefault();
      send({ t: 'key', k: event.key, m: meta });
    } else if (ctrl && !event.altKey && ['a', 'c', 'x', 'z'].includes(event.key.toLowerCase())) {
      event.preventDefault();
      send({ t: 'key', k: event.key.toLowerCase(), m: meta });
    }
  });

  /** Text arrives here from every keyboard layout, dead keys, emoji pickers and input methods. */
  function sendTyped() {
    const text = typing.value;
    typing.value = '';
    if (text && inControl()) send({ t: 'text', s: text });
  }
  typing.addEventListener('input', event => { if (!event.isComposing) sendTyped(); });
  typing.addEventListener('compositionend', sendTyped);

  typing.addEventListener('paste', event => {
    event.preventDefault();
    // On Linux a middle click also pastes what is selected anywhere on the laptop. Here it means Home.
    if (performance.now() - middleClickAt < 300) return;
    const text = event.clipboardData.getData('text/plain');
    if (!text || !inControl()) return;
    if (text.length > 50000) toast('This text is too long to paste. Send it as a file or with the clipboard page.');
    else send({ t: 'text', s: text });
  });

  // ---- Buttons ----

  $('phoneKeys').addEventListener('click', event => {
    const button = event.target.closest('[data-go]');
    if (!button) return;
    send({ t: 'go', a: button.dataset.go });
    typing.focus({ preventScroll: true });
  });
  $('quality').addEventListener('change', () => {
    send({ t: 'set', quality: $('quality').value });
    typing.focus({ preventScroll: true });
  });
  $('dim').addEventListener('click', () => send({ t: 'set', dim: !phone.dim }));
  $('handOver').addEventListener('click', () => send({ t: phone.control === 'you' ? 'leave' : 'take' }));
  // The keyboard goes on typing on the phone after a click on one of these.
  for (const id of ['dim', 'screenshot', 'handOver', 'hintButton', 'unlockClose']) {
    $(id).addEventListener('click', () => typing.focus({ preventScroll: true }));
  }
  $('fullscreen').addEventListener('click', () => {
    if (document.fullscreenElement) document.exitFullscreen();
    else document.documentElement.requestFullscreen();
    typing.focus({ preventScroll: true });
  });

  $('screenshot').addEventListener('click', () => {
    const shape = phone && phone.screen;
    if (!shape) return;
    const canvas = document.createElement('canvas');
    const context = canvas.getContext('2d');
    if (phone.video && video.videoWidth) {
      const scale = video.videoWidth / shape.frameW;
      const left = Math.max(shape.left, 0) * scale;
      const top = Math.max(shape.top, 0) * scale;
      canvas.width = Math.round(Math.min(shape.width, shape.frameW) * scale);
      canvas.height = Math.round(Math.min(shape.height, shape.frameH) * scale);
      context.drawImage(video, left, top, canvas.width, canvas.height, 0, 0, canvas.width, canvas.height);
    } else if (picture.naturalWidth) {
      canvas.width = picture.naturalWidth;
      canvas.height = picture.naturalHeight;
      context.drawImage(picture, 0, 0);
    } else return;
    canvas.toBlob(blob => {
      const link = document.createElement('a');
      const now = new Date(Date.now() - new Date().getTimezoneOffset() * 60000);
      link.href = URL.createObjectURL(blob);
      link.download = `Phone ${now.toISOString().slice(0, 19).replace('T', ' ').replaceAll(':', '-')}.png`;
      link.click();
      setTimeout(() => URL.revokeObjectURL(link.href), 10000);
    }, 'image/png');
  });

  // ---- Unlocking ----

  const DELETE = 10;
  const ENTER = 11;
  let unlockKind = 'none';
  let patternArea = null;

  for (const [label, key] of [['1', 1], ['2', 2], ['3', 3], ['4', 4], ['5', 5], ['6', 6], ['7', 7], ['8', 8], ['9', 9], ['⌫', DELETE], ['0', 0], ['OK', ENTER]]) {
    const button = document.createElement('button');
    button.type = 'button';
    button.textContent = label;
    if (key === DELETE) button.setAttribute('aria-label', 'Delete');
    button.addEventListener('click', () => send({ t: 'pin', k: key }));
    $('keypad').append(button);
  }
  for (let i = 0; i < 9; i++) {
    const dot = document.createElementNS('http://www.w3.org/2000/svg', 'circle');
    dot.setAttribute('cx', i % 3 + 0.5);
    dot.setAttribute('cy', Math.floor(i / 3) + 0.5);
    dot.setAttribute('r', 0.07);
    $('pattern').append(dot);
  }

  function showUnlock(message) {
    unlockKind = message.kind;
    patternArea = message.kind === 'pattern' ? message : null;
    $('unlockText').textContent = {
      pin: 'Enter the phone\'s PIN. The keys are pressed on the phone; nothing is saved.',
      pattern: 'Android hides this screen. Draw your pattern over the white dots.',
      password: 'Enter the phone\'s password. It is typed on the phone; nothing is saved.'
    }[message.kind] || 'The phone does not ask for a PIN. Swipe up on its screen, or try again.';
    show($('keypad'), message.kind === 'pin');
    show($('passwordForm'), message.kind === 'password');
    show($('unlock'), !!phone && phone.locked);
    if (message.kind === 'password') $('password').focus();
    update();
  }

  addEventListener('keydown', event => {
    if (unlockKind !== 'pin' || $('unlock').classList.contains('hidden') || event.ctrlKey || event.altKey || event.metaKey) return;
    const key = /^[0-9]$/.test(event.key) ? Number(event.key) : { Backspace: DELETE, Enter: ENTER }[event.key];
    if (key === undefined) return;
    event.preventDefault();
    event.stopImmediatePropagation();
    send({ t: 'pin', k: key });
  }, true);

  $('passwordForm').addEventListener('submit', event => {
    event.preventDefault();
    const text = $('password').value;
    $('password').value = '';
    send({ t: 'text', s: text });
    send({ t: 'key', k: 'Enter', m: 0 });
  });
  $('unlockClose').addEventListener('click', () => {
    patternArea = null;
    unlockKind = 'none';
    show($('unlock'), false);
    show($('pattern'), false);
  });

  // ---- Numbers: delay, frames, data ----

  let lastStats = null;
  let encoder = null;

  async function measure() {
    const peer = connection && connection.peer;
    if (!peer || peer.connectionState !== 'connected') return;
    const report = await peer.getStats();
    if (!connection || connection.peer !== peer) return;
    let input = null;
    let pair = null;
    report.forEach(entry => {
      if (entry.type === 'inbound-rtp' && entry.kind === 'video') input = entry;
      if (entry.type === 'candidate-pair' && entry.nominated && entry.state === 'succeeded') pair = entry;
    });
    if (!input) return;
    const before = lastStats;
    lastStats = input;
    if (!before || before.id !== input.id) return;
    const seconds = (input.timestamp - before.timestamp) / 1000;
    const frames = input.framesDecoded - before.framesDecoded;
    const megabits = (input.bytesReceived - before.bytesReceived) * 8 / seconds / 1e6;

    // From the encoder on the phone to the decoded frame here.
    let delay = pair && pair.currentRoundTripTime !== undefined ? pair.currentRoundTripTime * 500 : NaN;
    if (frames > 0 && input.totalProcessingDelay !== undefined) delay += (input.totalProcessingDelay - before.totalProcessingDelay) / frames * 1000;
    if (encoder && encoder.previous && encoder.now.frames > encoder.previous.frames) {
      encoder.perFrame = (encoder.now.encodeMs - encoder.previous.encodeMs) / (encoder.now.frames - encoder.previous.frames);
    }
    if (encoder && encoder.perFrame) delay += encoder.perFrame;

    const parts = [];
    if (!Number.isNaN(delay)) parts.push(`${Math.round(delay)} ms`);
    parts.push(`${Math.round(frames / seconds)} fps`, `${megabits.toFixed(1)} Mbit/s`);
    $('numbers').textContent = parts.join(' · ');
    $('numbers').title = 'Encoding, network and decoding. The two screens add a little on top. The phone sends few frames while nothing moves.\n'
      + `${input.frameWidth}×${input.frameHeight}${encoder ? `, ${encoder.now.encoder}` : ''}`;
  }
  setInterval(measure, 1000);

  // ---- Files dropped on the picture ----

  let upload = null;
  let toastTimer = 0;

  function toast(text) {
    clearTimeout(toastTimer);
    $('uploadText').textContent = text;
    show($('uploads'), true);
    show($('uploadBar'), !!upload);
    show($('uploadCancel'), !!upload);
    if (!upload) toastTimer = setTimeout(() => show($('uploads'), false), 6000);
  }

  /** All files below a dropped folder, with their path in it. */
  async function filesOf(entry, folder = '') {
    if (entry.isFile) {
      const file = await new Promise((resolve, reject) => entry.file(resolve, reject));
      return [{ file, path: folder + file.name }];
    }
    const reader = entry.createReader();
    const found = [];
    for (;;) {
      const some = await new Promise((resolve, reject) => reader.readEntries(resolve, reject));
      if (some.length === 0) return found;
      for (const child of some) found.push(...await filesOf(child, `${folder}${entry.name}/`));
    }
  }

  function sendFile(item, destination, onProgress) {
    return new Promise((resolve, reject) => {
      const xhr = new XMLHttpRequest();
      upload.xhr = xhr;
      xhr.upload.onprogress = event => onProgress(event.loaded);
      xhr.onload = () => {
        if (xhr.status === 200) return resolve();
        let message = `Error ${xhr.status}`;
        try { message = JSON.parse(xhr.responseText).error || message; } catch (_) { /* No details */ }
        reject(new Error(message));
      };
      xhr.onerror = () => reject(new Error('Connection lost'));
      xhr.onabort = () => reject(new Error('Cancelled'));
      xhr.open('POST', `/api/upload?path=${encodeURIComponent(destination)}&name=${encodeURIComponent(item.path)}`);
      xhr.setRequestHeader('Content-Type', 'application/octet-stream');
      xhr.send(item.file);
    });
  }

  async function uploadAll(entries) {
    if (upload) return;
    upload = { cancelled: false, xhr: null };
    let result;
    try {
      toast('Reading…');
      const info = await request('/api/info');
      if (info.readOnly) throw new Error('This share is read-only. Change it on the phone to send files.');
      const items = [];
      for (const entry of entries) items.push(...await filesOf(entry));
      // When only some folder is shared, there may be no Download in it.
      const root = info.rootPath.replace(/\/$/, '');
      const folder = await request(`/api/ls?path=${encodeURIComponent(`${root}/Download`)}`).then(() => `${root}/Download`, () => info.rootPath);
      const total = items.reduce((sum, item) => sum + item.file.size, 0) || 1;
      let done = 0;
      for (const [index, item] of items.entries()) {
        if (upload.cancelled) throw new Error('Cancelled');
        toast(items.length === 1 ? item.path : `${index + 1} of ${items.length}: ${item.path}`);
        await sendFile(item, folder, loaded => { $('uploadBar').value = (done + loaded) / total; });
        done += item.file.size;
      }
      result = `${items.length} ${items.length === 1 ? 'file' : 'files'} copied to ${folder.split('/').pop()}`;
    } catch (error) {
      result = error.message || 'These files cannot be read';
    }
    upload = null;
    $('uploadBar').value = 0;
    toast(result);
  }

  $('uploadCancel').addEventListener('click', () => {
    if (!upload) return;
    upload.cancelled = true;
    if (upload.xhr) upload.xhr.abort();
  });

  let dragDepth = 0;
  const hasFiles = event => !!event.dataTransfer && [...event.dataTransfer.types].includes('Files');
  addEventListener('dragenter', event => {
    if (!hasFiles(event)) return;
    event.preventDefault();
    dragDepth++;
    show($('dropZone'), true);
  });
  addEventListener('dragover', event => { if (hasFiles(event)) event.preventDefault(); });
  addEventListener('dragleave', event => {
    if (hasFiles(event) && --dragDepth <= 0) {
      dragDepth = 0;
      show($('dropZone'), false);
    }
  });
  addEventListener('drop', event => {
    if (!hasFiles(event)) return;
    event.preventDefault();
    dragDepth = 0;
    show($('dropZone'), false);
    uploadAll([...event.dataTransfer.items].map(item => item.webkitGetAsEntry()).filter(Boolean));
  });

  start();
})();
