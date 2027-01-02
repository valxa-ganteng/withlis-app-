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
  var bar = null, entryObserver = null;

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
  /* nada pilihan pengguna, diulang terus sampai diangkat / ditutup */
  var NADA = "data:audio/mpeg;base64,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//PkZL0xGhzExmMYbgAAA0gAAAAAbxZ1HQaMBArQWtguZ93to5Q8ypVpLBKzqAI1ImuwsM35alN8MKDSIrhCQuBXadLYnFaU+b+uS3RK5AStBtY8u5hLQWHO+pqkcvBJJG1WAxgIFj0DioLVL5gprYFTO2sVsTnQ64LPmvq5bk4zYVcoIlaQCRE8FNL7KSTRS5BJlBAEZQ8uihOXupq+1C0l0GDMxZqpk76Pr6IqqzKiayzlnicRaUQgIRF3w6JhUXXBURCRGIGBYsDBp8AYSj69eMCcNxptnMQZ1K2cwwzpTEFNRTMuMTAwVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVV";
  var bunyi = null, loopGetar = null;
  function sound(kind) {
    if (!bunyi) { bunyi = new Audio(NADA); bunyi.loop = true; }
    if (bunyi.paused) { var x = bunyi.play(); if (x && x.catch) x.catch(function () {}); }
    if (kind === "incoming" && navigator.vibrate) {
      navigator.vibrate([500, 300, 500]);
      clearInterval(loopGetar); loopGetar = setInterval(function () { navigator.vibrate([500, 300, 500]); }, 2800);
    }
  }
  function soundStop() {
    clearInterval(loopGetar);
    if (navigator.vibrate) navigator.vibrate(0);
    if (bunyi) { bunyi.pause(); bunyi.currentTime = 0; }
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
      if (bar) bar.style.setProperty("--wl-bar-top", callInsets.top + "px");
    }
  }
  function draw() {
    if (!root) return;
    if (!call) { root.style.display = "none"; bar.style.display = "none"; return; }
    root.style.display = call.mini ? "none" : "block";
    bar.style.display = call.mini ? "flex" : "none";
    native("callActive", [!call.mini]);
    var p = profile(), name = p.partner || "Pasangan", photo = p.partnerPhoto || "";
    nameEl.textContent = name;
    bar.querySelector("[data-bar-name]").textContent = name;
    bar.querySelector("[data-bar-time]").textContent = statusText();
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
  function tick() { if (call && call.state === "on") { statusEl.textContent = duration(); bar.querySelector("[data-bar-time]").textContent = duration(); } }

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
    bar = document.createElement("div");
    bar.id = "wl-call-bar";
    bar.style.cssText = "display:none;position:fixed;left:0;right:0;top:0;z-index:2147483000;align-items:center;gap:10px;padding:calc(var(--wl-bar-top, env(safe-area-inset-top, 0px)) + 8px) 14px 8px;background:#00a884;color:#fff;font:14px system-ui,sans-serif";
    bar.innerHTML = '<b data-bar-name></b><span data-bar-time style="flex:1"></span><button type="button" data-call-action="end" style="border:0;border-radius:999px;background:#f15c6d;color:#fff;padding:6px 14px">Akhiri</button>';
    document.body.appendChild(bar);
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
    setCallInsets(callInsets.top, callInsets.bottom);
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
      var t = info.vis && Date.now() - info.at < 45000 ? "● online" : info.at ? "terakhir dilihat " + new Date(info.at).toLocaleString("id-ID", { day: "numeric", month: "short", hour: "2-digit", minute: "2-digit" }) : "offline";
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
    if (call && call.mini && closest(e.target, "#wl-call-bar") && !closest(e.target, "button")) { call.mini = false; draw(); return; }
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
  window.__withlisBack = function () { if (call) { call.mini = true; draw(); } };
  window.__withlisEndCall = function () { if (call) { hangup(); return true; } return false; };
  window.__withlisAnswer = function () { accept(); };
  window.__withlisCallState = function () { return call ? { state: call.state, video: call.video && !call.mini, cam: punyaKamera(call), muted: call.muted, speaker: call.speaker, cameraOn: call.cameraOn } : null; };

  document.addEventListener("visibilitychange", function () { if (!document.hidden) connect(); hadir(!document.hidden); hias(); });
  window.addEventListener("pagehide", function () { if (call) hangup(); });
  init();
  setTimeout(connect, 1500);
  beat = setInterval(function () { raw("phoenix", "heartbeat", {}); connect(); }, 20000);
})();
