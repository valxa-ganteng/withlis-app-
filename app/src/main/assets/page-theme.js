/* Sinkronkan warna system bar dengan tema halaman Withlis di WebView. */
(function () {
  "use strict";
  if (window.__withlisSyncTheme) {
    window.__withlisSyncTheme();
    return;
  }

  function isDarkColor(value) {
    if (!value) return false;
    value = String(value).trim();
    var hex = value.match(/^#([0-9a-f]{6})([0-9a-f]{2})?$/i);
    if (hex) {
      var h = parseInt(hex[1], 16);
      var r = (h >> 16) & 255, g = (h >> 8) & 255, b = h & 255;
      return (0.299 * r + 0.587 * g + 0.114 * b) < 128;
    }
    var match = value.match(/^rgba?\(([^)]+)\)$/i);
    if (!match) return false;
    var parts = match[1].split(",").map(function (part) { return parseFloat(part); });
    if (parts.length < 3 || parts.slice(0, 3).some(function (n) { return isNaN(n); })) return false;
    if (parts.length > 3 && parts[3] === 0) return false; // transparent tidak menentukan tema
    return (0.299 * parts[0] + 0.587 * parts[1] + 0.114 * parts[2]) < 128;
  }

  function sync() {
    var dark = document.documentElement.classList.contains("dark") ||
      document.documentElement.getAttribute("data-theme") === "dark" ||
      (document.body && document.body.getAttribute("data-theme") === "dark");
    try {
      if (window.Store && Store.get().theme === "dark") dark = true;
    } catch (e) {}
    try {
      var meta = document.getElementById("theme-color-meta");
      if (meta && isDarkColor(meta.getAttribute("content"))) dark = true;
    } catch (e) {}
    try {
      if (isDarkColor(getComputedStyle(document.body).backgroundColor) ||
          isDarkColor(getComputedStyle(document.documentElement).backgroundColor)) dark = true;
    } catch (e) {}
    // Halaman video layar penuh dengan kontainer gelap juga memakai bar gelap.
    try {
      var videos = document.querySelectorAll("video");
      var viewportWidth = window.innerWidth || document.documentElement.clientWidth;
      var viewportHeight = window.innerHeight || document.documentElement.clientHeight;
      for (var i = 0; i < videos.length; i++) {
        var rect = videos[i].getBoundingClientRect();
        if (rect.width >= viewportWidth * .7 && rect.height >= viewportHeight * .6 &&
            videos[i].parentElement &&
            isDarkColor(getComputedStyle(videos[i].parentElement).backgroundColor)) {
          dark = true;
          break;
        }
      }
    } catch (e) {}
    try {
      if (window.WithlisNative && WithlisNative.setPageTheme) WithlisNative.setPageTheme(dark);
    } catch (e) {}
  }

  window.__withlisSyncTheme = sync;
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
  window.addEventListener("hashchange", sync);
  window.addEventListener("load", sync);
  document.addEventListener("visibilitychange", function () { if (!document.hidden) sync(); });
})();
