  function maps() {
    return '<main id="maps-screen" class="screen maps-screen">' +
      '<div id="maps-canvas"></div><canvas id="maps-weather" aria-hidden="true"></canvas>' +
      '<header class="maps-topbar"><div class="maps-title-pill"><svg class="maps-brand-icon" viewBox="0 0 48 46"><use href="assets/maps-icons.svg#map-heart"></use></svg><span><strong>Peta Lokasi</strong><small><a class="maps-attribution" href="https://www.openstreetmap.org/copyright" target="_blank" rel="noopener">Gratis · © OpenStreetMap contributors</a></small></span></div>' +
      '<div class="maps-top-actions"><button class="maps-icon-button" data-map-action="refresh" aria-label="Segarkan">↻</button><button class="maps-icon-button" data-map-action="layers" aria-label="Lapisan">☷</button></div></header>' +
      '<div class="maps-floating-controls"><button data-map-action="center" aria-label="Posisi saya">◎</button><button data-map-action="streetview" aria-label="Tampilan jalan"><span class="material-symbols-outlined">streetview</span></button></div>' +
      '<section id="maps-sheet" class="maps-sheet"><button class="maps-sheet-handle" data-map-action="sheet"><span></span><em>Geser panel untuk detail</em></button><div id="maps-panel-body" class="maps-sheet-body"></div></section>' +
      '<div id="maps-modal-root"></div><div id="maps-map-error" class="maps-map-error" hidden>Peta belum bisa dimuat. Periksa koneksi internet lalu buka ulang tab Peta.</div>' +
      bottomNav("maps") + '</main>';
  }