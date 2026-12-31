/* Sinkronkan warna system bar dan inset dengan halaman Withlis di WebView. */
(function () {
  "use strict";
  if (window.__withlisSyncTheme) {
    if (window.__withlisRefreshTheme) window.__withlisRefreshTheme();
    else window.__withlisSyncTheme();
    return;
  }

  var LIGHT_FALLBACK = "#F7F3FA";
  var DARK_FALLBACK = "#0E0E0D";
  var lastPayload = "";
  var pageInsets = { top: 0, bottom: 0, full: false };

  function clamp(n, min, max) { return Math.max(min, Math.min(max, n)); }

  /* Parser untuk rgb()/rgba() dan hex yang dihasilkan getComputedStyle. */
  function parseColor(value) {
    if (!value) return null;
    value = String(value).trim().toLowerCase();
    var hex = value.match(/^#([0-9a-f]{3,8})$/i);
    if (hex) {
      var h = hex[1];
      if (h.length === 3 || h.length === 4) {
        h = h.charAt(0) + h.charAt(0) + h.charAt(1) + h.charAt(1) +
          h.charAt(2) + h.charAt(2) + (h.length === 4 ? h.charAt(3) + h.charAt(3) : "");
      }
      if (h.length === 6 || h.length === 8) {
        return {
          r: parseInt(h.slice(0, 2), 16), g: parseInt(h.slice(2, 4), 16),
          b: parseInt(h.slice(4, 6), 16),
          a: h.length === 8 ? parseInt(h.slice(6, 8), 16) / 255 : 1
        };
      }
      return null;
    }
    var match = value.match(/^rgba?\(([^)]+)\)$/i);
    if (!match) return null;
    var parts = match[1].split(/[\s,\/]+/).filter(function (p) { return p !== ""; });
    if (parts.length < 3) return null;
    var channels = [parseFloat(parts[0]), parseFloat(parts[1]), parseFloat(parts[2])];
    if (channels.some(function (n) { return isNaN(n); })) return null;
    var alpha = parts.length > 3 ? parseFloat(parts[3]) : 1;
    if (parts.length > 3 && String(parts[3]).indexOf("%") >= 0) alpha /= 100;
    if (isNaN(alpha)) alpha = 1;
    return { r: clamp(channels[0], 0, 255), g: clamp(channels[1], 0, 255),
      b: clamp(channels[2], 0, 255), a: clamp(alpha, 0, 1) };
  }

  function composite(color, fallback) {
    var a = color.a;
    return {
      r: Math.round(color.r * a + fallback.r * (1 - a)),
      g: Math.round(color.g * a + fallback.g * (1 - a)),
      b: Math.round(color.b * a + fallback.b * (1 - a)), a: 1
    };
  }

  function hex(color) {
    function byte(n) { return ("0" + clamp(Math.round(n), 0, 255).toString(16)).slice(-2); }
    return "#" + byte(color.r) + byte(color.g) + byte(color.b);
  }

  function isDark(color) {
    return (0.299 * color.r + 0.587 * color.g + 0.114 * color.b) < 128;
  }

  function backgroundOf(element) {
    if (!element) return null;
    try { return parseColor(getComputedStyle(element).backgroundColor); } catch (e) { return null; }
  }

  function themeIsDark() {
    var dark = document.documentElement.classList.contains("dark") ||
      document.documentElement.getAttribute("data-theme") === "dark" ||
      (document.body && document.body.getAttribute("data-theme") === "dark");
    try { if (window.Store && Store.get().theme === "dark") dark = true; } catch (e) {}
    return dark;
  }

  function fullscreenElement() {
    return document.fullscreenElement || document.webkitFullscreenElement ||
      document.mozFullScreenElement || document.msFullscreenElement || null;
  }

  /* Video/iframe yang mengisi viewport dianggap immersive. Back native akan
     keluar dari mode ini sebelum melanjutkan navigasi biasa. */
  function largeMedia() {
    try {
      var videos = document.querySelectorAll("video, iframe");
      var vw = window.innerWidth || document.documentElement.clientWidth;
      var vh = window.innerHeight || document.documentElement.clientHeight;
      if (vw <= 0 || vh <= 0) return null;
      for (var i = 0; i < videos.length; i++) {
        var rect = videos[i].getBoundingClientRect();
        if (rect.width > 0 && rect.height > 0 &&
            rect.width >= vw * .7 && rect.height >= vh * .6) return videos[i];
      }
    } catch (e) {}
    return null;
  }

  function findColor(elements, fallback) {
    var base = fallback, found = false;
    // Susun dari lapisan paling bawah ke paling atas agar alpha overlay
    // dikomposit dengan warna di belakangnya, bukan dengan fallback sembarang.
    for (var i = elements.length - 1; i >= 0; i--) {
      var color = backgroundOf(elements[i]);
      if (!color || color.a === 0) continue;
      found = true;
      base = color.a < 1 ? composite(color, base) : color;
    }
    return found ? base : null;
  }

  function applyPageInsets() {
    var style = document.getElementById("wl-native-page-insets");
    if (!style) {
      style = document.createElement("style");
      style.id = "wl-native-page-insets";
      (document.head || document.documentElement).appendChild(style);
    }
    var css = "";
    if (pageInsets.full && (pageInsets.top || pageInsets.bottom)) {
      css = "body{padding-top:var(--wl-system-inset-top,0px)!important;" +
        "padding-bottom:var(--wl-system-inset-bottom,0px)!important;}" +
        ".bottom-nav{bottom:calc(16px + var(--wl-system-inset-bottom,0px))!important;}" +
        ".toast{bottom:calc(104px + var(--wl-system-inset-bottom,0px))!important;}";
    }
    if (style.textContent !== css) style.textContent = css;
  }

  window.__withlisSetPageInsets = function (top, bottom, full) {
    top = Math.max(0, Number(top) || 0);
    bottom = Math.max(0, Number(bottom) || 0);
    full = !!full;
    if (pageInsets.top === top && pageInsets.bottom === bottom && pageInsets.full === full) return;
    pageInsets = { top: top, bottom: bottom, full: full };
    var style = document.documentElement.style;
    style.setProperty("--wl-system-inset-top", top + "px");
    style.setProperty("--wl-system-inset-bottom", bottom + "px");
    applyPageInsets();
  };

  /* Warna latar #bg yang benar-benar tergambar (canvas bokeh/hujan/sinar atau
     foto) di titik tepi atas & bawah layar. Dipakai untuk system bar supaya
     menyatu, bukan warna solid --app-bg. */
  function parseRgbString(str) { return parseColor(str); }
  var bgCache = { at: 0, top: null, bottom: null };
  function sampleCanvasEdge(cv, frac) {
    try {
      var w = cv.width, h = cv.height;
      if (!w || !h) return null;
      var c2 = cv.getContext("2d");
      if (!c2) return null;
      var y = Math.max(0, Math.min(h - 1, Math.round((frac === "top" ? 0.02 : 0.98) * h)));
      var data = c2.getImageData(0, y, w, 1).data;
      var r = 0, g = 0, b = 0, n = 0;
      for (var i = 0; i < data.length; i += 4) {
        var a = data[i + 3];
        if (a > 8) { r += data[i]; g += data[i + 1]; b += data[i + 2]; n++; }
      }
      if (!n) return null;
      return { r: r / n, g: g / n, b: b / n, a: 1 };
    } catch (e) { return null; }
  }
  function bgColorAt(where) {
    var now = Date.now();
    if (now - bgCache.at > 250) {
      bgCache = { at: now, top: null, bottom: null };
    }
    var cached = bgCache[where];
    if (cached) return cached;
    var el = document.getElementById("bg");
    var out = null;
    if (el) {
      var cv = el.querySelector("canvas");
      if (cv) out = sampleCanvasEdge(cv, where);
      if (!out) {
        try {
          var cs = getComputedStyle(el);
          var bg = parseRgbString(cs.backgroundColor);
          if (bg && bg.a > 0) out = bg;
        } catch (e) {}
      }
    }
    // foto latar: #bg adalah gambar yang di-blur → rata-rata kutub tidak
    // bisa dibaca langsung; pakai warna bagian atas/bawah via pseudo el
    // cukup ambil warna fallback supaya bar tetap gelap/terang senada.
    bgCache[where] = out;
    return out;
  }

  function sync() {
    var fs = fullscreenElement();
    var media = fs ? null : largeMedia();
    var candidates = [];
    var node = fs;
    // Fullscreen element dan ancestor-nya adalah sumber warna yang paling
    // representatif, termasuk kontainer video berlatar hitam.
    for (var i = 0; node && i < 6; i++) {
      candidates.push(node);
      node = node.parentElement;
    }
    if (media) candidates.push(media.parentElement, media);
    candidates.push(document.body, document.documentElement);
    var app = document.getElementById("app");
    if (app) candidates.push(app);
    var screen = document.querySelector(".screen");
    if (screen) candidates.push(screen);

    var fallback = parseColor(themeIsDark() ? DARK_FALLBACK : LIGHT_FALLBACK);
    var color = findColor(candidates, fallback);
    if (!color) {
      try {
        var meta = document.getElementById("theme-color-meta");
        var metaColor = meta ? parseColor(meta.getAttribute("content")) : null;
        if (metaColor && metaColor.a > 0) color = composite(metaColor, fallback);
      } catch (e) {}
    }
    if (!color) color = fallback;
    var value = hex(color);
    var dark = isDark(color);
    var full = !!fs || !!media;
    var bgT = bgColorAt("top"), bgB = bgColorAt("bottom");
    var payload = value + "|" + dark + "|" + full + "|" + (bgT ? hex(bgT) : "") + "|" + (bgB ? hex(bgB) : "");
    if (payload !== lastPayload) {
      var delivered = false;
      try {
        var topC = bgColorAt("top"), botC = bgColorAt("bottom");
        var topHex = topC ? hex(topC) : value;
        var botHex = botC ? hex(botC) : value;
        if (window.WithlisNative && typeof WithlisNative.setPageBarColor === "function") {
          WithlisNative.setPageBarColor(value, dark, full, topHex, botHex);
          delivered = true;
        } else if (window.WithlisNative && typeof WithlisNative.setPageTheme === "function") {
          // Fallback untuk APK lama selama bridge belum diperbarui.
          WithlisNative.setPageTheme(dark);
          delivered = true;
        }
      } catch (e) {}
      // Jangan cache payload jika bridge belum tersedia; sinkronisasi berikutnya
      // tetap bisa mengirimnya setelah JavascriptInterface siap.
      lastPayload = delivered ? payload : "";
    }
  }

  window.__withlisSyncTheme = sync;
  window.__withlisRefreshTheme = function () { lastPayload = ""; sync(); };
  sync();
  if (!window.__withlisThemeObserver && window.MutationObserver) {
    var timer = null;
    window.__withlisThemeObserver = new MutationObserver(function () {
      clearTimeout(timer);
      timer = setTimeout(sync, 120);
    });
    window.__withlisThemeObserver.observe(document.documentElement, {
      attributes: true,
      attributeFilter: ["class", "style", "data-theme"],
      childList: true,
      subtree: true
    });
  }
  document.addEventListener("fullscreenchange", sync);
  document.addEventListener("webkitfullscreenchange", sync);
  window.addEventListener("resize", sync);
  window.addEventListener("hashchange", sync);
  window.addEventListener("withlis-bg", function () { lastPayload = ""; sync(); });
  window.addEventListener("load", sync);
  document.addEventListener("visibilitychange", function () { if (!document.hidden) sync(); });
})();
