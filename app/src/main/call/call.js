/* ==========================================================================
   Withlis native call screen (APK/WebView)
   - Suara dan video dua arah dengan WebRTC antar dua HP.
   - Sinyal memakai Supabase Realtime dan kode pairing yang sama dengan PWA.
   - Tampilan mengikuti withlis-layar-telepon.html: gelap ala WA, tanpa simulasi.
   ========================================================================== */
(function () {
  "use strict";

  var ICE = { iceServers: [{ urls: "stun:stun.l.google.com:19302" }] };
  var ws = null, topic = "", ref = 0, joined = false, beat = null;
  var done = {};                 // panggilan selesai, agar offer lama tidak berdering
  var call = null;               // state panggilan aktif
  var root = null, localVideo = null, remoteVideo = null, remoteAudio = null;
  var nameEl = null, statusEl = null, avatarEl = null, photoEl = null, initialEl = null;
  var controlsEl = null;
  var callInsets = { top: 0, bottom: 0 };
  var resend = null, limit = null, clock = null;
  var ctx = null, loop = null, entryObserver = null;

  var P = {
    phone: "M5 4h4l2 5-2.5 1.5a11 11 0 005 5L15 13l5 2v4a2 2 0 01-2 2A16 16 0 013 6a2 2 0 012-2z",
    video: "M3 7h12v10H3zM15 10l6-3v10l-6-3z",
    mic: "M9 6a3 3 0 016 0v5a3 3 0 01-6 0zM5 11a7 7 0 0014 0M12 18v3",
    micOff: "M9 6a3 3 0 016 0v5a3 3 0 01-6 0zM5 11a7 7 0 0014 0M12 18v3M3 3l18 18",
    speaker: "M4 9h4l5-4v14l-5-4H4zM17 9a4 4 0 010 6M19.5 6.5a8 8 0 010 11",
    flip: "M4 12a8 8 0 0114-5l2 2M20 4v5h-5M20 12a8 8 0 01-14 5l-2-2M4 20v-5h5",
    end: "M5 4h4l2 5-2.5 1.5a11 11 0 005 5L15 13l5 2v4a2 2 0 01-2 2A16 16 0 013 6a2 2 0 012-2z"
  };

  /* Latar doodle senada dengan desain XML, tanpa aset eksternal. */
  var BG = 'background:#0b141a url("data:image/svg+xml,%3Csvg%20xmlns%3D%22http%3A%2F%2Fwww.w3.org%2F2000%2Fsvg%22%20width%3D%22180%22%20height%3D%22180%22%20fill%3D%22none%22%20stroke%3D%22%238696a0%22%20stroke-opacity%3D%22.10%22%20stroke-width%3D%222%22%20stroke-linecap%3D%22round%22%20stroke-linejoin%3D%22round%22%3E%3Cpath%20d%3D%22M30%2030c-6-10-20-2-12%209l12%2011%2012-11c8-11-6-19-12-9z%22%2F%3E%3Cpath%20d%3D%22M108%2014l4%2010%2011%201-9%207%203%2011-9-6-9%206%203-11-9-7%2011-1z%22%2F%3E%3Cpath%20d%3D%22M140%2078h26a9%209%200%200%200-2-18%2013%2013%200%200%200-24%203%208%208%200%200%200%200%2015z%22%2F%3E%3Cpath%20d%3D%22M66%2096V70l22-5v26%22%2F%3E%3Ccircle%20cx%3D%2260%22%20cy%3D%2296%22%20r%3D%226%22%2F%3E%3Ccircle%20cx%3D%2282%22%20cy%3D%2291%22%20r%3D%226%22%2F%3E%3Cpath%20d%3D%22M14%20118l38-14-14%2038-8-16zM30%20126l22-22%22%2F%3E%3Ccircle%20cx%3D%22124%22%20cy%3D%22132%22%20r%3D%229%22%2F%3E%3Cpath%20d%3D%22M124%20114v6M124%20144v6M106%20132h6M136%20132h6%22%2F%3E%3C/svg%3E") repeat;';

  function code() {
    try { return (Store.get().profile || {}).pairingCode || ""; } catch (e) { return ""; }
  }
  function myId() {
    try { return Store.myId(); } catch (e) { return "local"; }
  }
  function profile() {
    try { return Store.get().profile || {}; } catch (e) { return {}; }
  }
  function native(name, args) {
    try {
      var n = window.WithlisNative;
      if (n && typeof n[name] === "function") n[name].apply(n, args || []);
    } catch (e) {}
  }
  function toast(message) {
    if (!message) return;
    try { if (window.toast) window.toast(message); } catch (e) {}
  }
  function icon(name) {
    var path = P[name] || P.phone;
    var rotate = name === "end" ? " transform=\"rotate(135 12 12)\"" : "";
    return '<svg class="ic" viewBox="0 0 24 24" width="26" height="26" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="' + path + '"' + rotate + '/></svg>';
  }
  function btn(action, ic, label, cls) {
    cls = cls || "";
    var active = cls === "on";
    var bg = cls === "red" ? "#f15c6d" : cls === "green" ? "#00a884" : active ? "#fff" : "#ffffff26";
    var fg = active ? "#111" : "#fff";
    return '<button type="button" data-call-action="' + action + '" aria-label="' + label + '" style="border:0;background:none;color:' + fg + ';font:12px system-ui,sans-serif;display:flex;flex-direction:column;align-items:center;width:56px;padding:0">' +
      '<b style="width:54px;height:54px;border-radius:50%;background:' + bg + ';color:' + fg + ';display:grid;place-items:center">' + icon(ic) + '</b>' + (action === "accept" || action === "reject" ? "<span style=\"margin-top:6px\">" + label + "</span>" : "") + '</button>';
  }

  /* ---------- sinyal Phoenix / Supabase Realtime ---------- */
  function raw(t, event, payload) {
    if (!ws || ws.readyState !== 1) return false;
    try {
      ws.send(JSON.stringify({ topic: t, event: event, payload: payload, ref: String(++ref) }));
      return true;
    } catch (e) { return false; }
  }
  function connect() {
    var c = window.Sync && Sync.config();
    if (!c || !c.url || !c.anonKey || !code()) return;
    if (document.hidden && !ws && !call) return;
    var want = "realtime:withlis-call-" + code();
    if (ws && ws.readyState < 2 && topic === want) return;
    if (ws) { ws.onclose = null; try { ws.close(); } catch (e) {} }
    topic = want; joined = false;
    var url = c.url.replace(/^http/, "ws") + "/realtime/v1/websocket?apikey=" + encodeURIComponent(c.anonKey) + "&vsn=1.0.0";
    try { ws = new WebSocket(url); } catch (e) { ws = null; return; }
    ws.onopen = function () { raw(topic, "phx_join", { config: { broadcast: { self: false } } }); };
    ws.onmessage = function (e) {
      var m; try { m = JSON.parse(e.data); } catch (x) { return; }
      if (m.topic !== topic) return;
      if (m.event === "phx_reply" && m.payload && m.payload.status === "ok") {
        joined = true;
        hadir(true);
        if (call && call.state === "calling" && call.offer) ringOffer();
      }
      if (m.event === "broadcast" && m.payload && m.payload.event === "call") receive(m.payload.payload || {});
    };
    ws.onclose = function () { joined = false; };
    ws.onerror = function () { joined = false; };
  }
  function send(msg) {
    msg.from = myId();
    return raw(topic, "broadcast", { type: "broadcast", event: "call", payload: msg });
  }
  function flushOut(c) {
    if (!c || !joined || !c.out.length) return;
    var out = c.out.splice(0);
    out.forEach(function (candidate) {
      send({ t: "ice", id: c.id, c: candidate, to: c.peer || null });
    });
  }

  /* ---------- media WebRTC ---------- */
  function stopStream(stream) {
    if (stream && stream.getTracks) stream.getTracks().forEach(function (track) { try { track.stop(); } catch (e) {} });
  }
  function applyTrackStates(c) {
    if (!c || !c.stream) return;
    c.stream.getAudioTracks().forEach(function (track) { track.enabled = !c.muted; });
    c.stream.getVideoTracks().forEach(function (track) { track.enabled = c.cameraOn; });
  }
  function prepare(c) {
    if (!navigator.mediaDevices || !navigator.mediaDevices.getUserMedia || !window.RTCPeerConnection) {
      return Promise.reject(new Error("unsupported"));
    }
    c.requestedFacing = c.facing || "user";
    var constraints = {
      audio: { echoCancellation: true, noiseSuppression: true, autoGainControl: true },
      video: c.video ? { facingMode: c.requestedFacing, width: { ideal: 1280 }, height: { ideal: 720 } } : false
    };
    return navigator.mediaDevices.getUserMedia(constraints).then(function (stream) {
      if (call !== c) { stopStream(stream); throw new Error("batal"); }
      c.stream = stream;
      c.streamFacing = c.requestedFacing || c.facing || "user";
      applyTrackStates(c);
      c.pc = new RTCPeerConnection(ICE);
      stream.getTracks().forEach(function (track) { c.pc.addTrack(track, stream); });
      if (!c.video && !c.incoming) c.pc.addTransceiver("video", { direction: "sendrecv" });
      c.pc.onicecandidate = function (e) {
        if (!e.candidate || call !== c) return;
        var candidate = e.candidate.toJSON ? e.candidate.toJSON() : e.candidate;
        if (joined && (c.offerSent || c.answerSent)) send({ t: "ice", id: c.id, c: candidate, to: c.peer || null });
        else c.out.push(candidate);
      };
      c.pc.ontrack = function (e) {
        if (call !== c) return;
        if (!c.remoteStream) c.remoteStream = new MediaStream();
        c.remoteStream.addTrack(e.track);
        draw();
      };
      c.pc.onconnectionstatechange = function () {
        if (call !== c) return;
        if (c.pc.connectionState === "connected" && c.state !== "on") {
          c.state = "on"; c.since = Date.now();
          clearInterval(resend); clearTimeout(limit); soundStop();
          clearInterval(clock); clock = setInterval(tick, 1000);
          hd(c); kabarKamera(c);
          draw();
        }
        if (c.pc.connectionState === "failed") hangup("Sambungan gagal. Coba pakai WiFi.");
      };
      updateMedia();
      draw();
      // Jika tombol Balik ditekan saat izin/track belum siap, terapkan sekarang.
      if (call === c && c.video && c.facing !== c.streamFacing) flipCamera(c.facing);
    });
  }
  function flush(c) {
    if (!c.pc || !c.pc.remoteDescription) return;
    c.ice.splice(0).forEach(function (candidate) {
      try { Promise.resolve(c.pc.addIceCandidate(candidate)).catch(function () {}); } catch (e) {}
    });
  }
  function playMedia(element) {
    try {
      var playing = element.play();
      if (playing && playing.catch) playing.catch(function () {});
    } catch (e) {}
  }
  function pasang(el, stream, mirror) {
    if (!el) return;
    if (el.srcObject !== stream) el.srcObject = stream;
    el.muted = true;
    el.style.transform = mirror ? "scaleX(-1)" : "none";
    if (stream) playMedia(el);
  }
  function punyaKamera(c) { return !!(c.cameraOn && c.stream && c.stream.getVideoTracks().length); }
  function tukar(c) { return !!(c.swap && !pip && c.state === "on" && c.remoteCam && punyaKamera(c)); }
  function hd(c) {
    try {
      c.pc.getSenders().forEach(function (x) {
        if (!x.track || x.track.kind !== "video") return;
        var q = x.getParameters();
        if (!q.encodings || !q.encodings.length) return;
        q.encodings[0].maxBitrate = 2500000;
        x.setParameters(q).catch(function () {});
      });
    } catch (e) {}
  }
  function kabarKamera(c) { send({ t: "cam", id: c.id, on: punyaKamera(c), to: c.peer || null }); }
  function nyalakanKamera(c) {
    if (c.membuka) return;
    c.membuka = true;
    navigator.mediaDevices.getUserMedia({ video: { facingMode: c.facing, width: { ideal: 1280 }, height: { ideal: 720 } }, audio: false }).then(function (st) {
      c.membuka = false;
      if (call !== c || !c.stream) { stopStream(st); return; }
      var track = st.getVideoTracks()[0], sender = null;
      c.pc.getTransceivers().forEach(function (t) { if (t.receiver.track.kind === "video") sender = t.sender; });
      if (!sender) { stopStream(st); return; }
      return sender.replaceTrack(track).then(function () {
        if (call !== c) { track.stop(); return; }
        c.stream.addTrack(track); c.streamFacing = c.facing; c.video = true; c.cameraOn = true;
        hd(c); kabarKamera(c); draw();
      });
    }).catch(function () { c.membuka = false; toast("Kamera tidak bisa dinyalakan"); });
  }

  function updateMedia() {
    if (!call) return;
    var c = call;
    var mine = c.video && c.stream && c.stream.getVideoTracks().length ? c.stream : null;
    var theirs = c.video && c.remoteStream ? c.remoteStream : null;
    var swap = tukar(c);
    pasang(localVideo, swap ? theirs : mine, !swap && c.facing === "user");
    pasang(remoteVideo, swap ? mine : theirs, swap && c.facing === "user");
    if (remoteAudio) {
      remoteAudio.srcObject = c.remoteStream || null;
      if (c.remoteStream) playMedia(remoteAudio);
    }
  }
  function hasRemoteVideo(c) {
    try { return !!(c.video && c.remoteCam && c.remoteStream && c.remoteStream.getVideoTracks().length); } catch (e) { return false; }
  }

  /* ---------- panggilan keluar / masuk ---------- */
  function start(video) {
    if (call) return;
    if (!code() || !window.Sync || !Sync.config()) { toast("Sinkron dan kode pairing harus aktif"); return; }
    connect();
    var c = call = {
      id: Math.random().toString(36).slice(2), state: "calling", video: !!video, remoteCam: !!video, ringing: false,
      peer: null, pc: null, stream: null, remoteStream: null, offer: null, answer: null,
      ice: [], out: [], muted: false, speaker: false, cameraOn: !!video, facing: "user", since: 0
    };
    sound("outgoing"); draw();
    prepare(c).then(function () { return c.pc.createOffer(); }).then(function (offer) {
      return c.pc.setLocalDescription(offer).then(function () {
        if (call !== c) return;
        c.offer = offer.sdp;
        ringOffer();
        clearInterval(resend); resend = setInterval(ringOffer, 2000);
        clearTimeout(limit); limit = setTimeout(function () { if (call === c && c.state !== "on") hangup("Tidak diangkat"); }, 45000);
      });
    }).catch(function (e) { fail(c, e); });
  }
  function ringOffer() {
    var c = call;
    if (!c || c.state !== "calling" || !c.offer) return;
    connect();
    if (!joined) return;
    send({ t: "offer", id: c.id, sdp: c.offer, video: c.video });
    c.offerSent = true;
    flushOut(c);
  }
  function accept() {
    var c = call;
    if (!c || c.state !== "incoming") return;
    c.state = "connecting"; soundStop(); draw();
    prepare(c).then(function () {
      return c.pc.setRemoteDescription({ type: "offer", sdp: c.offer });
    }).then(function () {
      flush(c);
      if (c.pc.getTransceivers) c.pc.getTransceivers().forEach(function (t) {
        if (t.receiver && t.receiver.track && t.receiver.track.kind === "video") t.direction = "sendrecv";
      });
      return c.pc.createAnswer();
    }).then(function (answer) {
      return c.pc.setLocalDescription(answer).then(function () {
        if (call !== c) return;
        c.answer = answer.sdp;
        send({ t: "answer", id: c.id, sdp: c.answer, to: c.peer });
        c.answerSent = true;
        flushOut(c);
        clearTimeout(limit);
        limit = setTimeout(function () { if (call === c && c.state !== "on") hangup("Sambungan gagal. Coba pakai WiFi."); }, 20000);
      });
    }).catch(function (e) { fail(c, e); });
  }
  function receive(m) {
    if (!m || m.from === myId() || (m.to && m.to !== myId())) return;
    if (m.t === "hadir") { terimaHadir(m); return; }
    if (m.t === "offer") {
      if (done[m.id]) { send({ t: "end", id: m.id, to: m.from }); return; }
      if (call && call.id === m.id) {
        if (call.state === "incoming") { watchRing(); send({ t: "ringing", id: m.id, to: m.from }); }
        if (call.answer) send({ t: "answer", id: m.id, sdp: call.answer, to: m.from });
        return;
      }
      if (call) { send({ t: "busy", id: m.id, to: m.from }); return; }
      call = {
        id: m.id, state: "incoming", incoming: true, remoteCam: !!m.video, peer: m.from, offer: m.sdp, video: !!m.video,
        pc: null, stream: null, remoteStream: null, answer: null, ice: [], out: [],
        muted: false, speaker: false, cameraOn: !!m.video, facing: "user", since: 0
      };
      sound("incoming"); draw(); watchRing();
      send({ t: "ringing", id: m.id, to: m.from });
      return;
    }
    if (!call || call.id !== m.id) return;
    var c = call;
    if (m.t === "ringing") {
      if (c.state === "calling" && !c.ringing) { c.ringing = true; sound("ringing"); draw(); }
    } else if (m.t === "cam") {
      c.remoteCam = !!m.on; if (m.on) c.video = true; draw();
    } else if (m.t === "ice") {
      if (!m.c) return;
      if (c.pc && c.pc.remoteDescription) {
        try { Promise.resolve(c.pc.addIceCandidate(m.c)).catch(function () {}); } catch (e) {}
      } else c.ice.push(m.c);
    } else if (m.t === "answer" && c.state === "calling") {
      c.state = "connecting"; c.peer = m.from;
      soundStop(); // ringback berhenti saat answer diterima, bukan menunggu connected
      clearInterval(resend); clearTimeout(limit);
      limit = setTimeout(function () { if (call === c && c.state !== "on") hangup("Sambungan gagal. Coba pakai WiFi."); }, 20000);
      c.pc.setRemoteDescription({ type: "answer", sdp: m.sdp }).then(function () { flush(c); }).catch(function (e) { fail(c, e); });
      draw();
    } else if (m.t === "end" || m.t === "busy") {
      if (c.peer && m.from !== c.peer) return;
      finish(m.t === "busy" ? "Lagi di panggilan lain" : "Panggilan selesai");
    }
  }
  function watchRing() {
    clearTimeout(limit);
    limit = setTimeout(function () { if (call && call.state === "incoming") hangup("Panggilan terlewat"); }, 46000);
  }
  function fail(c, e) {
    if (call !== c) return;
    var nm = e && e.name;
    var message = nm === "NotAllowedError" || nm === "SecurityError"
        ? "Izin mikrofon/kamera belum diberikan — cek Pengaturan HP → Izin"
      : nm === "NotFoundError" ? "Kamera atau mikrofon tidak ditemukan"
      : nm === "NotReadableError" ? "Kamera atau mikrofon sedang dipakai aplikasi lain"
      : "Telepon tidak bisa dimulai";
    hangup(message);
  }
  function hangup(message) {
    if (!call) return;
    send({ t: "end", id: call.id, to: call.peer });
    finish(message || "Panggilan selesai");
  }
  function finish(message) {
    var c = call; call = null;
    native("callActive", [false]);
    if (c) done[c.id] = 1;
    clearInterval(resend); clearTimeout(limit); clearInterval(clock);
    soundStop();
    native("setSpeaker", [false]); native("callEnded", []);
    if (c) {
      if (c.pc) { try { c.pc.close(); } catch (e) {} }
      stopStream(c.stream);
    }
    if (remoteAudio) remoteAudio.srcObject = null;
    if (localVideo) localVideo.srcObject = null;
    if (remoteVideo) remoteVideo.srcObject = null;
    if (root) root.style.display = "none";
    toast(message);
  }

  /* ---------- nada dering / ringback sesuai kode XML ---------- */
  function nada(f, t, d, v) {
    if (!ctx) return;
    var o = ctx.createOscillator(), g = ctx.createGain(), s = ctx.currentTime + t;
    o.type = "sine"; o.frequency.value = f;
    g.gain.setValueAtTime(0.0001, s);
    g.gain.exponentialRampToValueAtTime(v, s + .02);
    g.gain.exponentialRampToValueAtTime(0.0001, s + d);
    o.connect(g); g.connect(ctx.destination);
    o.start(s); o.stop(s + d);
  }
  function stopSuara() {
    clearInterval(loop); loop = null;
    if (navigator.vibrate) navigator.vibrate(0);
    if (ctx) {
      try { ctx.close(); } catch (e) {}
      ctx = null;
    }
  }
  function mainkan(kind) {
    stopSuara();
    try {
      ctx = new (window.AudioContext || window.webkitAudioContext)();
      if (ctx.resume) {
        var resumed = ctx.resume();
        if (resumed && resumed.catch) resumed.catch(function () {});
      }
      var run = kind === "incoming" ? function () {
        /* melodi lembut mirip marimba, buatan sendiri */
        [[587,0],[880,.16],[740,.32],[988,.48],[880,.72],[1175,.96],[740,1.28],[880,1.44]].forEach(function (x) {
          nada(x[0], x[1], .55, .22);
          nada(x[0] * 4, x[1], .09, .03);
        });
        if (navigator.vibrate) navigator.vibrate([500, 300, 500]);
      } : kind === "ringing" ? function () {
        nada(425, 0, 1, .09);
      } : function () {
        nada(425, 0, .18, .05);
      };
      run();
      loop = setInterval(run, kind === "incoming" ? 2800 : kind === "ringing" ? 4000 : 1500);
    } catch (e) { ctx = null; }
  }
  function sound(kind) {
    mainkan(kind);
  }
  function soundStop() {
    stopSuara();
  }

  /* ---------- layar gelap ala WA ---------- */
  function duration() {
    if (!call || !call.since) return "00:00";
    var seconds = Math.max(0, Math.floor((Date.now() - call.since) / 1000));
    return ("0" + Math.floor(seconds / 60)).slice(-2) + ":" + ("0" + (seconds % 60)).slice(-2);
  }
  function statusText() {
    if (!call) return "";
    if (call.state === "calling") return call.ringing ? "Berdering…" : "Memanggil…";
    if (call.state === "incoming") return "Panggilan " + (call.video ? "video" : "suara") + " masuk…";
    if (call.state === "connecting") return "Menyambungkan…";
    return duration();
  }
  function setCallInsets(top, bottom) {
    callInsets.top = Math.max(0, Number(top) || 0);
    callInsets.bottom = Math.max(0, Number(bottom) || 0);
    if (root) {
      root.style.setProperty("--wl-inset-top", callInsets.top + "px");
      root.style.setProperty("--wl-inset-bottom", callInsets.bottom + "px");
    }
  }
  function draw() {
    if (!root) return;
    if (!call) { root.style.display = "none"; return; }
    root.style.display = "block";
    native("callActive", [true]);
    var p = profile(), name = p.partner || "Pasangan", photo = p.partnerPhoto || "";
    nameEl.textContent = name;
    statusEl.textContent = statusText();
    if (photo) { photoEl.src = photo; photoEl.style.display = "block"; initialEl.style.display = "none"; }
    else { photoEl.removeAttribute("src"); photoEl.style.display = "none"; initialEl.style.display = "block"; initialEl.textContent = name.charAt(0).toUpperCase() || "P"; }
    var swap = tukar(call);
    var big = swap || (hasRemoteVideo(call) && call.state === "on");
    var small = swap || (punyaKamera(call) && call.state !== "incoming");
    remoteVideo.style.display = big ? "block" : "none";
    avatarEl.style.display = big ? "none" : "grid";
    localVideo.style.display = small ? "block" : "none";
    var buttons = "";
    if (call.state === "incoming") {
      buttons = btn("reject", "end", "Tolak", "red") + btn("accept", "phone", "Angkat", "green");
    } else {
      // Kontrol tetap tersedia sejak Menelepon.../Menyambungkan..., bukan hanya saat on.
      buttons = (call.video ? btn("flip", "flip", "Balik kamera", "") : "") +
        btn("camera", "video", "Kamera", punyaKamera(call) ? "on" : "") +
        btn("speaker", "speaker", "Speaker", call.speaker ? "on" : "") +
        btn("mute", call.muted ? "micOff" : "mic", call.muted ? "Buka bisu" : "Bisukan", call.muted ? "on" : "") +
        btn("end", "end", call.state === "on" ? "Akhiri" : "Tutup", "red");
    }
    controlsEl.innerHTML = '<div style="display:flex;justify-content:space-evenly;align-items:flex-start;width:100%;max-width:420px;padding:16px 8px;border-radius:32px;background:#1f2c34">' + buttons + '</div>';
    updateMedia();
  }
  function tick() { if (call && call.state === "on" && statusEl) statusEl.textContent = duration(); }

  function init() {
    if (root) return;
    root = document.createElement("div");
    root.id = "call-root";
    root.style.cssText = "display:none;position:fixed;top:0;right:0;bottom:0;left:0;z-index:2147483000;color:#fff;font-family:system-ui,sans-serif;overflow:hidden;" + BG;
    setCallInsets(callInsets.top, callInsets.bottom);
    root.innerHTML =
      '<video id="wl-remote-video" autoplay playsinline style="position:absolute;inset:0;width:100%;height:100%;object-fit:cover;background:#000;display:none"></video>' +
      '<div style="position:absolute;inset:0;pointer-events:none;background:linear-gradient(to bottom,rgba(0,0,0,.28),transparent 35%,transparent 65%,rgba(0,0,0,.45))"></div>' +
      '<div style="position:absolute;top:calc(var(--wl-inset-top, env(safe-area-inset-top, 0px)) + 28px);left:20px;right:20px;text-align:center;text-shadow:0 1px 6px #000;z-index:5">' +
        '<small style="opacity:.75;display:block">Withlis</small><div id="wl-call-name" style="font-size:24px;font-weight:500;margin:6px 0"></div><div id="wl-call-status" aria-live="polite" style="opacity:.75;display:block"></div></div>' +
      '<div id="wl-call-avatar" style="position:absolute;left:50%;top:46%;transform:translate(-50%,-50%);width:140px;height:140px;border-radius:50%;background:#2a3942;display:grid;place-items:center;font-size:56px;overflow:hidden;box-shadow:0 0 0 10px rgba(255,255,255,.04)">' +
        '<img id="wl-call-photo" alt="" style="width:100%;height:100%;object-fit:cover;display:none"><span id="wl-call-initial"></span></div>' +
      '<video id="wl-call-local" autoplay playsinline muted style="position:absolute;right:14px;bottom:calc(var(--wl-inset-bottom, env(safe-area-inset-bottom, 0px)) + 118px);width:112px;height:168px;object-fit:cover;border-radius:18px;border:2px solid rgba(255,255,255,.65);background:#2a3942;display:none;z-index:5"></video>' +
      '<div id="wl-call-controls" style="position:absolute;left:10px;right:10px;bottom:calc(var(--wl-inset-bottom, env(safe-area-inset-bottom, 0px)) + 12px);display:flex;justify-content:center;z-index:5"></div>';
    document.body.appendChild(root);
    localVideo = document.getElementById("wl-call-local");
    remoteVideo = document.getElementById("wl-remote-video");
    nameEl = document.getElementById("wl-call-name");
    statusEl = document.getElementById("wl-call-status");
    avatarEl = document.getElementById("wl-call-avatar");
    photoEl = document.getElementById("wl-call-photo");
    initialEl = document.getElementById("wl-call-initial");
    controlsEl = document.getElementById("wl-call-controls");
    remoteAudio = document.createElement("audio");
    remoteAudio.autoplay = true; remoteAudio.style.display = "none";
    document.body.appendChild(remoteAudio);
    document.addEventListener("click", onClick, true);
    if (window.MutationObserver) {
      entryObserver = new MutationObserver(ensureEntryButtons);
      entryObserver.observe(document.body, { childList: true, subtree: true });
    }
    ensureEntryButtons();
  }

  /* ---------- online, terakhir dilihat, dan centang chat ---------- */
  var pip = false, RK = "withlis.hadir";
  var info = { at: 0, vis: false, got: {}, read: {} };
  try { info = JSON.parse(localStorage.getItem(RK)) || info; info.vis = false; } catch (e) {}
  window.__withlisPip = function (p) { pip = !!p; if (call) draw(); };
  function catatanPasangan() {
    var ids = [];
    try {
      Store.get().items.forEach(function (it) { (it.notes || []).forEach(function (n) { if (n.uid && n.uid !== myId()) ids.push(n); }); });
    } catch (e) {}
    return ids.sort(function (a, b) { return a.ts - b.ts; }).slice(-300).map(function (n) { return n.id; });
  }
  function itemTerbuka() {
    var m = /^#\/item\/([^/?]+)/.exec(location.hash);
    try { return m ? Store.getItem(decodeURIComponent(m[1])) : null; } catch (e) { return null; }
  }
  var dibaca = [];
  function hadir(ask) {
    var it = itemTerbuka();
    if (it && !document.hidden && !call) (it.notes || []).forEach(function (n) { if (n.uid !== myId() && dibaca.indexOf(n.id) < 0) dibaca.push(n.id); });
    dibaca = dibaca.slice(-300);
    send({ t: "hadir", vis: !document.hidden, ask: !!ask, got: catatanPasangan(), read: dibaca });
  }
  function terimaHadir(m) {
    info.at = Date.now(); info.vis = !!m.vis;
    (m.got || []).forEach(function (id) { info.got[id] = 1; });
    (m.read || []).forEach(function (id) { info.got[id] = 1; info.read[id] = 1; });
    try { localStorage.setItem(RK, JSON.stringify(info)); } catch (e) {}
    if (m.ask) hadir(false);
    hias();
  }
  function hias() {
    var list = document.getElementById("notes-list"), it = itemTerbuka();
    if (!list) return;
    var head = list.parentNode.querySelector("h2");
    if (head) {
      var el = document.getElementById("wl-online");
      if (!el) { el = document.createElement("div"); el.id = "wl-online"; el.style.cssText = "font:12px system-ui,sans-serif;opacity:.7"; head.appendChild(el); }
      var t = info.vis && Date.now() - info.at < 45000 ? "online" : info.at ? "terakhir dilihat " + new Date(info.at).toLocaleString("id-ID", { day: "numeric", month: "short", hour: "2-digit", minute: "2-digit" }) : "";
      if (el.textContent !== t) el.textContent = t;
    }
    if (!it) return;
    (it.notes || []).forEach(function (n, i) {
      var row = list.children[i];
      if (!row || n.uid !== myId()) return;
      var spans = row.querySelectorAll("span"), time = spans[spans.length - 1];
      if (!time) return;
      var v = row.querySelector("[data-centang]");
      if (!v) { v = document.createElement("b"); v.setAttribute("data-centang", ""); time.parentNode.appendChild(v); time.style.display = "inline"; v.style.cssText = "margin-left:4px;font-size:11px;letter-spacing:-3px;float:right;padding-right:3px"; }
      var mark = info.got[n.id] ? "✓✓" : "✓", color = info.read[n.id] ? "#34b7f1" : "";
      if (v.textContent !== mark) v.textContent = mark;
      if (v.style.color !== color) v.style.color = color;
    });
  }
  function lihatFoto(src) {
    var d = document.createElement("div"), img = document.createElement("img");
    d.style.cssText = "position:fixed;inset:0;z-index:2147483600;background:#000e;display:flex;align-items:center;justify-content:center";
    img.src = src; img.style.cssText = "max-width:100%;max-height:100%";
    d.appendChild(img); d.onclick = function () { d.remove(); };
    document.body.appendChild(d);
  }
  setInterval(function () { hadir(false); hias(); }, 10000);
  window.addEventListener("hashchange", function () { setTimeout(function () { hadir(false); hias(); }, 300); });

  /* Tombol masuk tetap memakai markup PWA lama; video ditambahkan di sampingnya. */
  function entryButton(action, label, ic) {
    var b = document.createElement("button");
    b.type = "button"; b.setAttribute("data-call", action); b.setAttribute("aria-label", label);
    b.className = "btn-ghost w-10 h-10 rounded-full flex items-center justify-center";
    b.innerHTML = icon(ic);
    var svg = b.querySelector("svg"); if (svg) { svg.style.width = "20px"; svg.style.height = "20px"; }
    return b;
  }
  function ensureEntryButtons() {
    hias();
    var voices = document.querySelectorAll('[data-call="voice"]');
    for (var i = 0; i < voices.length; i++) {
      var voice = voices[i], parent = voice.parentNode;
      if (parent && !parent.querySelector('[data-call="video"]')) parent.insertBefore(entryButton("video", "Video call", "video"), voice.nextSibling);
    }
    var edits = document.querySelectorAll('button[data-action="edit-profile"]');
    for (var j = 0; j < edits.length; j++) {
      var edit = edits[j], row = edit.parentNode;
      if (!row || row.querySelector('[data-call="voice"]')) continue;
      row.insertBefore(entryButton("voice", "Telepon suara", "phone"), edit);
      row.insertBefore(entryButton("video", "Video call", "video"), edit);
    }
  }
  function closest(target, selector) {
    while (target && target !== document) {
      if (target.matches && target.matches(selector)) return target;
      target = target.parentNode;
    }
    return null;
  }
  function onClick(e) {
    var trigger = closest(e.target, "[data-call]");
    if (trigger) {
      e.preventDefault(); e.stopImmediatePropagation();
      start(trigger.getAttribute("data-call") === "video");
      return;
    }
    if (call && e.target === localVideo) { call.swap = !call.swap; draw(); return; }
    if (call && closest(e.target, "#wl-call-avatar") && photoEl.getAttribute("src")) { lihatFoto(photoEl.src); return; }
    var b = closest(e.target, "[data-call-action]");
    if (!b || !call) return;
    e.preventDefault(); e.stopImmediatePropagation();
    var action = b.getAttribute("data-call-action"), c = call;
    if (action === "accept") accept();
    else if (action === "reject" || action === "end") hangup();
    else if (action === "mute") {
      c.muted = !c.muted;
      applyTrackStates(c); // jika stream belum ada, state diterapkan di prepare()
      draw();
    } else if (action === "speaker") {
      c.speaker = !c.speaker; native("setSpeaker", [c.speaker]); draw();
    } else if (action === "camera") {
      if (!c.stream) return;
      if (!c.stream.getVideoTracks().length) { if (c.state === "on") nyalakanKamera(c); else toast("Tunggu tersambung dulu"); return; }
      c.cameraOn = !c.cameraOn;
      applyTrackStates(c); kabarKamera(c);
      draw();
    } else if (action === "flip" && c.video) flipCamera();
  }
  function flipCamera(target) {
    var c = call;
    if (!c || !c.video || !navigator.mediaDevices) return;
    var next = target || (c.facing === "user" ? "environment" : "user");
    if (!c.stream) {
      // Antre facing sampai getUserMedia awal selesai; prepare() akan memanggil ulang.
      c.facing = next;
      draw();
      return;
    }
    var previous = c.facing;
    c.facing = next;
    navigator.mediaDevices.getUserMedia({ video: { facingMode: next, width: { ideal: 1280 }, height: { ideal: 720 } }, audio: false }).then(function (stream) {
      if (call !== c) { stopStream(stream); return; }
      var track = stream.getVideoTracks()[0], old = c.stream.getVideoTracks()[0];
      if (!track) { stopStream(stream); return; }
      var sender = null;
      if (c.pc && c.pc.getSenders) c.pc.getSenders().forEach(function (s) { if (s.track && s.track.kind === "video") sender = s; });
      var changed = sender ? sender.replaceTrack(track) : Promise.resolve();
      if (!sender && c.pc) c.pc.addTrack(track, c.stream);
      return Promise.resolve(changed).then(function () {
        if (call !== c) { track.stop(); return; }
        if (old) { c.stream.removeTrack(old); old.stop(); }
        c.stream.addTrack(track);
        c.streamFacing = next;
        applyTrackStates(c); // mempertahankan kamera mati/nyala dan bisu
        draw();
      });
    }).catch(function () {
      if (call === c) { c.facing = previous; draw(); }
      toast("Kamera tidak bisa dibalik");
    });
  }

  /* Native meneruskan inset system bar ke CSS pixel untuk layout panggilan. */
  window.__withlisSetCallInsets = setCallInsets;
  /* Back native dapat memanggil ini untuk menutup panggilan terlebih dahulu. */
  window.__withlisEndCall = function () { if (call) { hangup(); return true; } return false; };
  window.__withlisAnswer = function () { accept(); };
  window.__withlisCallState = function () { return call ? { state: call.state, video: call.video, cam: punyaKamera(call), muted: call.muted, speaker: call.speaker, cameraOn: call.cameraOn } : null; };

  document.addEventListener("visibilitychange", function () { if (!document.hidden) connect(); hadir(!document.hidden); hias(); });
  window.addEventListener("pagehide", function () { if (call) hangup(); });
  init();
  setTimeout(connect, 1500);
  beat = setInterval(function () { raw("phoenix", "heartbeat", {}); connect(); }, 20000);
})();
