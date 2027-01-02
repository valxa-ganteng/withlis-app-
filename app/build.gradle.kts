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
        versionCode = 1060
        versionName = "10.6"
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
        exclude("apk/**", "**/.git/**", "**/node_modules/**", "**/.codebuddy/**", "**/.DS_Store", "assets/call.js")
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

/* Kunci peta dari env KUNCI_PETA (GitHub Secrets), tidak disimpan di repo. */
val tulisKunciPeta by tasks.registering {
    val tujuan = layout.projectDirectory.file("src/main/assets/kunci-peta.txt").asFile
    val kunci = providers.environmentVariable("KUNCI_PETA").orElse("")
    inputs.property("kunci", kunci)
    outputs.file(tujuan)
    doLast { tujuan.writeText(kunci.get().trim()) }
}
tasks.named("preBuild").configure { dependsOn(tulisKunciPeta) }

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
