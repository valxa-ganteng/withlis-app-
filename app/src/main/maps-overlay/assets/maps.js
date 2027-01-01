/* Peta Withlis: port fitur lokasi Ell-Ubill (lokasi.dart, lapisan.dart, tempat.dart, ikon.dart). */
(function(){
"use strict";
var KEY="withlis.maps.v1",active=false,root,map,base,users,placesLayer,marker,acc,watch=null,timer=null,frame=0,canvas,ctx,panel,modal,draft=null,picking=false,pickerTimer=null;
var current=null,address="Mencari alamat...",lastGeo=null,weatherCode=0,weather="Lihat cuaca",weatherBusy=false,following=true,expanded=false,suppressSheetClick=false,previewMode=false,profileSubscribed=false,dateFilter=today();
var lastReverseAt=0,lastSpeedNoticeAt=0,lastBatteryNoticeAt=0,lastSleepNoticeKey="";
var nominatimQueue=Promise.resolve(),lastNominatimAt=0;
var device={battery:null,charging:false,online:navigator.onLine,network:navigator.onLine?"Online":"Offline"};
var TYPES=[["bawaan","📍","Bawaan"],["rumah","🏠","Rumah"],["sekolah","🏫","Sekolah"],["kerja","🏢","Tempat Kerja"],["bandara","✈️","Bandara"],["stasiun","🚉","Stasiun"],["super","🛒","Supermarket"],["mini","🏪","Minimarket"],["gym","🏋️","Gym"],["minum","🧋","Minuman"],["kopi","☕","Kopi"],["bar","🍸","Batang"],["resto","🍽️","Restoran"],["pantai","🏖️","Pantai"],["konser","🎤","Konser"],["taman","🌳","Taman"],["museum","🏛️","Museum"],["hiburan","🎡","Taman Hiburan"]];
function today(d){d=d||new Date();return d.getFullYear()+"-"+String(d.getMonth()+1).padStart(2,"0")+"-"+String(d.getDate()).padStart(2,"0");}
function defaults(){return{sharing:false,satellite:false,speed:true,status:true,lat:null,lng:null,places:[],history:[],cepat:100,cepaton:false,dekat:300,dekaton:false,baton:false,tidur:1380,bangun:420,ingatTidur:false,laporTidur:false};}
function load(){try{var s=JSON.parse(localStorage.getItem(KEY)||"null"),d=defaults();if(s&&typeof s==="object")Object.keys(d).forEach(function(k){if(s[k]!==undefined)d[k]=s[k];});if(!Array.isArray(d.places))d.places=[];if(!Array.isArray(d.history))d.history=[];d.places.forEach(function(p){if(p.on===undefined)p.on=p.enabled!==false;delete p.enabled;if(p.radius==null)p.radius=200;});return d;}catch(_){return defaults();}}
var state=load();
function save(){try{localStorage.setItem(KEY,JSON.stringify(state));}catch(_){}}
function esc(v){return String(v==null?"":v).replace(/&/g,"&amp;").replace(/</g,"&lt;").replace(/>/g,"&gt;").replace(/"/g,"&quot;").replace(/'/g,"&#39;");}
function msg(t){if(window.toast)window.toast(t);}
function icon(id){return '<svg class="maps-glyph" viewBox="0 0 24 24"><use href="assets/maps-icons.svg#'+id+'"></use></svg>';}
function profile(){try{return Store.get().profile||{};}catch(_){return{};}}
function avatar(n){var p=profile(),photo=p.photo||"",name=p.name||"Aku";return '<span class="maps-avatar" style="width:'+n+'px;height:'+n+'px">'+(photo?'<img src="'+esc(photo)+'" alt="'+esc(name)+'">':esc(name.slice(0,1).toUpperCase()))+'</span>';}
function type(k){for(var i=0;i<TYPES.length;i++)if(TYPES[i][0]===k)return TYPES[i];return TYPES[0];}
function dist(a,b){if(!a||!b)return Infinity;var r=Math.PI/180,dl=(b.lat-a.lat)*r,dg=(b.lng-a.lng)*r,x=Math.sin(dl/2)**2+Math.cos(a.lat*r)*Math.cos(b.lat*r)*Math.sin(dg/2)**2;return 6371000*2*Math.atan2(Math.sqrt(x),Math.sqrt(1-x));}
function clock(v){var d=new Date(Number(v)||0);return isNaN(d)? "--:--":d.toLocaleTimeString("id-ID",{hour:"2-digit",minute:"2-digit"});}
function dur(m){return m<60?Math.max(0,m)+"min":m<1440?Math.floor(m/60)+"j":Math.floor(m/1440)+"d";}
function nominatimFetch(url){
 var task=nominatimQueue.then(function(){
  var wait=Math.max(0,1200-(Date.now()-lastNominatimAt));
  return new Promise(function(resolve){setTimeout(resolve,wait);}).then(function(){
   lastNominatimAt=Date.now();
   return fetch(url,{headers:{Accept:"application/json"}});
  });
 });
 nominatimQueue=task.then(function(){},function(){});
 return task;
}
function notifyAlert(title,body,tag){
 var shown=false;
 try{if(window.Notify&&Notify.show)shown=Notify.show(title,body,{url:"#/maps",tag:tag||"maps-alert"});}catch(_){}
 if(!shown)msg(body);
}
function mount(){
unmount();root=document.getElementById("maps-screen");if(!root)return;active=true;panel=document.getElementById("maps-panel-body");modal=document.getElementById("maps-modal-root");canvas=document.getElementById("maps-weather");ctx=canvas&&canvas.getContext("2d");
if(!window.L){var er=document.getElementById("maps-map-error");if(er)er.hidden=false;return;}
var hasLastLocation=state.lat!=null&&state.lng!=null;
previewMode=!hasLastLocation;
address=hasLastLocation?"Lokasi terakhir tersimpan — aktifkan GPS untuk pembaruan.":"Pratinjau Padang — aktifkan GPS untuk lokasi perangkat.";
var start=hasLastLocation?[state.lat,state.lng]:[-0.9471,100.4172];
map=L.map("maps-canvas",{zoomControl:false,attributionControl:true,scrollWheelZoom:true}).setView(start,hasLastLocation?16.5:13);
users=L.layerGroup().addTo(map);placesLayer=L.layerGroup().addTo(map);setLayer("default",true);
map.on("dragstart",function(){following=false;});map.on("moveend",function(){if(picking)queuePicker();});
root.querySelectorAll("[data-map-action]").forEach(function(b){b.addEventListener("click",function(e){action(b.dataset.mapAction,b,e);});});
var sheetHandle=root.querySelector(".maps-sheet-handle"),touchStartY=null;
if(sheetHandle){
 sheetHandle.addEventListener("touchstart",function(e){touchStartY=e.touches&&e.touches.length?e.touches[0].clientY:null;},{passive:true});
 sheetHandle.addEventListener("touchend",function(e){
  if(touchStartY==null||!e.changedTouches||!e.changedTouches.length)return;
  var delta=e.changedTouches[0].clientY-touchStartY;touchStartY=null;
  if(Math.abs(delta)<28)return;
  expanded=delta<0;
  var sheet=document.getElementById("maps-sheet");if(sheet)sheet.classList.toggle("is-expanded",expanded);
  suppressSheetClick=true;setTimeout(function(){suppressSheetClick=false;},450);
 },{passive:true});
}
panel.addEventListener("click",function(e){var b=e.target.closest("[data-map-action]");if(b)action(b.dataset.mapAction,b,e);});
panel.addEventListener("change",function(e){if(e.target.id==="maps-history-date"){dateFilter=e.target.value||today();renderHistory();}});
modal.addEventListener("click",function(e){var b=e.target.closest("[data-map-action]");if(b)action(b.dataset.mapAction,b,e);});
modal.addEventListener("input",function(e){if(e.target.id==="maps-place-radius"){var l=document.getElementById("maps-place-radius-label");if(l)l.textContent=e.target.value+" m";}});
renderPanel();drawPlaces();refreshStatus();timer=setInterval(refreshStatus,5000);window.addEventListener("resize",resizeCanvas);resizeCanvas();animateWeather();
if(!profileSubscribed&&window.Store&&typeof Store.subscribe==="function"){
 Store.subscribe(function(){if(!active)return;update();if(current)renderUser();});profileSubscribed=true;
}
if(state.sharing)startWatch();
}
function unmount(){active=false;if(watch!=null&&navigator.geolocation)try{navigator.geolocation.clearWatch(watch);}catch(_){}watch=null;if(timer)clearInterval(timer);timer=null;if(frame)cancelAnimationFrame(frame);frame=0;if(pickerTimer)clearTimeout(pickerTimer);pickerTimer=null;window.removeEventListener("resize",resizeCanvas);if(map)try{map.remove();}catch(_){}map=null;base=null;users=null;placesLayer=null;marker=null;acc=null;root=panel=modal=canvas=ctx=null;picking=false;draft=null;}
function action(a,b,e){if(e)e.preventDefault();if(a==="center")center();else if(a==="refresh"){refreshStatus();if(state.sharing)startWatch(true);else once();}else if(a==="layers")layers();else if(a==="streetview")street();else if(a==="open-google")openGoogle();else if(a==="share-toggle")toggleShare();else if(a==="sheet"){if(suppressSheetClick){suppressSheetClick=false;return;}expanded=!expanded;document.getElementById("maps-sheet").classList.toggle("is-expanded",expanded);}else if(a==="add-place")editPlace(null);else if(a==="edit-place")editPlace(+b.dataset.index);else if(a==="delete-place")deletePlace(+b.dataset.index);else if(a==="go-place")goPlace(+b.dataset.index);else if(a==="history-point")goHistory(+b.dataset.index);else if(a==="layer-default")setLayer("default");else if(a==="toggle-speed"){state.speed=!state.speed;save();renderPanel();}else if(a==="toggle-status"){state.status=!state.status;save();renderPanel();}else if(a==="protection")openProtection();else if(a==="location-permission")openLocationPermission();else if(a==="places-alerts")openPlacesAlerts();else if(a==="speed-alert")openSpeedAlert();else if(a==="near-alert")openNearAlert();else if(a==="sleep-alert")openSleepAlert();else if(a==="battery-alert"){state.baton=!state.baton;save();renderPanel();openProtection();}else if(a==="toggle-place")togglePlace(+b.dataset.index);else if(a==="day-history"){dateFilter=today();var hd=document.getElementById("maps-history-date");if(hd)hd.value=dateFilter;renderHistory();msg("Riwayat hari ini ditampilkan");}else if(a==="daily-report")msg("Laporan harian: Segera hadir");else if(a==="enable-location")toggleShare(true);else if(a==="save-speed-alert"||a==="save-near-alert"||a==="save-sleep-alert")saveProtectionSetting();else if(a==="pick-place")pickPlace();else if(a==="search-place")searchPlace();else if(a==="cancel-picker")closePicker();else if(a==="confirm-picker")confirmPicker();else if(a==="save-place")savePlace();else if(a==="close-modal")closeModal();}
function openProtection(){
 if(!modal)return;
 modal.innerHTML='<div class="maps-modal-backdrop" data-map-action="close-modal"></div><section class="maps-modal-sheet" role="dialog" aria-modal="true" aria-label="Perlindungan Langsung"><header class="maps-modal-head"><div><h2>Perlindungan Langsung</h2><p>Pengaturan perlindungan dari Ell-Ubill</p></div><button class="maps-icon-button" data-map-action="close-modal">×</button></header>'+
 '<button class="maps-protection-menu" data-map-action="location-permission"><span>📍</span><span><strong>Izin lokasi</strong><small>GPS, izin aplikasi, bagikan lokasi</small></span><b>›</b></button>'+
 '<button class="maps-protection-menu" data-map-action="speed-alert"><span>🚗</span><span><strong>Peringatan kecepatan</strong><small>Batas '+Math.round(state.cepat)+' km/h</small></span><b>›</b></button>'+
 '<button class="maps-protection-menu" data-map-action="places-alerts"><span>🏠</span><span><strong>Peringatan Lokasi</strong><small>Tiba atau meninggalkan tempat</small></span><b>›</b></button>'+
 '<button class="maps-protection-menu" data-map-action="near-alert"><span>📏</span><span><strong>Peringatan Sekitar</strong><small>Jarak '+Math.round(state.dekat)+' meter</small></span><b>›</b></button>'+
 '<button class="maps-protection-menu" data-map-action="sleep-alert"><span>😴</span><span><strong>Peringatan Tidur</strong><small>Tidur, bangun, begadang</small></span><b>›</b></button>'+
 '<button class="maps-protection-menu" data-map-action="battery-alert"><span>🔋</span><span><strong>Peringatan Baterai Lemah</strong><small>Di bawah 20% · '+(state.baton?"Aktif":"Atur")+'</small></span><b>'+(state.baton?"✓":"›")+'</b></button></section>';
}
function openLocationPermission(){
 if(!modal)return;
 modal.innerHTML='<div class="maps-modal-backdrop" data-map-action="close-modal"></div><section class="maps-modal-sheet" role="dialog" aria-modal="true" aria-label="Izin lokasi"><header class="maps-modal-head"><div><h2>Izin lokasi</h2><p>GPS, izin aplikasi, bagikan lokasi</p></div><button class="maps-icon-button" data-map-action="close-modal">×</button></header>'+
 '<div class="maps-permission-card"><span class="material-symbols-outlined">gps_fixed</span><span><strong>GPS HP</strong><small>'+(current?"Lokasi berhasil dibaca":"Belum ada koordinat GPS")+'</small></span></div>'+
 '<div class="maps-permission-card"><span class="material-symbols-outlined">verified_user</span><span><strong>Izin aplikasi</strong><small>'+(state.sharing?"Permintaan lokasi sudah diaktifkan":"Tekan Aktifkan untuk meminta izin lokasi")+'</small></span></div>'+
 '<label class="maps-check-row maps-permission-share"><span><strong>Bagikan lokasiku</strong><small>Bisa dimatikan kapan saja</small></span><input id="maps-permission-share" type="checkbox"'+(state.sharing?" checked":"")+'></label>'+
 '<button class="maps-save-button" data-map-action="enable-location">Aktifkan / periksa izin lokasi</button><p class="maps-modal-note">Lokasi dibaca saat fitur berbagi lokasi diaktifkan. Izin Android dapat dimatikan dari Pengaturan perangkat.</p></section>';
 var cb=document.getElementById("maps-permission-share");if(cb)cb.addEventListener("change",function(){toggleShare(cb.checked);});
}
function openPlacesAlerts(){
 if(!modal)return;
 modal.innerHTML='<div class="maps-modal-backdrop" data-map-action="close-modal"></div><section class="maps-modal-sheet" role="dialog" aria-modal="true" aria-label="Peringatan Lokasi"><header class="maps-modal-head"><div><h2>Peringatan Lokasi</h2><p>Tetapkan tempat favorit seperti Rumah, Kantor, atau Sekolah untuk mendapatkan notifikasi saat tiba atau pergi.</p></div><button class="maps-icon-button" data-map-action="close-modal">×</button></header><button class="maps-add-place maps-place-add-wide" data-map-action="add-place">＋ Tambahkan tempat baru</button><div class="maps-places-list">'+placesHtml()+'</div></section>';
}
function openSpeedAlert(){
 if(!modal)return;
 modal.innerHTML='<div class="maps-modal-backdrop" data-map-action="close-modal"></div><section class="maps-modal-sheet" role="dialog" aria-modal="true" aria-label="Peringatan kecepatan"><header class="maps-modal-head"><div><h2>Peringatan kecepatan</h2><p>Batas kecepatan yang ingin kamu pantau.</p></div><button class="maps-icon-button" data-map-action="close-modal">×</button></header><div class="maps-threshold-value"><strong id="maps-speed-threshold-label">'+Math.round(state.cepat)+'</strong><span>km/h</span></div><input id="maps-speed-threshold" class="maps-radius-slider" type="range" min="20" max="200" step="10" value="'+state.cepat+'"><div class="maps-range-minmax"><span>20 km/h</span><span>200 km/h</span></div><label class="maps-check-row"><span><strong>Notifikasi Push</strong><small>Aktif setelah tersambung</small></span><input id="maps-speed-alert-on" type="checkbox"'+(state.cepaton?" checked":"")+'></label><button class="maps-save-button" data-map-action="save-speed-alert">Simpan</button></section>';
 var input=document.getElementById("maps-speed-threshold");if(input)input.addEventListener("input",function(){var l=document.getElementById("maps-speed-threshold-label");if(l)l.textContent=input.value;});
}
function openNearAlert(){
 if(!modal)return;
 modal.innerHTML='<div class="maps-modal-backdrop" data-map-action="close-modal"></div><section class="maps-modal-sheet" role="dialog" aria-modal="true" aria-label="Peringatan Sekitar"><header class="maps-modal-head"><div><h2>Peringatan Sekitar</h2><p>Jarak pemberitahuan saat lokasi pasangan tersambung.</p></div><button class="maps-icon-button" data-map-action="close-modal">×</button></header><div class="maps-threshold-value"><strong id="maps-near-threshold-label">'+Math.round(state.dekat)+'</strong><span>meter</span></div><input id="maps-near-threshold" class="maps-radius-slider" type="range" min="300" max="1000" step="50" value="'+state.dekat+'"><div class="maps-range-minmax"><span>300 m</span><span>1000 m</span></div><label class="maps-check-row"><span><strong>Notifikasi Push</strong><small>Aktif setelah tersambung</small></span><input id="maps-near-alert-on" type="checkbox"'+(state.dekaton?" checked":"")+'></label><p class="maps-modal-note">Peringatan jarak pasangan memerlukan data lokasi pasangan yang tersambung; tab ini tidak menampilkan lokasi pasangan tanpa data tersebut.</p><button class="maps-save-button" data-map-action="save-near-alert">Simpan</button></section>';
 var input=document.getElementById("maps-near-threshold");if(input)input.addEventListener("input",function(){var l=document.getElementById("maps-near-threshold-label");if(l)l.textContent=input.value;});
}
function minuteLabel(v){var m=Number(v)||0;return String(Math.floor(m/60)).padStart(2,"0")+":"+String(m%60).padStart(2,"0");}
function minuteValue(v){var a=String(v||"00:00").split(":");return Math.max(0,Math.min(1439,(Number(a[0])||0)*60+(Number(a[1])||0)));}
function openSleepAlert(){
 if(!modal)return;
 var d=(Number(state.bangun)-Number(state.tidur)+1440)%1440;
 modal.innerHTML='<div class="maps-modal-backdrop" data-map-action="close-modal"></div><section class="maps-modal-sheet" role="dialog" aria-modal="true" aria-label="Laporan tidur"><header class="maps-modal-head"><div><h2>Laporan tidur</h2><p>Atur tujuan tidur dan bangunmu.</p></div><button class="maps-icon-button" data-map-action="close-modal">×</button></header><div class="maps-sleep-target"><div><span>🌙</span><strong>Tujuan tidur saya</strong><input id="maps-sleep-time" type="time" value="'+minuteLabel(state.tidur)+'"><small>Waktu tidur</small></div><div><span>☀️</span><strong>Waktu bangun</strong><input id="maps-wake-time" type="time" value="'+minuteLabel(state.bangun)+'"><small>Waktu bangun</small></div></div><div class="maps-sleep-duration">Durasi: '+Math.floor(d/60)+" jam "+d%60+" menit"+'</div><h3>Target tidur pasangan</h3><div class="maps-upcoming-row">🌙 Waktu tidur <strong>Segera hadir</strong></div><div class="maps-upcoming-row">☀️ Waktu bangun <strong>Segera hadir</strong></div><h3>Beri Tahu Saya</h3><label class="maps-check-row"><span><strong>Waktunya tidur</strong><small>Ingatkan aku</small></span><input id="maps-sleep-reminder" type="checkbox"'+(state.ingatTidur?" checked":"")+'></label><label class="maps-check-row"><span><strong>Laporan tidur</strong><small>Segera hadir setelah tersambung</small></span><input id="maps-sleep-report" type="checkbox"'+(state.laporTidur?" checked":"")+'></label><button class="maps-save-button" data-map-action="save-sleep-alert">Simpan</button></section>';
}
function saveProtectionSetting(){
 var s=document.getElementById("maps-speed-threshold"),so=document.getElementById("maps-speed-alert-on"),n=document.getElementById("maps-near-threshold"),no=document.getElementById("maps-near-alert-on"),sl=document.getElementById("maps-sleep-time"),wk=document.getElementById("maps-wake-time"),sr=document.getElementById("maps-sleep-reminder"),sp=document.getElementById("maps-sleep-report");
 if(s){state.cepat=Number(s.value);state.cepaton=!!(so&&so.checked);}
 if(n){state.dekat=Number(n.value);state.dekaton=!!(no&&no.checked);}
 if(sl){state.tidur=minuteValue(sl.value);state.bangun=minuteValue(wk&&wk.value);state.ingatTidur=!!(sr&&sr.checked);state.laporTidur=!!(sp&&sp.checked);}
 save();closeModal();renderPanel();
}
function togglePlace(i){var p=state.places[i];if(!p)return;p.on=p.on===false;save();if(modal)openPlacesAlerts();renderPanel();renderPlaces();}
function setLayer(mode,silent){
 if(!map)return;
 if(base)map.removeLayer(base);
 state.satellite=false;
 base=L.tileLayer("https://tile.openstreetmap.org/{z}/{x}/{y}.png",{
  maxZoom:19,updateWhenIdle:true,keepBuffer:2,
  attribution:'© <a href="https://www.openstreetmap.org/copyright" target="_blank" rel="noopener">OpenStreetMap contributors</a>'
 });
 base.addTo(map);save();
 var n=document.getElementById("maps-layer-normal");
 if(n)n.setAttribute("aria-pressed","true");
}
function layers(){
 if(!modal)return;
 modal.innerHTML=
 '<div class="maps-modal-backdrop" data-map-action="close-modal"></div>'+
 '<section class="maps-modal-sheet" role="dialog" aria-modal="true" aria-label="Lapisan peta">'+
 '<header class="maps-modal-head"><div><h2>Peta gratis</h2><p>Tanpa API key atau langganan peta.</p></div><button class="maps-icon-button" data-map-action="close-modal">×</button></header>'+
 '<div class="maps-layer-grid maps-layer-grid--free"><div class="maps-layer-choice maps-layer-choice--active" aria-current="true"><span class="maps-layer-preview maps-preview-default"></span><strong>OpenStreetMap</strong><small>Gratis · memerlukan internet</small></div></div>'+
 '<h3>Real-Time</h3>'+
 '<div class="maps-setting-grid"><button class="maps-setting-tile" data-map-action="toggle-speed" aria-pressed="'+String(state.speed)+'">'+icon("map-speed")+'<span>Kecepatan</span><b>'+(state.speed?"Aktif":"Mati")+'</b></button>'+
 '<button class="maps-setting-tile" data-map-action="toggle-status" aria-pressed="'+String(state.status)+'">'+icon("map-device")+'<span>Status</span><b>'+(state.status?"Aktif":"Mati")+'</b></button></div>'+
 '<p class="maps-modal-note">Peta © OpenStreetMap contributors. Layanan tile publik memiliki batas penggunaan; hindari unduhan massal dan gunakan peta secara wajar.</p></section>';
}
function toggleShare(force){var v=force===true?true:!state.sharing;if(v===state.sharing)return;state.sharing=v;save();if(v)startWatch();else stopWatch();renderPanel();update();}
function startWatch(force){if(!active||!state.sharing)return;if(watch!=null&&!force)return;if(watch!=null&&navigator.geolocation){navigator.geolocation.clearWatch(watch);watch=null;}if(!navigator.geolocation||!navigator.geolocation.watchPosition){problem("GPS tidak tersedia di perangkat ini");return;}watch=navigator.geolocation.watchPosition(onPos,onError,{enableHighAccuracy:true,maximumAge:10000,timeout:20000});problem("Meminta izin lokasi...");}
function once(){if(navigator.geolocation&&navigator.geolocation.getCurrentPosition)navigator.geolocation.getCurrentPosition(onPos,onError,{enableHighAccuracy:true,maximumAge:10000,timeout:15000});else problem("Lokasi tidak tersedia di perangkat ini");}
function stopWatch(){if(watch!=null&&navigator.geolocation)try{navigator.geolocation.clearWatch(watch);}catch(_){}watch=null;problem("Lokasi off");}
function onError(e){problem(e&&e.code===1?"Izin lokasi belum diberikan":e&&e.code===2?"GPS mati atau sinyal lokasi belum ditemukan":e&&e.code===3?"GPS belum merespons. Coba segarkan.":"Lokasi belum bisa dibaca");}
function problem(t){var el=document.getElementById("maps-location-problem");if(el)el.textContent=t;}
function onPos(p){
 if(!active||!p||!p.coords)return;
 var c=p.coords,next={lat:+c.latitude,lng:+c.longitude,accuracy:+(c.accuracy||0),speed:c.speed==null?null:+c.speed,time:p.timestamp||Date.now()};
 if(!isFinite(next.lat)||!isFinite(next.lng))return;
 var old=current;
 current=next;previewMode=false;state.lat=next.lat;state.lng=next.lng;save();renderUser();
 if(map&&following)map.setView([next.lat,next.lng],Math.max(map.getZoom(),16.5),{animate:!!old});
 if(!old||dist(old,next)>=5)record(next);
 if(!lastGeo||dist(lastGeo,next)>150){
  if(Date.now()-lastReverseAt>=15000){
   lastGeo={lat:next.lat,lng:next.lng};lastReverseAt=Date.now();
   reverse(next.lat,next.lng);getWeather(next.lat,next.lng);
  }
 }
 if(state.cepaton&&next.speed!=null&&isFinite(next.speed)&&next.speed*3.6>Number(state.cepat||100)&&Date.now()-lastSpeedNoticeAt>180000){
  lastSpeedNoticeAt=Date.now();
  notifyAlert("Peringatan kecepatan","Kecepatan melewati batas "+Math.round(state.cepat)+" km/h.","maps-speed");
 }
 geofence(next);update();
}
window.__withlisLocation=function(lat,lng){if(active&&lat!=null&&lng!=null)onPos({coords:{latitude:+lat,longitude:+lng,accuracy:0,speed:null},timestamp:Date.now()});}
function renderUser(){if(!map||!users||!current)return;var h='<span class="maps-user-marker">'+avatar(40)+'</span>',ic=L.divIcon({className:"maps-user-div-icon",html:h,iconSize:[50,50],iconAnchor:[25,25]});if(!marker)marker=L.marker([current.lat,current.lng],{icon:ic,zIndexOffset:900,title:profile().name||"Aku"}).addTo(users);else marker.setLatLng([current.lat,current.lng]).setIcon(ic);if(acc)users.removeLayer(acc);acc=L.circle([current.lat,current.lng],{radius:current.accuracy>0?Math.min(Math.max(current.accuracy,25),200):60,color:"#8B6CF6",weight:1,fillColor:"#8B6CF6",fillOpacity:.14}).addTo(users);}
function record(p){var rows=state.history,now=+p.time,last=rows[rows.length-1];if(last&&now-(last.end||last.start)<180000&&dist({lat:+last.lat,lng:+last.lng},p)<100)last.end=now;else rows.push({lat:p.lat,lng:p.lng,address:address,start:now,end:now});if(rows.length>200)rows.splice(0,rows.length-200);save();renderHistory();}
function refreshStatus(){
 if(!active)return;
 try{
  if(window.WithlisNative&&WithlisNative.deviceStatus){
   var n=JSON.parse(WithlisNative.deviceStatus()||"{}");
   device.battery=n.battery==null?device.battery:+n.battery;
   device.charging=!!n.charging;device.online=n.online==null?navigator.onLine:!!n.online;
   device.network=n.network||(device.online?(n.wifi?"WiFi":"Cell"):"Offline");
  }else{
   device.online=navigator.onLine;device.network=device.online?"Online":"Offline";
   if(navigator.connection&&navigator.connection.type)device.network=navigator.connection.type==="wifi"?"WiFi":navigator.connection.type==="cellular"?"Cell":device.network;
   if(navigator.getBattery)navigator.getBattery().then(function(b){if(!active)return;device.battery=Math.round(b.level*100);device.charging=!!b.charging;update();checkScheduledAlerts();}).catch(function(){});
  }
 }catch(_){}
 update();checkScheduledAlerts();
}
function checkScheduledAlerts(){
 if(!active)return;
 var now=Date.now();
 if(state.baton&&device.battery!=null&&device.battery<=20&&!device.charging&&now-lastBatteryNoticeAt>21600000){
  lastBatteryNoticeAt=now;notifyAlert("Baterai lemah","Baterai perangkat tersisa "+device.battery+"%.","maps-battery");
 }
 var d=new Date(),minute=d.getHours()*60+d.getMinutes(),sleepKey=today()+"-"+state.tidur;
 if(state.ingatTidur&&minute===Number(state.tidur)&&lastSleepNoticeKey!==sleepKey){
  lastSleepNoticeKey=sleepKey;notifyAlert("Waktunya istirahat","Ini waktu tidur yang kamu atur di Withlis.","maps-sleep");
 }
}
function reverse(lat,lng,forPicker){
 var url="https://nominatim.openstreetmap.org/reverse?format=jsonv2&lat="+encodeURIComponent(lat)+"&lon="+encodeURIComponent(lng)+"&accept-language=id";
 nominatimFetch(url).then(function(r){if(!r.ok)throw Error();return r.json();}).then(function(j){
  var a=j.display_name||"Alamat tidak ditemukan";
  if(forPicker&&draft){draft.address=a;pickerAddress();return;}
  address=a;if(state.history.length)state.history[state.history.length-1].address=a;
  save();update();renderHistory();
 }).catch(function(){
  if(forPicker&&draft){draft.address="Alamat belum bisa dimuat";pickerAddress();}
  else{address="Alamat belum bisa dimuat";update();}
 });
}
function getWeather(lat,lng){if(weatherBusy)return;weatherBusy=true;fetch("https://api.open-meteo.com/v1/forecast?latitude="+lat+"&longitude="+lng+"&current=temperature_2m,weather_code").then(function(r){if(!r.ok)throw Error();return r.json();}).then(function(j){if(!j.current)return;weatherCode=+j.current.weather_code;weather=(weatherCode===0?"Cerah":weatherCode<=3?"Berawan":weatherCode<=48?"Berkabut":weatherCode>=95?"Badai":"Hujan")+" "+Math.round(j.current.temperature_2m)+"°";update();}).catch(function(){}).finally(function(){weatherBusy=false;});}
function inside(p){return current&&typeof p.lat==="number"&&typeof p.lng==="number"&&dist(current,p)<=+(p.radius||100);}
function isInside(){for(var i=0;i<state.places.length;i++)if(inside(state.places[i]))return state.places[i];return null;}
function geofence(p){state.places.forEach(function(x){var now=inside(x),was=x._inside;if(was===undefined){x._inside=now;return;}if(was!==now){x._inside=now;save();if(x.on!==false&&(now?x.tiba!==false:x.pergi!==false)){var text=(now?"Tiba di ":"Meninggalkan ")+(x.name||type(x.icon)[2]);notifyAlert("Peringatan lokasi",text,"maps-place");}}});drawPlaces();renderPlaces();update();}
function update(){if(!active)return;var n=document.getElementById("maps-user-name"),av=document.getElementById("maps-user-avatar");if(n)n.textContent=profile().name||"Aku";if(av)av.innerHTML=avatar(40);var set=function(id,t){var e=document.getElementById(id);if(e)e.textContent=t;};set("maps-address",address);set("maps-address-title",previewMode?(state.lat!=null?"Lokasi terakhir tersimpan":"Lokasi pratinjau Padang"):"Lokasi perangkat");set("maps-weather-label",weather);set("maps-battery-value",device.battery==null?"--%":device.battery+"%");set("maps-network-value",device.online?device.network:"Offline");set("maps-location-problem",state.sharing&&current?"Lokasi aktif":state.sharing?"Mencari GPS...":"Lokasi off");set("maps-share-label",state.sharing?"Lokasi aktif":"Aktifkan lokasi");var sw=document.getElementById("maps-share-toggle");if(sw)sw.setAttribute("aria-checked",String(state.sharing));var b=document.getElementById("maps-battery-icon");if(b)b.classList.toggle("is-charging",device.charging);var ni=document.getElementById("maps-network-icon");if(ni)ni.classList.toggle("is-offline",!device.online);var sp=document.getElementById("maps-speed-box"),sv=document.getElementById("maps-speed-value");if(sp)sp.hidden=!state.speed||!current||current.speed==null;if(sv&&current&&current.speed!=null)sv.textContent=Math.round(current.speed*3.6)+" km/h";var sr=document.getElementById("maps-status-row");if(sr)sr.hidden=!state.status;var stay=document.getElementById("maps-stay"),insideNow=isInside();if(stay)stay.textContent=current?(insideNow?"Di "+insideNow.name:"Di luar tempat tersimpan"):"Menunggu lokasi";}
function renderPanel(){
 if(!panel)return;
 var p=profile(),here=isInside();
 var activeCount=[state.places.some(function(x){return x.on===true;}),state.cepaton===true,state.baton===true,state.dekaton===true].filter(Boolean).length;
 panel.innerHTML=
 '<div class="maps-person-row"><div id="maps-user-avatar">'+avatar(40)+'</div><div class="maps-person-copy"><strong id="maps-user-name">'+esc(p.name||"Aku")+'</strong><button class="maps-weather-pill" data-map-action="refresh"><span class="material-symbols-outlined">wb_sunny</span><span id="maps-weather-label">'+esc(weather)+'</span></button></div><button class="maps-refresh-button" data-map-action="refresh">'+icon("map-refresh")+'</button></div>'+
 '<div id="maps-status-row" class="maps-device-row"'+(state.status?"":" hidden")+'><div class="maps-device-cell"><span id="maps-battery-icon" class="maps-status-icon">'+icon("map-battery")+'</span><span id="maps-battery-value">'+(device.battery==null?"--%":device.battery+"%")+'</span></div><div class="maps-device-cell"><span id="maps-network-icon" class="maps-status-icon">'+icon("map-signal")+'</span><span id="maps-network-value">'+esc(device.network)+'</span></div><div class="maps-device-cell maps-location-state"><span class="material-symbols-outlined">my_location</span><span id="maps-location-problem">'+(state.sharing?(current?"Lokasi aktif":"Mencari GPS..."):"Lokasi off")+'</span></div></div>'+
 '<div class="maps-address-card"><span class="maps-address-icon material-symbols-outlined">location_on</span><button class="maps-address-copy" data-map-action="open-google"><strong id="maps-address-title">'+(previewMode?(state.lat!=null?"Lokasi terakhir tersimpan":"Lokasi pratinjau Padang"):"Lokasi perangkat")+'</strong><span id="maps-address">'+esc(address)+'</span></button><button class="maps-add-quick" data-map-action="add-place">+</button></div>'+
 '<div class="maps-protection-card"><div class="maps-protection-head"><div><strong>Perlindungan aman</strong><span id="maps-stay">'+(current?(here?"Di "+here.name:"Di luar tempat tersimpan"):"Menunggu lokasi")+'</span></div><span class="maps-active-count">'+activeCount+'/4 Aktif</span><button class="maps-protection-more" data-map-action="protection">•••</button></div>'+
 '<div class="maps-protection-actions maps-protection-actions--four"><button data-map-action="places-alerts"><span>📍</span><small>Tempat</small><b>Pengaturan '+state.places.length+'</b></button><button data-map-action="speed-alert"><span>🚗</span><small>Kecepatan</small><b>'+(state.cepaton?Math.round(state.cepat)+" km/h":"Atur")+'</b></button><button data-map-action="protection"><span>🔋</span><small>Baterai</small><b>'+(state.baton?"Memungkinkan":"Atur")+'</b></button><button data-map-action="near-alert"><span>📏</span><small>Terdekat</small><b>'+Math.round(state.dekat)+' m</b></button></div>'+
 '<button class="maps-customize-protection" data-map-action="protection">Kustomisasi Perlindungan &gt;</button><button class="maps-share-action" data-map-action="share-toggle"><span><strong id="maps-share-label">'+(state.sharing?"Lokasi aktif":"Aktifkan lokasi")+'</strong><small>GPS dan riwayat perangkat ini</small></span><span id="maps-share-toggle" class="maps-switch" role="switch" aria-checked="'+state.sharing+'"><i></i></span></button></div>'+
 '<div id="maps-speed-box" class="maps-speed-card"'+(!state.speed||!current||current.speed==null?" hidden":"")+'>'+icon("map-speed")+'<span><small>Kecepatan</small><strong id="maps-speed-value">'+(current&&current.speed!=null?Math.round(current.speed*3.6)+" km/h":"--")+'</strong></span></div>'+
 '<div class="maps-feature-grid"><button data-map-action="streetview"><span>🗺️</span><strong>Tampilan Jalan</strong></button><button data-map-action="day-history"><span>🕘</span><strong>Sejarah sepanjang hari</strong></button><button data-map-action="sleep-alert"><span>😴</span><strong>Laporan tidur</strong></button><button data-map-action="daily-report"><span>📊</span><strong>Laporan harian</strong><small>Segera hadir</small></button></div>'+
 '<div class="maps-section-head"><div><h3>Tempat tersimpan</h3><p>Radius dan pengaturan tiba/pergi</p></div><button class="maps-add-place" data-map-action="add-place">+ Tambah</button></div><div id="maps-places-list">'+placesHtml()+'</div>'+
 '<div class="maps-history-head"><div><h3>Riwayat Lokasi</h3><p>Catatan perjalanan perangkat ini</p></div><input type="date" id="maps-history-date" value="'+dateFilter+'"></div><div id="maps-history-list">'+historyHtml()+'</div><p class="maps-data-note">Data lokasi, tempat, dan riwayat disimpan lokal di perangkat ini.</p>';
 update();
}
function placesHtml(){if(!state.places.length)return '<div class="maps-empty-state"><span>📍</span><strong>Belum ada tempat tersimpan</strong><p>Tambahkan Rumah, Sekolah, atau tempat favorit.</p></div>';return state.places.map(function(p,i){var t=type(p.icon);return '<article class="maps-place-card"><button class="maps-place-main" data-map-action="go-place" data-index="'+i+'"><span class="maps-place-emoji">'+t[1]+'</span><span class="maps-place-copy"><strong>'+esc(p.name||t[2])+'</strong><small>'+esc(p.address||"Alamat belum disimpan")+'</small></span></button><button class="maps-place-bell" data-map-action="toggle-place" data-index="'+i+'" aria-label="Notifikasi tempat">'+(p.on===false?"🔕":"🔔")+'</button><button class="maps-place-edit" data-map-action="edit-place" data-index="'+i+'">'+icon("map-edit")+'</button></article>';}).join("");}
function renderPlaces(){var e=document.getElementById("maps-places-list");if(e)e.innerHTML=placesHtml();drawPlaces();}
function historyHtml(){var rows=state.history.map(function(h,i){var d=new Date(+h.start);return{h:h,i:i,k:today(d),d:d};}).filter(function(x){return !isNaN(x.d)&&x.k===dateFilter;}).reverse();if(!rows.length)return '<div class="maps-history-empty">Belum ada riwayat pada tanggal ini.</div>';return rows.map(function(x){var a=new Date(+x.h.start),b=new Date(+(x.h.end||x.h.start));return '<button class="maps-history-item" data-map-action="history-point" data-index="'+x.i+'"><span class="maps-history-dot"></span><time>'+clock(a)+'</time><span class="maps-history-detail"><strong>'+esc(x.h.address||"Alamat belum disimpan")+'</strong><small>'+clock(a)+'–'+clock(b)+' | '+dur(Math.max(0,Math.floor((b-a)/60000)))+'</small></span></button>';}).join("");}
function renderHistory(){var e=document.getElementById("maps-history-list");if(e)e.innerHTML=historyHtml();}
function drawPlaces(){if(!placesLayer)return;placesLayer.clearLayers();state.places.forEach(function(p){if(typeof p.lat!=="number"||typeof p.lng!=="number")return;var t=type(p.icon),ic=L.divIcon({className:"maps-place-div-icon",html:'<span class="maps-place-marker">'+t[1]+'</span>',iconSize:[34,34],iconAnchor:[17,17]});L.marker([p.lat,p.lng],{icon:ic,title:p.name||t[2]}).bindPopup("<strong>"+esc(p.name||t[2])+"</strong><br>"+esc(p.address||"")).addTo(placesLayer);L.circle([p.lat,p.lng],{radius:+(p.radius||200),color:"#8B6CF6",weight:1,fillColor:"#8B6CF6",fillOpacity:.1}).addTo(placesLayer);});}
function center(){following=true;if(current&&map)map.setView([current.lat,current.lng],16.5,{animate:true});else if(state.sharing)startWatch(true);else toggleShare(true);}
function goPlace(i){var p=state.places[i];if(p&&map){following=false;map.setView([p.lat,p.lng],16.5,{animate:true});}}
function goHistory(i){var p=state.history[i];if(p&&map){following=false;map.setView([+p.lat,+p.lng],16.5,{animate:true});}}
function openGoogle(){if(!current){msg("Lokasi belum ditemukan. Aktifkan GPS dulu.");return;}location.href="https://www.google.com/maps/search/?api=1&query="+current.lat+","+current.lng;}
function street(){if(!current){msg("Lokasi belum ketemu");return;}location.href="https://www.google.com/maps/@?api=1&map_action=pano&viewpoint="+current.lat+","+current.lng;}
function editPlace(i){var old=i==null?null:state.places[i],c=current||(map?{lat:map.getCenter().lat,lng:map.getCenter().lng}:{lat:-6.9175,lng:107.6191});draft=old?{index:i,name:old.name||"",icon:old.icon||"bawaan",address:old.address||"",lat:+old.lat,lng:+old.lng,radius:+(old.radius||200),tiba:old.tiba!==false,pergi:old.pergi!==false,on:old.on!==false,_inside:old._inside}:{index:null,name:"",icon:"bawaan",address:address,lat:c.lat,lng:c.lng,radius:200,tiba:true,pergi:true,on:true};editor();}
function editor(){if(!draft||!modal)return;var opts=TYPES.map(function(t){return '<option value="'+t[0]+'"'+(t[0]===draft.icon?" selected":"")+'>'+t[1]+" "+t[2]+"</option>";}).join("");modal.innerHTML=
'<div class="maps-modal-backdrop" data-map-action="close-modal"></div><section class="maps-modal-sheet" role="dialog" aria-modal="true"><header class="maps-modal-head"><div><h2>'+(draft.index==null?"Menambahkan Tempat":"Edit Tempat")+'</h2><p>Ditambahkan oleh saya</p></div><button class="maps-icon-button" data-map-action="close-modal">×</button></header><div class="maps-place-form-top"><label class="maps-field"><span>Ikon tempat</span><select id="maps-place-icon">'+opts+'</select></label><label class="maps-field"><span>Nama tempat</span><input id="maps-place-name" maxlength="60" value="'+esc(draft.name)+'" placeholder="Nama tempat"></label></div><div class="maps-place-address"><span class="material-symbols-outlined">location_on</span><span id="maps-place-address-text">'+esc(draft.address||"Pilih alamat di peta")+'</span><button data-map-action="pick-place">Pilih di peta</button></div><div class="maps-radius-row"><label>Radius</label><strong id="maps-place-radius-label">'+draft.radius+' m</strong></div><input id="maps-place-radius" class="maps-radius-slider" type="range" min="100" max="1000" step="50" value="'+draft.radius+'"><p class="maps-place-hint">Beritahu saat tempat ini dimasuki atau ditinggalkan.</p><label class="maps-check-row"><span>Tiba</span><input id="maps-place-arrive" type="checkbox"'+(draft.tiba?" checked":"")+'></label><label class="maps-check-row"><span>Pergi</span><input id="maps-place-leave" type="checkbox"'+(draft.pergi?" checked":"")+'></label><label class="maps-check-row"><span>Notifikasi</span><input id="maps-place-notify" type="checkbox"'+(draft.on?" checked":"")+'></label><div class="maps-modal-actions">'+(draft.index==null?"":'<button class="maps-danger-button" data-map-action="delete-place" data-index="'+draft.index+'">Hapus</button>')+'<button class="maps-save-button" data-map-action="save-place">Simpan</button></div></section>';}
function pickPlace(){if(!draft||!map||!modal)return;picking=true;root.classList.add("is-picking-place");modal.innerHTML='<div class="maps-picker-ui"><div class="maps-picker-top"><button data-map-action="cancel-picker">‹</button><input id="maps-place-search" placeholder="Cari tempat atau alamat"><button data-map-action="search-place">⌕</button></div><div class="maps-picker-pin">⌖</div><div class="maps-picker-bottom"><div id="maps-picker-address" class="maps-picker-address">'+esc(draft.address||"Geser peta untuk menandai posisi")+'</div><button data-map-action="confirm-picker">Gunakan titik ini</button></div></div>';map.setView([draft.lat,draft.lng],17,{animate:true});queuePicker();}
function queuePicker(){if(!picking||!map||!draft)return;if(pickerTimer)clearTimeout(pickerTimer);var c=map.getCenter();draft.lat=c.lat;draft.lng=c.lng;var l=document.getElementById("maps-picker-address");if(l)l.textContent="Memuat alamat...";pickerTimer=setTimeout(function(){reverse(draft.lat,draft.lng,true);},1100);}
function pickerAddress(){var e=document.getElementById("maps-picker-address");if(e&&draft)e.textContent=draft.address||"Alamat belum ditemukan";}
function searchPlace(){var e=document.getElementById("maps-place-search"),q=e?e.value.trim():"";if(!q||!map)return;nominatimFetch("https://nominatim.openstreetmap.org/search?format=jsonv2&limit=1&q="+encodeURIComponent(q)+"&accept-language=id").then(function(r){if(!r.ok)throw Error();return r.json();}).then(function(rows){if(!rows||!rows.length){msg("Tempat tidak ditemukan");return;}draft.lat=+rows[0].lat;draft.lng=+rows[0].lon;draft.address=rows[0].display_name||"";map.setView([draft.lat,draft.lng],17,{animate:true});pickerAddress();}).catch(function(){msg("Belum bisa mencari, cek internet");});}
function confirmPicker(){if(!draft||!map)return;var c=map.getCenter();draft.lat=c.lat;draft.lng=c.lng;picking=false;root.classList.remove("is-picking-place");if(!draft.address)draft.address="Alamat belum disimpan";editor();}
function closeModal(){if(modal)modal.innerHTML="";picking=false;if(root)root.classList.remove("is-picking-place");}
function savePlace(){if(!draft)return;var n=document.getElementById("maps-place-name"),ic=document.getElementById("maps-place-icon"),r=document.getElementById("maps-place-radius"),a=document.getElementById("maps-place-arrive"),p=document.getElementById("maps-place-leave"),en=document.getElementById("maps-place-notify");draft.name=n?n.value.trim():"";draft.icon=ic?ic.value:draft.icon;draft.radius=r?+r.value:draft.radius;draft.tiba=!!(a&&a.checked);draft.pergi=!!(p&&p.checked);draft.on=!!(en&&en.checked);if(!draft.name)draft.name=type(draft.icon)[2];if(draft.index==null)state.places.push(draft);else state.places[draft.index]=draft;draft=null;save();closeModal();renderPanel();drawPlaces();msg("Tempat tersimpan");}
function deletePlace(i){if(!state.places[i])return;state.places.splice(i,1);draft=null;save();closeModal();renderPanel();drawPlaces();msg("Tempat dihapus");}
function resizeCanvas(){if(!canvas||!active)return;var r=canvas.getBoundingClientRect(),d=Math.min(devicePixelRatio||1,2);canvas.width=Math.max(1,Math.round(r.width*d));canvas.height=Math.max(1,Math.round(r.height*d));if(ctx)ctx.setTransform(d,0,0,d,0,0);}
function animateWeather(){if(!active||!ctx||!canvas)return;var w=canvas.clientWidth,h=canvas.clientHeight,t=(performance.now()%1800)/1800,area=h*.55;ctx.clearRect(0,0,w,h);if(weatherCode===0){var p=.5+.5*Math.sin(t*Math.PI*2),x=w*.85,y=area*.18,r=90+p*18,g=ctx.createRadialGradient(x,y,0,x,y,r);g.addColorStop(0,"rgba(253,230,138,"+(.32+p*.1)+")");g.addColorStop(1,"rgba(253,230,138,0)");ctx.fillStyle=g;ctx.beginPath();ctx.arc(x,y,r,0,Math.PI*2);ctx.fill();}else if(weatherCode<=48){ctx.fillStyle="rgba(255,255,255,.42)";for(var i=0;i<3;i++){var b=(t+i*.34)%1,xx=-90+b*(w+180),yy=36+i*42;ctx.beginPath();ctx.ellipse(xx,yy,55,17,0,0,Math.PI*2);ctx.fill();}}else{ctx.strokeStyle="rgba(59,130,246,.32)";ctx.lineWidth=1.6;for(var j=0;j<24;j++){var sx=((j*53)%100)/100,sp=1+(j%3)*.25,yn=(t*sp+j*.17)%1,px=sx*w-yn*22,py=yn*area;ctx.beginPath();ctx.moveTo(px,py);ctx.lineTo(px-6,py+16);ctx.stroke();}if(weatherCode>=95&&t>.92){ctx.fillStyle="rgba(255,255,255,.22)";ctx.fillRect(0,0,w,area);}}frame=requestAnimationFrame(animateWeather);}
window.WithlisMaps={mount:mount,unmount:unmount,refresh:function(){if(active)refreshStatus();},source:"Ell-Ubill: lib/lokasi.dart, lib/lapisan.dart, lib/tempat.dart, lib/ikon.dart"};
})();