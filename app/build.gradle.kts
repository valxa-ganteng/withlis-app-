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
        versionCode = 372
        versionName = "3.7.2"
    }

    signingConfigs {
        create("release") {
            storeFile = file("../withlis-release.jks")
            storePassword = System.getenv("WITHLIS_STORE_PASS") ?: "withlis2026"
            keyAlias = "withlis"
            keyPassword = System.getenv("WITHLIS_KEY_PASS") ?: "withlis2026"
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

/* Bundel web (PWA Withlis) ikut打进 APK supaya app berfungsi penuh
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
