package com.withlis.app;

import android.Manifest;
import android.annotation.SuppressLint;
import android.content.ComponentName;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.provider.Settings;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.webkit.JavascriptInterface;
import android.webkit.PermissionRequest;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;

import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;

public class MainActivity extends AppCompatActivity {

    /* Aplikasi web dimuat dari bundel lokal (assets/www) supaya app tetap
       berfungsi penuh walau GitHub Pages belum ter-deploy versi terbaru.
       Fallback ke situs online kalau bundel lokal tidak ada. */
    private static final String LOCAL_URL = "file:///android_asset/www/index.html";
    private static final String REMOTE_URL = "https://valxa-ganteng.github.io/withlis-/index.html";
    private static final int BAR_DARK = 0xFF0B141A;
    private static final int BAR_LIGHT = 0xFFF7F3FA;

    private WebView web;
    private boolean pageReady = false;
    private Updater updater;
    private String pendingShare = null;

    /* Callback OAuth: Custom Tab diarahkan ke withlis://auth?code=... dan
       ditangkap di onNewIntent. Query disimpan sementara lalu diambil JS
       lewat WithlisNative.consumeAuthUrl(). */
    private static final String PREFS = "withlis_prefs";
    private String pendingAuthQuery = null;
    private String pendingAuthError = null;
    private boolean webLoading = true;
    private String pendingHash = null;

    /* Izin kamera + mikrofon untuk WebRTC, hanya untuk origin Withlis. */
    private PermissionRequest pendingCallRequest;
    private final ActivityResultLauncher<String[]> callPerm =
            registerForActivityResult(new ActivityResultContracts.RequestMultiplePermissions(), result -> {
                PermissionRequest request = pendingCallRequest;
                if (request == null) return;
                pendingCallRequest = null;
                String[] resources = request.getResources();
                boolean granted = true;
                for (String resource : resources) {
                    if (!hasCallPermission(resource)) {
                        granted = false;
                        break;
                    }
                }
                if (granted) request.grant(resources);
                else request.deny();
            });

    private CallAudio callAudio;
    private byte[] nativeCallScript;
    private byte[] pageThemeScript;
    private volatile boolean nativeCallActive = false;
    private FrameLayout contentRoot;
    private WindowInsetsCompat lastInsets;
    private boolean systemBarsHidden = false;
    private volatile boolean pageDark = false;
    private volatile int pageBarColor = BAR_LIGHT;
    private volatile boolean pageFullScreen = false;
    private volatile View fullscreenView;
    private volatile WebChromeClient.CustomViewCallback fullscreenCallback;
    private int pageBarColorBeforeFullscreen = BAR_LIGHT;
    private boolean pageDarkBeforeFullscreen = false;
    /* Warna latar halaman di tepi atas / bawah (#bg). System bar memakai
       warna ini supaya menyatu dengan latar, bukan warna solid --app-bg. */
    private volatile int pageBgTop = BAR_LIGHT;
    private volatile int pageBgBottom = BAR_LIGHT;
    private int pageBgTopBeforeFullscreen = BAR_LIGHT;
    private int pageBgBottomBeforeFullscreen = BAR_LIGHT;
    /* Sidik latar halaman terakhir (origin): hanya origin ini yang boleh
       memanggil jembatan WithlisNative. */
    private volatile String trustedOrigin = null;

    private final ActivityResultLauncher<String> notifPerm =
            registerForActivityResult(new ActivityResultContracts.RequestPermission(), granted -> {});

    private final ActivityResultLauncher<String> locationPerm =
            registerForActivityResult(new ActivityResultContracts.RequestPermission(), granted -> {
                if (granted) readLocation();
                else sendLocation(null);
            });

    private final ActivityResultLauncher<String[]> petaPerm =
            registerForActivityResult(new ActivityResultContracts.RequestMultiplePermissions(), result -> {
                askBackgroundLocation();
                LocationService.start(this);
            });

    private void askPeta() {
        petaPerm.launch(new String[]{Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION});
    }

    /* Android mewajibkan izin "Izinkan sepanjang waktu" diminta terpisah. */
    private void askBackgroundLocation() {
        if (Build.VERSION.SDK_INT < 29 || !LocationService.allowed(this)) return;
        if (!getSharedPreferences(LocationService.PREFS, MODE_PRIVATE).getBoolean("on", false)) return;
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_BACKGROUND_LOCATION)
                == PackageManager.PERMISSION_GRANTED) return;
        Toast.makeText(this, "Pilih \"Izinkan sepanjang waktu\" supaya lokasi tetap jalan", Toast.LENGTH_LONG).show();
        requestPermissions(new String[]{Manifest.permission.ACCESS_BACKGROUND_LOCATION}, 77);
    }

    /* Lokasi kasar untuk latar "Ikut Cuaca". Hasil: window.__withlisLocation(lat, lon). */
    @SuppressLint("MissingPermission")
    private void readLocation() {
        try {
            LocationManager lm = (LocationManager) getSystemService(LOCATION_SERVICE);
            Location best = null;
            for (String p : lm.getProviders(true)) {
                Location l = lm.getLastKnownLocation(p);
                if (l != null && (best == null || l.getTime() > best.getTime())) best = l;
            }
            if (best != null && System.currentTimeMillis() - best.getTime() < 30 * 60000) {
                sendLocation(best);
                return;
            }
            final Location old = best;
            if (!lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) {
                sendLocation(old);
                return;
            }
            final Handler h = new Handler(Looper.getMainLooper());
            final LocationListener[] once = new LocationListener[1];
            final Runnable timeout = () -> {
                lm.removeUpdates(once[0]);
                sendLocation(old);
            };
            once[0] = new LocationListener() {
                @Override public void onLocationChanged(Location l) {
                    h.removeCallbacks(timeout);
                    lm.removeUpdates(this);
                    sendLocation(l);
                }
                @Override public void onStatusChanged(String p, int s, Bundle b) {}
                @Override public void onProviderEnabled(String p) {}
                @Override public void onProviderDisabled(String p) {}
            };
            lm.requestLocationUpdates(LocationManager.NETWORK_PROVIDER, 0, 0, once[0], Looper.getMainLooper());
            h.postDelayed(timeout, 12000);
        } catch (Exception e) {
            sendLocation(null);
        }
    }

    private void sendLocation(Location l) {
        if (web == null) return;
        String args = l == null ? "null,null" : l.getLatitude() + "," + l.getLongitude();
        runOnUiThread(() -> {
            if (web != null) web.evaluateJavascript(
                    "window.__withlisLocation&&window.__withlisLocation(" + args + ")", null);
        });
    }

    @SuppressLint("SetJavaScriptEnabled")
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        disableBarContrast();

        contentRoot = new FrameLayout(this);
        web = new WebView(this);
        web.setLayoutParams(new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        contentRoot.addView(web);
        setContentView(contentRoot);
        ViewCompat.setOnApplyWindowInsetsListener(contentRoot, (v, insets) -> {
            lastInsets = insets;
            applyContentInsets();
            return WindowInsetsCompat.CONSUMED;
        });
        ViewCompat.requestApplyInsets(contentRoot);
        applySystemBars();

        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        // Hasil update web disimpan di getFilesDir() dan dimuat lewat file://, jadi akses file
        // harus aktif. Navigasi tetap dibatasi ke halaman Withlis (isTrustedUrl).
        s.setAllowFileAccess(true);
        s.setAllowContentAccess(false);
        s.setLoadWithOverviewMode(true);
        s.setUseWideViewPort(true);
        s.setSupportZoom(false);
        s.setJavaScriptCanOpenWindowsAutomatically(true);
        // gulir tetap terasa normal di layar panjang (patungan/detail)
        web.setOverScrollMode(View.OVER_SCROLL_IF_CONTENT_SCROLLS);
        web.setVerticalScrollBarEnabled(false);
        web.setHorizontalScrollBarEnabled(false);
        // halaman dimuat dari file:// → API https tetap boleh
        // halaman file:// tetap boleh memanggil API https; http:// ditolak
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE);
        s.setCacheMode(WebSettings.LOAD_DEFAULT);

        updater = new Updater(this, web);
        callAudio = new CallAudio(this);
        web.addJavascriptInterface(new Bridge(), "WithlisNative");
        web.getSettings().setGeolocationEnabled(true);

        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onShowCustomView(View view, WebChromeClient.CustomViewCallback callback) {
                runOnUiThread(() -> showFullscreen(view, callback));
            }

            @Override
            public void onShowCustomView(View view, int requestedOrientation,
                    WebChromeClient.CustomViewCallback callback) {
                onShowCustomView(view, callback);
            }

            @Override
            public void onHideCustomView() {
                runOnUiThread(MainActivity.this::hideFullscreen);
            }

            @Override
            public void onGeolocationPermissionsShowPrompt(String origin, android.webkit.GeolocationPermissions.Callback callback) {
                String o = origin != null && origin.startsWith("file:") ? "file://" : origin;
                callback.invoke(origin, isTrustedOrigin(o) && LocationService.allowed(MainActivity.this), false);
            }

            @Override
            public void onPermissionRequest(PermissionRequest request) {
                runOnUiThread(() -> {
                    String origin = String.valueOf(request.getOrigin());
                    boolean ours = isTrustedOrigin(origin);
                    List<String> resources = new ArrayList<>();
                    for (String resource : request.getResources()) {
                        if (PermissionRequest.RESOURCE_AUDIO_CAPTURE.equals(resource)
                                || PermissionRequest.RESOURCE_VIDEO_CAPTURE.equals(resource)) {
                            resources.add(resource);
                        }
                    }
                    if (!ours || resources.isEmpty() || resources.size() != request.getResources().length
                            || pendingCallRequest != null) {
                        request.deny();
                        return;
                    }

                    List<String> needed = new ArrayList<>();
                    if (resources.contains(PermissionRequest.RESOURCE_AUDIO_CAPTURE)
                            && !hasCallPermission(PermissionRequest.RESOURCE_AUDIO_CAPTURE)) {
                        needed.add(Manifest.permission.RECORD_AUDIO);
                    }
                    if (resources.contains(PermissionRequest.RESOURCE_VIDEO_CAPTURE)
                            && !hasCallPermission(PermissionRequest.RESOURCE_VIDEO_CAPTURE)) {
                        needed.add(Manifest.permission.CAMERA);
                    }
                    if (needed.isEmpty()) {
                        request.grant(resources.toArray(new String[0]));
                    } else {
                        pendingCallRequest = request;
                        callPerm.launch(needed.toArray(new String[0]));
                    }
                });
            }
        });
        web.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                String url = request.getUrl() == null ? "" : request.getUrl().toString();
                if (isTrustedUrl(url)) return false;
                // link keluar (Maps, TikTok, dll) → buka di browser/aplikasi lain,
                // tidak pernah dimuat di WebView (skema selain http/https ditolak)
                openExternal(url);
                return true;
            }

            @Override
            public void onPageStarted(WebView v, String url, android.graphics.Bitmap favicon) {
                try { currentOrigin = originKey(Uri.parse(url)); } catch (Exception e) { currentOrigin = null; }
                super.onPageStarted(v, url, favicon);
                // halaman lain (link keluar yang sempat dimuat) tidak pernah
                // boleh memakai jembatan native; halaman Withlis set lagi saat load.
                if (!isTrustedUrl(url)) {
                    trustedOrigin = null;
                    pageReady = false;
                }
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                super.onPageFinished(view, url);
                trustedOrigin = isTrustedUrl(url) ? originKey(Uri.parse(url)) : null;
                pageReady = trustedOrigin != null;
                webLoading = false;
                if (pendingShare != null) {
                    String p = pendingShare;
                    pendingShare = null;
                    sendShare(p);
                }
                deliverShareIntent(getIntent());
                if (pendingAuthQuery != null || pendingAuthError != null) deliverAuth();
                deliverHash();
                injectPageTheme();
                applyContentInsets();
            }

            @Override
            public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
                String url = request.getUrl().toString();
                if (!isCallScriptUrl(url)) return super.shouldInterceptRequest(view, request);
                try {
                    if (nativeCallScript == null) nativeCallScript = readNativeCallScript();
                    return new WebResourceResponse("application/javascript", "UTF-8",
                            new ByteArrayInputStream(nativeCallScript));
                } catch (Exception e) {
                    // Jika aset tidak tersedia, biarkan WebView memakai bundel web asli.
                    return super.shouldInterceptRequest(view, request);
                }
            }
        });

        if (savedInstanceState != null) {
            web.restoreState(savedInstanceState);
        } else {
            String base = hasLocalBundle() ? LOCAL_URL : REMOTE_URL;
            String updated = updater.webUrl();
            web.loadUrl((updated != null ? updated : base) + "?native=1");
        }

        if (Build.VERSION.SDK_INT >= 33) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                    != PackageManager.PERMISSION_GRANTED) {
                notifPerm.launch(Manifest.permission.POST_NOTIFICATIONS);
            }
        }

        deliverShareIntent(getIntent());
        handleHashIntent(getIntent());
    }

    private void disableBarContrast() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            Window window = getWindow();
            window.setStatusBarContrastEnforced(false);
            window.setNavigationBarContrastEnforced(false);
        }
    }

    private boolean useDarkBars() {
        return nativeCallActive || pageDark;
    }

    private boolean isDarkColor(int color) {
        return (0.299 * Color.red(color) + 0.587 * Color.green(color)
                + 0.114 * Color.blue(color)) < 128;
    }

    private void applySystemBars() {
        if (contentRoot == null) return;
        boolean call = nativeCallActive;
        // Warna aktual dikirim dari halaman. Jangan lagi mengurungnya menjadi
        // hanya dark/light karena itu yang menyebabkan strip hitam terpisah.
        int color = call ? BAR_DARK : (pageBarColor | 0xFF000000);
        boolean dark = useDarkBars();
        contentRoot.setBackgroundColor(color);
        if (web != null) web.setBackgroundColor(color);

        Window window = getWindow();
        // Bar atas / bawah memakai warna rata-rata latar (#bg) supaya menyatu
        // dengan latar halaman, bukan warna solid --app-bg yang terlihat putih.
        int topColor = barTopColor();
        int bottomColor = barBottomColor();
        window.setStatusBarColor(Color.TRANSPARENT);
        window.setNavigationBarColor(Color.TRANSPARENT);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.setNavigationBarDividerColor(Color.TRANSPARENT);
        }
        WindowInsetsControllerCompat controller =
                WindowCompat.getInsetsController(window, window.getDecorView());
        if (controller != null) {
            // ikon mengikuti warna bar yang benar-benar dipakai (warna latar)
            boolean lightStatusIcons = call || dark;
            boolean lightNavIcons = call || dark;
            controller.setAppearanceLightStatusBars(!lightStatusIcons);
            controller.setAppearanceLightNavigationBars(!lightNavIcons);
            boolean immersive = nativeCallActive || pageFullScreen;
            if (immersive && !systemBarsHidden) {
                controller.setSystemBarsBehavior(
                        WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
                controller.hide(WindowInsetsCompat.Type.systemBars());
                systemBarsHidden = true;
            } else if (!immersive && systemBarsHidden) {
                controller.show(WindowInsetsCompat.Type.systemBars());
                systemBarsHidden = false;
                ViewCompat.requestApplyInsets(contentRoot);
            }
        }
        applyContentInsets();
    }

    private void applyContentInsets() {
        if (contentRoot == null) return;
        WindowInsetsCompat insets = lastInsets;
        if (insets == null) insets = ViewCompat.getRootWindowInsets(contentRoot);
        int top = 0, bottom = 0;
        if (insets != null) {
            if (systemBarsHidden) {
                // Pada immersive mode gunakan cutout saja; inset system bar lama
                // jangan sampai membuat padding palsu setelah bar disembunyikan.
                var cutout = insets.getInsets(WindowInsetsCompat.Type.displayCutout());
                top = cutout.top;
                bottom = cutout.bottom;
            } else {
                var bars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
                top = bars.top;
                bottom = bars.bottom;
            }
        }
        // Halaman selalu sampai di belakang bar; jaraknya diatur CSS dari inset.
        // Saat keyboard muncul, konten diangkat setinggi keyboard.
        int keyboard = insets == null ? 0 : insets.getInsets(WindowInsetsCompat.Type.ime()).bottom;
        contentRoot.setPadding(0, 0, 0, keyboard);
        if (keyboard > 0) bottom = 0;
        if (fullscreenView != null) fullscreenView.setPadding(0, top, 0, bottom);
        if (web != null) {
            float density = getResources().getDisplayMetrics().density;
            int cssTop = density > 0 ? Math.round(top / density) : top;
            int cssBottom = density > 0 ? Math.round(bottom / density) : bottom;
            if (nativeCallActive) {
                web.evaluateJavascript("window.__withlisSetCallInsets&&window.__withlisSetCallInsets("
                        + cssTop + "," + cssBottom + ")", null);
            } else {
                web.evaluateJavascript("window.__withlisSetPageInsets&&window.__withlisSetPageInsets("
                        + cssTop + "," + cssBottom + ",true)", null);
            }
        }
    }

    private void showFullscreen(View view, WebChromeClient.CustomViewCallback callback) {
        if (contentRoot == null || view == null) {
            if (callback != null) callback.onCustomViewHidden();
            return;
        }
        if (fullscreenView != null) {
            if (callback != null) callback.onCustomViewHidden();
            return;
        }
        pageBarColorBeforeFullscreen = pageBarColor;
        pageDarkBeforeFullscreen = pageDark;
        pageBgTopBeforeFullscreen = pageBgTop;
        pageBgBottomBeforeFullscreen = pageBgBottom;
        fullscreenView = view;
        fullscreenCallback = callback;
        pageFullScreen = true;
        if (view.getBackground() instanceof ColorDrawable) {
            int bg = ((ColorDrawable) view.getBackground()).getColor();
            pageBarColor = bg;
            pageBgTop = bg;
            pageBgBottom = bg;
            pageDark = isDarkColor(bg);
        }
        contentRoot.addView(view, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        applySystemBars();
    }

    private void hideFullscreen() {
        if (fullscreenView == null && fullscreenCallback == null) return;
        View view = fullscreenView;
        WebChromeClient.CustomViewCallback callback = fullscreenCallback;
        fullscreenView = null;
        fullscreenCallback = null;
        pageFullScreen = false;
        pageBarColor = pageBarColorBeforeFullscreen;
        pageDark = pageDarkBeforeFullscreen;
        pageBgTop = pageBgTopBeforeFullscreen;
        pageBgBottom = pageBgBottomBeforeFullscreen;
        if (view != null && contentRoot != null) contentRoot.removeView(view);
        if (callback != null) {
            try { callback.onCustomViewHidden(); } catch (Exception ignored) {}
        }
        injectPageTheme();
        applySystemBars();
    }

    private void injectPageTheme() {
        if (web == null) return;
        try {
            if (pageThemeScript == null) pageThemeScript = readAsset("page-theme.js");
            web.evaluateJavascript(new String(pageThemeScript, StandardCharsets.UTF_8), null);
        } catch (Exception ignored) {}
    }

    /* ---------- origin yang diizinkan ---------- */
    private static final String WEB_BASE = "https://valxa-ganteng.github.io/withlis-/";
    private static final String ASSET_BASE = "file:///android_asset/www/";

    private String updatedRoot() {
        return Uri.fromFile(getFilesDir()).toString() + "/web-";
    }

    /* Origin (scheme+authority) untuk pengecekan, atau null kalau tidak dikenal. */
    private String originOf(Uri u) {
        if (u == null) return null;
        String sc = u.getScheme() == null ? "" : u.getScheme().toLowerCase();
        if ("file".equals(sc)) {
            String p = u.getPath();
            if (p == null) return null;
            if (p.startsWith("/android_asset/www/")) return ASSET_BASE;
            if (p.startsWith(updatedRoot().substring("file://".length()))) return updatedRoot();
            return null;
        }
        String host = u.getHost();
        if (host == null) return null;
        String port = u.getPort() > 0 ? ":" + u.getPort() : "";
        return sc + "://" + host.toLowerCase() + port;
    }

    /* Origin lengkap (dengan path untuk file, supaya folder web-123 terisolasi). */
    private String originKey(Uri u) {
        String o = originOf(u);
        if (o == null) return null;
        if (o.equals(ASSET_BASE)) return ASSET_BASE;
        if (o.equals(updatedRoot())) {
            String p = u.getPath();
            if (p == null) return null;
            String rest = p.substring("/web-".length());
            int i = rest.indexOf('/');
            return i > 0 ? updatedRoot() + rest.substring(0, i) + "/" : null;
        }
        return o;
    }

    private boolean isTrustedUrl(String url) {
        if (url == null) return false;
        if (url.startsWith(ASSET_BASE)) return true;
        if (url.startsWith(updatedRoot())) {
            try { return originKey(Uri.parse(url)) != null; } catch (Exception e) { return false; }
        }
        return url.startsWith(WEB_BASE);
    }

    /* Origin yang boleh memakai kamera/mikrofon lewat WebRTC. Hanya halaman
       Withlis sendiri — halaman file:// lain (ikon/aset asing) ditolak. */
    private boolean isTrustedOrigin(String origin) {
        if (origin == null) return false;
        // WebView mengirim origin "file://" untuk halaman yang dimuat dari file;
        // pastikan halaman aktifnya memang milik Withlis, bukan file acak.
        if (origin.equals("file://") || origin.equals("file:///")) return calledFromPage();
        if (origin.startsWith(ASSET_BASE) || origin.startsWith(updatedRoot())) return true;
        return origin.equals("https://valxa-ganteng.github.io");
    }

    /* Link eksternal: hanya web (http/https), buka di app lain. */
    private void openExternal(String url) {
        try {
            Uri u = Uri.parse(url);
            String sc = u.getScheme() == null ? "" : u.getScheme().toLowerCase();
            if (!sc.equals("https") && !sc.equals("http")) return; // mis. intent:, javascript: -> tolak
            Intent ext = new Intent(Intent.ACTION_VIEW, u);
            ext.addCategory(Intent.CATEGORY_BROWSABLE);
            startActivity(ext);
        } catch (Exception ignored) {}
    }

    /* true hanya kalau pemanggil JS berasal dari halaman Withlis yang sedang aktif. */
    private volatile String currentOrigin;

    private boolean calledFromPage() {
        String t = trustedOrigin;
        if (t == null || web == null) return false;
        String cur = currentOrigin;
        if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) {
            try { cur = originKey(Uri.parse(web.getUrl())); } catch (Exception ignored) {}
        }
        return cur != null && cur.equals(t);
    }

    private int barTopColor() {
        return nativeCallActive ? BAR_DARK : (pageBgTop | 0xFF000000);
    }

    private int barBottomColor() {
        return nativeCallActive ? BAR_DARK : (pageBgBottom | 0xFF000000);
    }

    private boolean hasCallPermission(String resource) {
        String permission = PermissionRequest.RESOURCE_VIDEO_CAPTURE.equals(resource)
                ? Manifest.permission.CAMERA : Manifest.permission.RECORD_AUDIO;
        return ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED;
    }

    private boolean isCallScriptUrl(String url) {
        if (url == null || !url.contains("/assets/call.js")) return false;
        String updatedRoot = Uri.fromFile(getFilesDir()).toString() + "/web-";
        return url.startsWith("file:///android_asset/www/")
                || url.startsWith(updatedRoot)
                || url.startsWith("https://valxa-ganteng.github.io/withlis-/");
    }

    private byte[] readNativeCallScript() throws IOException {
        return readAsset("call.js");
    }

    private byte[] readAsset(String name) throws IOException {
        try (InputStream in = getAssets().open(name);
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[8192];
            int count;
            while ((count = in.read(buffer)) != -1) out.write(buffer, 0, count);
            return out.toByteArray();
        }
    }

    /* Cek update tiap app dibuka / kembali ke depan. */
    @Override
    protected void onResume() {
        super.onResume();
        LocationService.start(this);
        applySystemBars();
        if (updater != null) updater.check();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        if (handleAuthIntent(intent)) return;
        deliverShareIntent(intent);
        handleHashIntent(intent);
    }

    /* Notifikasi diketuk → buka layar tertentu (mis. #/home, #/patungan). */
    private void handleHashIntent(Intent intent) {
        if (intent == null) return;
        String h = intent.getStringExtra("withlis_hash");
        if (h == null || h.isEmpty()) return;
        intent.removeExtra("withlis_hash");
        pendingHash = h;
        deliverHash();
    }

    private void deliverHash() {
        if (pendingHash == null || web == null || !pageReady) return;
        String h = pendingHash;
        pendingHash = null;
        runOnUiThread(() -> {
            if (web == null) return;
            web.evaluateJavascript("try{location.hash=" + jsString(h) + ";}catch(e){}", null);
        });
    }

    /* withlis://auth?code=... (sukses) atau ?error=... (ditolak Google). */
    private boolean handleAuthIntent(Intent intent) {
        if (intent == null || intent.getData() == null) return false;
        Uri u = intent.getData();
        if (!"withlis".equals(u.getScheme()) || !"auth".equals(u.getHost())) return false;
        String q = u.getEncodedQuery();
        if (q == null) q = "";
        if (q.contains("code=")) {
            pendingAuthQuery = "?" + q;
            pendingAuthError = null;
        } else {
            pendingAuthQuery = null;
            String e = u.getQueryParameter("error_description");
            if (e == null) e = u.getQueryParameter("error");
            pendingAuthError = (e == null || e.isEmpty()) ? "Login dibatalkan" : e;
        }
        intent.setData(null);
        deliverAuth();
        return true;
    }

    /* Kirim hasil OAuth ke JS: re-init auth.js lalu segarkan layar. */
    private void deliverAuth() {
        if (web == null) return;
        if (!pageReady) return; // akan dikirim ulang saat onPageFinished (lihat onCreate)
        runOnUiThread(() -> {
            if (web == null) return;
            String js = "(function(){try{" +
                    "if(window.Auth&&Auth.init){Auth.init().then(function(){if(window.render){window.render();}});}" +
                    "}catch(e){}})();";
            web.evaluateJavascript(js, null);
        });
    }

    /* Buka halaman Google untuk OAuth. Utamakan Custom Tab lewat ACTION_VIEW +
       CATEGORY_BROWSABLE (Chrome otomatis buka Custom Tab); kalau tidak ada
       browser, jatuh ke ACTION_VIEW biasa. Callback withlis://auth ditangkap
       oleh intent-filter di manifest. */
    private void openAuthTab(final String url) {
        runOnUiThread(() -> {
            try {
                Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
                i.addCategory(Intent.CATEGORY_BROWSABLE);
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(i);
            } catch (Exception e) {
                try {
                    startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
                } catch (Exception ignored) {
                    nativeToast("Tidak bisa membuka Google");
                }
            }
        });
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        if (web != null) web.saveState(outState);
    }

    @Override
    protected void onDestroy() {
        if (pendingCallRequest != null) {
            pendingCallRequest.deny();
            pendingCallRequest = null;
        }
        if (callAudio != null) callAudio.release();
        if (fullscreenCallback != null) {
            try { fullscreenCallback.onCustomViewHidden(); } catch (Exception ignored) {}
        }
        if (fullscreenView != null && contentRoot != null) contentRoot.removeView(fullscreenView);
        fullscreenView = null;
        fullscreenCallback = null;
        pageFullScreen = false;
        super.onDestroy();
    }

    @Override
    public void onBackPressed() {
        if (fullscreenView != null) {
            hideFullscreen();
            return;
        }
        if (nativeCallActive && web != null) {
            web.evaluateJavascript("window.__withlisEndCall&&window.__withlisEndCall()", null);
            return;
        }
        if (pageFullScreen && web != null) {
            web.evaluateJavascript("(function(){try{var e=document.fullscreenElement||" +
                    "document.webkitFullscreenElement;if(e&&e.exitFullscreen)e.exitFullscreen();" +
                    "else if(e&&e.webkitExitFullscreen)e.webkitExitFullscreen();}catch(e){}})();", null);
            // Large-media immersive tidak selalu memiliki Fullscreen API;
            // back tetap harus keluar dari mode tersebut, bukan terjebak.
            pageFullScreen = false;
            applySystemBars();
            return;
        }
        if (web != null && web.canGoBack()) {
            web.goBack();
        } else {
            super.onBackPressed();
        }
    }

    /* Ambil teks link dari ACTION_SEND lalu kirim ke JS:
       panggil window.WithlisOnShare(text) dan simpan ke localStorage. */
    private void deliverShareIntent(Intent intent) {
        if (intent == null) return;
        String action = intent.getAction();
        if (!Intent.ACTION_SEND.equals(action)) return;

        String text = intent.getStringExtra(Intent.EXTRA_TEXT);
        if (text == null) text = intent.getStringExtra(Intent.EXTRA_SUBJECT);
        if (text == null) return;

        // sudah diproses → jangan kirim dua kali saat onPageFinished berikutnya
        intent.setAction(null);
        intent.removeExtra(Intent.EXTRA_TEXT);

        if (web == null) return;
        if (!pageReady) {
            // halaman belum siap → tahan, kirim saat onPageFinished
            pendingShare = text;
            return;
        }
        sendShare(text);
    }

    private void sendShare(final String payload) {
        if (web == null || payload == null) return;
        String js = "(function(){if(window.WithlisOnShare){try{window.WithlisOnShare(" + jsString(payload) + ");}catch(e){}}})();";
        web.evaluateJavascript(js, null);
    }

    /* True kalau bundel web ikut打进 APK (assets/www). */
    private boolean hasLocalBundle() {
        try (java.io.InputStream in = getAssets().open("www/index.html")) {
            return in != null;
        } catch (Exception e) {
            return false;
        }
    }

    /* Dipanggil dari JS setelah link share berhasil disimpan (toast native). */
    private void nativeToast(final String msg) {
        runOnUiThread(() -> {
            try { Toast.makeText(this, msg, Toast.LENGTH_SHORT).show(); } catch (Exception ignored) {}
        });
    }

    /* Nyalakan service pemantau notifikasi (kalau kode pairing sudah ada). */
    private void startWatch() {
        try {
            SharedPreferences sp = getSharedPreferences(NotifyService.PREFS, MODE_PRIVATE);
            String code = sp.getString("code", "");
            if (code == null || code.isEmpty() || !sp.getBoolean("bg", true)) return;
            Intent i = new Intent(this, NotifyService.class);
            if (Build.VERSION.SDK_INT >= 26) startForegroundService(i);
            else startService(i);
        } catch (Exception ignored) {}
    }

    private void openAppSettings() {
        try {
            startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:" + getPackageName())));
        } catch (Exception ignored) {}
    }

    private static String jsString(String s) {
        if (s == null) return "\"\"";
        StringBuilder b = new StringBuilder("\"");
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"': b.append("\\\""); break;
                case '\\': b.append("\\\\"); break;
                case '\n': b.append("\\n"); break;
                case '\r': b.append("\\r"); break;
                case '\t': b.append("\\t"); break;
                default:
                    if (c < 0x20) b.append(String.format("\\u%04x", (int) c));
                    else b.append(c);
            }
        }
        return b.append('"').toString();
    }

    /* Jembatan JS ↔ native. Method dipanggil dari web lewat window.WithlisNative.* */
    public class Bridge {

        @JavascriptInterface
        public void petaPermission() {
            runOnUiThread(() -> {
                if (calledFromPage()) askPeta();
            });
        }

        /* Kunci MapTiler dari secret build (kosong kalau tidak diset). */
        @JavascriptInterface
        public String mapKey() {
            if (!calledFromPage()) return "";
            try (java.io.InputStream in = getAssets().open("kunci-peta.txt")) {
                byte[] b = new byte[200];
                int n = in.read(b);
                return n > 0 ? new String(b, 0, n, "UTF-8").trim() : "";
            } catch (Exception e) {
                return "";
            }
        }

        @JavascriptInterface
        public String deviceStatus() {
            org.json.JSONObject o = new org.json.JSONObject();
            DeviceStatus.put(MainActivity.this, o);
            return o.toString();
        }

        @JavascriptInterface
        public boolean petaAllowed() {
            return LocationService.allowed(MainActivity.this);
        }

        /* on, kode pairing, id anggota, kunci AES (base64), jeda kirim (menit) */
        @JavascriptInterface
        public void bgLocation(boolean on, String code, String id, String key, int menit) {
            runOnUiThread(() -> {
                if (!calledFromPage()) return;
                getSharedPreferences(LocationService.PREFS, MODE_PRIVATE).edit()
                        .putBoolean("on", on).putString("code", code).putString("id", id)
                        .putString("key", key).putInt("menit", menit).apply();
                if (on && !LocationService.allowed(MainActivity.this)) {
                    askPeta();
                    return;
                }
                LocationService.start(MainActivity.this);
                if (on) askBackgroundLocation();
            });
        }

        @JavascriptInterface
        public void bgWishlist(boolean on) {
            runOnUiThread(() -> {
                if (!calledFromPage()) return;
                getSharedPreferences(NotifyService.PREFS, MODE_PRIVATE).edit().putBoolean("bg", on).apply();
                if (on) startWatch();
                else stopService(new Intent(MainActivity.this, NotifyService.class));
            });
        }

        @JavascriptInterface
        public void webReady() {
            updater.webReady();
        }

        @JavascriptInterface
        public void setSpeaker(final boolean on) {
            runOnUiThread(() -> { if (callAudio != null) callAudio.setSpeaker(on); });
        }

        @JavascriptInterface
        public void callEnded() {
            nativeCallActive = false;
            runOnUiThread(() -> {
                if (callAudio != null) callAudio.endCall();
                applySystemBars();
            });
        }

        @JavascriptInterface
        public void callActive(final boolean active) {
            nativeCallActive = active;
            runOnUiThread(() -> {
                if (active && callAudio != null) callAudio.beginCall();
                applySystemBars();
            });
        }

        @JavascriptInterface
        public void setPageTheme(final boolean dark) {
            if (!calledFromPage()) return;
            // Kompatibilitas dengan halaman lama yang hanya mengirim tema.
            pageDark = dark;
            pageBarColor = dark ? BAR_DARK : BAR_LIGHT;
            if (!nativeCallActive && fullscreenView == null) {
                runOnUiThread(MainActivity.this::applySystemBars);
            }
        }

        @JavascriptInterface
        public void setPageBarColor(final String color, final boolean dark, final boolean fullScreen) {
            setPageBarColor(color, dark, fullScreen, null, null);
        }

        @JavascriptInterface
        public void setPageBarColor(final String color, final boolean dark, final boolean fullScreen,
                final String bgTopColor, final String bgBottomColor) {
            if (!calledFromPage()) return;
            // Custom view native adalah sumber warna saat video benar-benar
            // full-screen; jangan tertimpa sinkronisasi halaman di belakangnya.
            if (fullscreenView != null && !fullScreen) return;
            int parsed;
            try {
                parsed = Color.parseColor(color);
            } catch (Exception e) {
                parsed = dark ? BAR_DARK : BAR_LIGHT;
            }
            pageBarColor = parsed | 0xFF000000;
            pageDark = dark;
            int top = parsed, bottom = parsed;
            try { if (bgTopColor != null) top = Color.parseColor(bgTopColor); } catch (Exception ignored) {}
            try { if (bgBottomColor != null) bottom = Color.parseColor(bgBottomColor); } catch (Exception ignored) {}
            pageBgTop = top | 0xFF000000;
            pageBgBottom = bottom | 0xFF000000;
            pageFullScreen = fullScreen || fullscreenView != null;
            if (!nativeCallActive) runOnUiThread(MainActivity.this::applySystemBars);
        }

        /* Ikuti redirect link pendek (vm.tiktok.com, instagram.com/share/...).
           Hasil dikirim balik ke JS: window.__withlisResolve(finalUrl). */
        @JavascriptInterface
        public void resolveUrl(final String url, final String cbId) {
            if (!calledFromPage() || url == null || !(url.startsWith("https://") || url.startsWith("http://"))) return;
            new Thread(() -> {
                String finalUrl = url;
                try {
                    HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
                    conn.setInstanceFollowRedirects(true);
                    conn.setConnectTimeout(8000);
                    conn.setReadTimeout(8000);
                    conn.setRequestProperty("User-Agent",
                            "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120 Mobile Safari/537.36");
                    conn.connect();
                    finalUrl = conn.getURL().toString();
                    try (BufferedReader r = new BufferedReader(new InputStreamReader(conn.getInputStream()))) {
                        while (r.readLine() != null) { /* drain */ }
                    } catch (Exception ignored) {}
                    conn.disconnect();
                } catch (Exception ignored) {}

                final String out = finalUrl;
                runOnUiThread(() -> {
                    if (web == null) return;
                    String js = "(function(){try{if(window.__withlisResolve)window.__withlisResolve(" +
                            jsString(out) + ");}catch(e){}})();";
                    web.evaluateJavascript(js, null);
                });
            }).start();
        }

        /* Terima payload ringkasan wishlist untuk home screen widget (disimpan). */
        @JavascriptInterface
        public void updateWidget(final String json) {
            runOnUiThread(() -> {
                try {
                    getSharedPreferences("withlis_widget", MODE_PRIVATE)
                            .edit().putString("payload", json).apply();
                } catch (Exception ignored) {}
            });
        }

        /* Widget meminta aksi "add" / "home" → arahkan hash di web. */
        @JavascriptInterface
        public void onWidgetAction(String action) {
            runOnUiThread(() -> {
                if (web == null) return;
                String hash = "add".equals(action) ? "#/tambah" : "#/home";
                web.evaluateJavascript("location.hash=" + jsString(hash) + ";", null);
            });
        }

        /* Toast native (dipakai setelah share link tersimpan). */
        @JavascriptInterface
        public void toast(String msg) {
            if (msg != null && !msg.isEmpty()) nativeToast(msg);
        }

        /* Konfirmasi share selesai → balik ke home (toast sudah dari JS). */
        @JavascriptInterface
        public void shareDone(String title) {
            runOnUiThread(() -> {
                if (web != null) web.evaluateJavascript("try{location.hash='#/home';}catch(e){}", null);
            });
        }

        /* Buka link di browser luar (dipakai tombol "Buka di Google Maps"). */
        @JavascriptInterface
        public void openExternal(final String url) {
            if (!calledFromPage()) return;
            runOnUiThread(() -> {
                try {
                    String sc = Uri.parse(url).getScheme();
                    if (url == null) return;
                    if (sc == null || !(sc.toLowerCase().startsWith("https") || sc.toLowerCase().startsWith("http")
                            || sc.startsWith("mailto") || sc.startsWith("tel"))) return;
                    startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
                } catch (Exception ignored) {}
            });
        }

        /* ---------- notifikasi native (pengganti Web Notification di WebView) ---------- */

        /* "granted" / "denied" — dipakai notify.js untuk status izin. */
        @JavascriptInterface
        public String notifPermission() {
            try {
                if (Build.VERSION.SDK_INT >= 33) {
                    boolean ok = ContextCompat.checkSelfPermission(MainActivity.this,
                            Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED;
                    if (!ok) return "denied";
                }
                return NotifyService.canNotify(MainActivity.this) ? "granted" : "denied";
            } catch (Exception e) { return "denied"; }
        }

        @JavascriptInterface
        public void requestNotifPermission() {
            runOnUiThread(() -> {
                try {
                    if (Build.VERSION.SDK_INT >= 33) notifPerm.launch(Manifest.permission.POST_NOTIFICATIONS);
                } catch (Exception ignored) {}
            });
        }

        @JavascriptInterface
        public void requestLocation() {
            runOnUiThread(() -> {
                if (ContextCompat.checkSelfPermission(MainActivity.this,
                        Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED) {
                    readLocation();
                } else {
                    locationPerm.launch(Manifest.permission.ACCESS_COARSE_LOCATION);
                }
            });
        }

        /* Status semua izin wajib, dibaca layar izin di web. */
        @JavascriptInterface
        public String permStatus() {
            org.json.JSONObject o = new org.json.JSONObject();
            try {
                o.put("camera", granted(Manifest.permission.CAMERA));
                o.put("mic", granted(Manifest.permission.RECORD_AUDIO));
                o.put("notif", androidx.core.app.NotificationManagerCompat.from(MainActivity.this).areNotificationsEnabled());
                o.put("location", granted(Manifest.permission.ACCESS_FINE_LOCATION));
                o.put("background", Build.VERSION.SDK_INT < 29 || granted(Manifest.permission.ACCESS_BACKGROUND_LOCATION));
                o.put("battery", batteryExempt());
                o.put("popup", notifMelayang());
            } catch (org.json.JSONException ignored) { }
            return o.toString();
        }

        /* Id anggota HP ini, supaya service bisa membedakan pasangan. */
        @JavascriptInterface
        public void identitas(final String id, final String ids) {
            if (!calledFromPage()) return;
            getSharedPreferences(NotifyService.PREFS, MODE_PRIVATE).edit()
                    .putString("id", id).putString("ids", ids).apply();
        }

        /* Melayang + layar kunci. Saklar khusus MIUI tidak bisa dibaca Android,
           jadi minimal pengaturannya harus sudah pernah dibuka. */
        private boolean notifMelayang() {
            if (Build.VERSION.SDK_INT < 26) return true;
            NotifyService.ensureChannels(MainActivity.this);
            android.app.NotificationManager nm = (android.app.NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            android.app.NotificationChannel ch = nm == null ? null : nm.getNotificationChannel(NotifyService.CH_UPDATES);
            return ch != null && ch.getImportance() >= android.app.NotificationManager.IMPORTANCE_HIGH
                    && ch.getLockscreenVisibility() != android.app.Notification.VISIBILITY_SECRET
                    && getSharedPreferences(NotifyService.PREFS, MODE_PRIVATE).getBoolean("popup_dibuka", false);
        }

        private void bukaPengaturanNotif() {
            if (Build.VERSION.SDK_INT < 26) { openAppSettings(); return; }
            NotifyService.ensureChannels(MainActivity.this);
            getSharedPreferences(NotifyService.PREFS, MODE_PRIVATE).edit().putBoolean("popup_dibuka", true).apply();
            try {
                startActivity(new Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
                        .putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName())
                        .putExtra(Settings.EXTRA_CHANNEL_ID, NotifyService.CH_UPDATES));
            } catch (Exception e) { openAppSettings(); }
        }

        private boolean granted(String permission) {
            return ContextCompat.checkSelfPermission(MainActivity.this, permission) == PackageManager.PERMISSION_GRANTED;
        }

        @JavascriptInterface
        public void askPerm(String name) {
            runOnUiThread(() -> {
                if (!calledFromPage()) return;
                switch (name) {
                    case "camera": requestPermissions(new String[]{Manifest.permission.CAMERA}, 78); break;
                    case "mic": requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, 78); break;
                    case "notif":
                        if (Build.VERSION.SDK_INT >= 33) requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 78);
                        else openAppSettings();
                        break;
                    case "location": askPeta(); break;
                    case "background":
                        if (Build.VERSION.SDK_INT >= 29) requestPermissions(new String[]{Manifest.permission.ACCESS_BACKGROUND_LOCATION}, 78);
                        break;
                    case "battery": requestBatteryExempt(); break;
                    case "popup": bukaPengaturanNotif(); break;
                    default: break;
                }
            });
        }

        @JavascriptInterface
        public void openPermSettings(String name) {
            runOnUiThread(() -> {
                if (calledFromPage()) openAppSettings();
            });
        }

        @JavascriptInterface
        public boolean batteryExempt() {
            PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
            return pm != null && pm.isIgnoringBatteryOptimizations(getPackageName());
        }

        @SuppressLint("BatteryLife")
        @JavascriptInterface
        public void requestBatteryExempt() {
            runOnUiThread(() -> {
                try {
                    Intent i = batteryExempt()
                            ? new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
                            : new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                                    Uri.parse("package:" + getPackageName()));
                    startActivity(i);
                } catch (Exception e) { openAppSettings(); }
            });
        }

        /* Layar "Mulai otomatis" MIUI; HP lain jatuh ke info aplikasi. */
        @JavascriptInterface
        public void openAutostart() {
            runOnUiThread(() -> {
                try {
                    startActivity(new Intent().setComponent(new ComponentName("com.miui.securitycenter",
                            "com.miui.permcenter.autostart.AutoStartManagementActivity")));
                } catch (Exception e) { openAppSettings(); }
            });
        }

        /* Tampilkan notifikasi sistem sekarang juga. */
        @JavascriptInterface
        public void notify(final String title, final String body, final String url) {
            runOnUiThread(() -> {
                try {
                    int id = 3000 + (int) (System.currentTimeMillis() % 50000);
                    NotifyService.post(MainActivity.this, id, title, body, url);
                } catch (Exception ignored) {}
            });
        }

        /* Simpan konfigurasi pemantau + nyalakan service latar belakang. */
        @JavascriptInterface
        public void watch(final String code, final String url, final String key, final String notifyOn) {
            if (!calledFromPage()) return;
            try {
                // url & key dari halaman DIABAIKAN: server selalu server Withlis.
                // (parameter tetap ada supaya halaman lama tidak error)
                String c = code == null ? "" : code.trim();
                if (c.length() > 64) c = c.substring(0, 64);
                SharedPreferences.Editor ed = getSharedPreferences(NotifyService.PREFS, MODE_PRIVATE).edit();
                //noinspection ResultOfMethodCallIgnored
                ed.remove("url").remove("key");
                if (c.isEmpty()) {
                    // kode kosong = berhenti memantau, jangan nyalakan service
                    ed.remove("code").remove("snap").apply();
                    stopService(new Intent(MainActivity.this, NotifyService.class));
                    return;
                }
                ed.putString("code", c).putBoolean("notify", !"0".equals(notifyOn)).apply();
                startWatch();
            } catch (Exception ignored) {}
        }

        @JavascriptInterface
        public void unwatch() {
            try {
                getSharedPreferences(NotifyService.PREFS, MODE_PRIVATE).edit().remove("code").apply();
                stopService(new Intent(MainActivity.this, NotifyService.class));
            } catch (Exception ignored) {}
        }

        /* Snapshot pembanding dari state lokal (biar aksi sendiri tidak
           memicu notifikasi). Format: {"items":n,"notes":n,"saved":n,"dates":n} */
        @JavascriptInterface
        public void watchSnapshot(final String json) {
            if (!calledFromPage()) return;
            try {
                getSharedPreferences(NotifyService.PREFS, MODE_PRIVATE).edit()
                        .putString("snap", json == null ? "" : json).apply();
            } catch (Exception ignored) {}
        }

        /* APK mewajibkan login Google (layar login tampil duluan). */
        @JavascriptInterface
        public boolean loginRequired() {
            return true;
        }

        /* Halaman Google untuk OAuth dibuka di Custom Tab (bukan di WebView)
           supaya akun Google & callback withlis://auth jalan normal. */
        @JavascriptInterface
        public void openAuthUrl(final String url) {
            if (url != null && !url.isEmpty()) openAuthTab(url);
        }

        /* redirect_uri yang didaftarkan di Supabase (deep link balik ke app). */
        @JavascriptInterface
        public String authRedirect() {
            return "withlis://auth";
        }

        /* Query callback OAuth yang tertunda (dipanggil auth.js sekali). */
        @JavascriptInterface
        public String consumeAuthUrl() {
            String q = pendingAuthQuery;
            pendingAuthQuery = null;
            return q == null ? "" : q;
        }

        @JavascriptInterface
        public String consumeAuthError() {
            String e = pendingAuthError;
            pendingAuthError = null;
            return e == null ? "" : e;
        }

        @JavascriptInterface
        public void clearPendingAuth() {
            pendingAuthQuery = null;
            pendingAuthError = null;
        }

        /* Simpan status login supaya shell tahu (opsional, untuk deep link). */
        @JavascriptInterface
        public void setAuth(String on) {
            try {
                getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                        .putBoolean("logged_in", "1".equals(on)).apply();
            } catch (Exception ignored) {}
        }

        @JavascriptInterface
        public boolean isLoggedIn() {
            try {
                return getSharedPreferences(PREFS, MODE_PRIVATE).getBoolean("logged_in", false);
            } catch (Exception e) { return false; }
        }
    }
}
