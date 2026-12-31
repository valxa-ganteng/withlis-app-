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
        versionCode = 230
        versionName = "2.3"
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

dependencies {
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("androidx.webkit:webkit:1.11.0")
    implementation("androidx.core:core:1.13.1")

    // Samakan versi kotlin-stdlib agar tidak ada duplicate class
    implementation(platform("org.jetbrains.kotlin:kotlin-bom:1.9.24"))
    implementation("org.jetbrains.kotlin:kotlin-stdlib:1.9.24")
}
