import java.util.Properties
import java.io.File

plugins {
    id("com.android.application")
}


android {
    namespace = "com.withlis.app"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.withlis.app"
        minSdk = 24
        targetSdk = 34
        versionCode = 811
        versionName = "8.1.1"
    }

    signingConfigs {
        create("release") {
            // Kredensial TIDAK disimpan di repo.
            // Prioritas: env var (CI / shell) -> ~/.withlis/keystore.properties (lokal).
            val ksProps = Properties()
            val propFile = File(System.getenv("WITHLIS_KEYSTORE_PROPERTIES")
                ?: ("${System.getProperty("user.home")}/.withlis/keystore.properties"))
            if (propFile.isFile) propFile.inputStream().use { ksProps.load(it) }

            fun cred(env: String, prop: String, fallback: String? = null): String {
                val v = System.getenv(env) ?: ksProps.getProperty(prop) ?: fallback
                return v ?: error("$env / $prop belum diset (lihat README Withlis v8)")
            }

            val storedPath = cred("WITHLIS_STORE_FILE", "storeFile")
            // path relatif di keystore.properties dihitung dari folder file itu sendiri
            storeFile = File(storedPath).takeIf { it.isAbsolute }
                ?: File(propFile.absoluteFile.parentFile, storedPath)
            storePassword = cred("WITHLIS_STORE_PASS", "storePassword")
            keyAlias = cred("WITHLIS_KEY_ALIAS", "keyAlias", "withlis")
            keyPassword = cred("WITHLIS_KEY_PASS", "keyPassword")
        }
    }

    buildTypes {
        debug {
            isMinifyEnabled = false
        }
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("release")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    packaging {
        resources.excludes += setOf("META-INF/*.kotlin_module")
    }
}

/* Bundel web (PWA Withlis) ikut dibundel ke APK supaya app berfungsi penuh
   walau GitHub Pages belum ter-deploy versi terbaru.
   Sumber: ../web (repo PWA). Otomatis disinkronkan tiap build. */
val webSource = rootProject.file("../web")
val webDest = layout.projectDirectory.dir("src/main/assets/www")
val syncWebAssets by tasks.registering(Copy::class) {
    // call.js milik APK diganti dengan implementasi suara + video native shell.
    // Semua aset PWA lain tetap disalin dari repo web agar update tidak rusak.
    from(webSource) {
        exclude("**/.git/**", "**/node_modules/**", "**/.codebuddy/**", "**/.DS_Store", "assets/call.js")
    }
    from(layout.projectDirectory.dir("src/main/call")) {
        into("assets")
    }
    into(webDest)
    doFirst { webDest.asFile.deleteRecursively() }
    // Tempel modul Maps cabang ChatGPT sesudah sumber web dari workflow APK.
    doLast {
        val mapsOverlay = layout.projectDirectory.dir("src/main/maps-overlay")
        if (mapsOverlay.asFile.isDirectory) {
            copy {
                from(mapsOverlay) { exclude("screens-maps.fragment.js") }
                into(webDest)
            }
            val target = webDest.asFile
            fun patch(rel: String, old: String, replacement: String) {
                val f = File(target, rel)
                val source = f.readText()
                if (!source.contains(old)) error("Maps overlay tidak menemukan anchor di $rel")
                f.writeText(source.replaceFirst(old, replacement))
            }
            val fragment = File(mapsOverlay.asFile, "screens-maps.fragment.js").readText()
            patch("assets/screens.js",
                """      '<a href="#/patungan" class="' + navActive(active === "patungan") + '">' + ms("savings", "text-[19px]", active === "patungan") + "<span>Patungan</span></a>" +""",
                """      '<a href="#/maps" class="' + navActive(active === "maps") + '">' + '<svg class="maps-nav-icon" viewBox="0 0 24 24"><use href="assets/maps-icons.svg#map-tab"></use></svg><span>Peta</span></a>' +""" + "\n" +
                """      '<a href="#/patungan" class="' + navActive(active === "patungan") + '">' + ms("savings", "text-[19px]", active === "patungan") + "<span>Patungan</span></a>" +"""
            )
            patch("assets/screens.js",
                """  /* ======================================================================
     SCREEN: home
     ====================================================================== */""",
                fragment + "\n" + """  /* ======================================================================
     SCREEN: home
     ====================================================================== */"""
            )
            patch("assets/screens.js", "    home: home,", "    maps: maps,\n    home: home,")
            patch("assets/app.js",
                """    else if (r.name === "home") html = Screens.home();""",
                """    else if (r.name === "home") html = Screens.home();
    else if (r.name === "maps") html = Screens.maps();"""
            )
            patch("assets/app.js",
                """    appEl.innerHTML = html;""",
                """    if (window.WithlisMaps && WithlisMaps.unmount) WithlisMaps.unmount();
    appEl.innerHTML = html;"""
            )
            patch("assets/app.js",
                """  function bindScreen(r) {
    fitMedia();""",
                """  function bindScreen(r) {
    fitMedia();
    if (r.name === "maps" && window.WithlisMaps) WithlisMaps.mount();"""
            )
            val html = File(target, "index.html")
            var h = html.readText()
            if (!h.contains("assets/maps.css")) {
                h = h.replace("</head>", """  <link rel="stylesheet" href="https://cdn.jsdelivr.net/npm/leaflet@1.9.4/dist/leaflet.css" integrity="sha256-p4NxAoJBhIIN+hmNHrzRCf9tD/miZyoHS5obTRR9BMY=" crossorigin="anonymous">
  <link rel="stylesheet" href="assets/maps.css">
</head>""")
            }
            if (!h.contains("assets/maps.js")) {
                h = h.replace("""  <script src="assets/app.js"></script>""", """  <script src="https://cdn.jsdelivr.net/npm/leaflet@1.9.4/dist/leaflet.js" integrity="sha256-20nQCchB9co0qIjJZRGuk2/Z9VM+kNiyxNV1lvTlZBo=" crossorigin="anonymous"></script>
  <script src="assets/maps.js"></script>
  <script src="assets/app.js"></script>""")
            }
            html.writeText(h)
            val sw = File(target, "sw.js")
            var s = sw.readText().replace("withlis-v23", "withlis-v24")
            s = s.replace("""  "./assets/screens.js",""", """  "./assets/screens.js",
  "./assets/maps.css",
  "./assets/maps.js",
  "./assets/maps-icons.svg",""")
            sw.writeText(s)
        }
    }

android.sourceSets.getByName("main") {
    // call.js juga dipakai sebagai fallback saat bundel ../web tidak tersedia.
    assets.srcDirs("src/main/assets", "src/main/call")
}

// bundel web selalu ikut ter-build
tasks.named("preBuild").configure { dependsOn(syncWebAssets) }

dependencies {
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("androidx.webkit:webkit:1.11.0")
    implementation("androidx.core:core:1.13.1")

    // Samakan versi kotlin-stdlib agar tidak ada duplicate class
    implementation(platform("org.jetbrains.kotlin:kotlin-bom:1.9.24"))
    implementation("org.jetbrains.kotlin:kotlin-stdlib:1.9.24")
}
