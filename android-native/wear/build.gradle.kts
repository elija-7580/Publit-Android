plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

// Wear OS app: departures near you with no phone needed (WatchNearbyView on iOS), and the trip under way
// from the phone app as a live screen and an ongoing activity.
android {
    namespace = "io.github.elija7580.publit.wear"
    compileSdk = 36
    defaultConfig {
        applicationId = "io.github.elija7580.publit"
        minSdk = 30
        targetSdk = 36
        versionCode = 2_000_000 + (System.getenv("PUBLIT_VERSION_CODE") ?: System.getenv("GITHUB_RUN_NUMBER") ?: "1").toInt()
        versionName = "0.8.0"
        // Watches are ARM: no x86 copies of the map library in the APK.
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a") }
    }
    signingConfigs {
        create("test") {
            storeFile = file("../app/publit-test.jks")
            storePassword = "publit-test"; keyAlias = "publit-test"; keyPassword = "publit-test"
        }
        // Google Play upload key, see app/build.gradle.kts.
        System.getenv("PUBLIT_UPLOAD_KEYSTORE")?.takeIf { it.isNotBlank() }?.let { path ->
            create("upload") {
                storeFile = file(path)
                storePassword = System.getenv("PUBLIT_UPLOAD_PASSWORD")
                keyAlias = System.getenv("PUBLIT_UPLOAD_ALIAS")?.takeIf { it.isNotBlank() } ?: "upload"
                keyPassword = System.getenv("PUBLIT_UPLOAD_PASSWORD")
            }
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            signingConfig = signingConfigs.findByName("upload") ?: signingConfigs.getByName("test")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures { compose = true }
    // The Bluetooth protocol shared with the phone app (Publit#242).
    sourceSets["main"].java.srcDir("../watchlink/src")
}

kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }

dependencies {
    implementation(platform(libs.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation("androidx.wear.compose:compose-material:1.4.1")
    implementation("androidx.wear.compose:compose-foundation:1.4.1")
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.kotlinx.coroutines.android)
    // Location through Google's fused provider: on a watch paired over Bluetooth it uses the phone's position
    // in about a second, where the watch's own GPS needs a cold start (slow, often longer than the timeout).
    implementation(libs.play.services.location)
    implementation(libs.kotlinx.coroutines.play.services)
    // The trip under way from the phone (Data Layer) and as an ongoing activity on the watch face.
    implementation("com.google.android.gms:play-services-wearable:19.0.0")
    implementation("androidx.wear:wear-ongoing:1.0.0")
    // Publit on the watch face: the next step of a trip under way, or one tap to departures nearby.
    implementation("androidx.wear.watchface:watchface-complications-data-source-ktx:1.2.1")
    implementation(libs.androidx.core.ktx)
    // The map of the trip under way (same map library and OpenFreeMap tiles as the phone app).
    implementation(libs.maplibre)
}
