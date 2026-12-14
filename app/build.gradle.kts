import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// Optional pre-filled login, read from the git-ignored iptv.properties.
val iptvProps = Properties().apply {
    val file = rootProject.file("iptv.properties")
    if (file.exists()) file.inputStream().use { load(it) }
}

fun iptvProp(name: String): String {
    val raw = iptvProps.getProperty(name)?.trim().orEmpty()
    return "\"" + raw.replace("\\", "\\\\").replace("\"", "\\\"") + "\""
}

android {
    namespace = "local.beacon.tv"
    compileSdk = 35

    defaultConfig {
        applicationId = "local.beacon.tv"
        minSdk = 23
        targetSdk = 34
        versionCode = 2
        versionName = "0.2.0"

        buildConfigField("String", "DEFAULT_SERVER", iptvProp("iptv.server"))
        buildConfigField("String", "DEFAULT_USERNAME", iptvProp("iptv.username"))
        buildConfigField("String", "DEFAULT_PASSWORD", iptvProp("iptv.password"))
    }

    buildTypes {
        release {
            // Signed with the debug key so the optimized build installs straight
            // onto your own device. Not suitable for store distribution.
            signingConfig = signingConfigs.getByName("debug")
            isMinifyEnabled = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.tv:tv-material:1.0.0")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.core:core-ktx:1.13.1")

    implementation("androidx.media3:media3-exoplayer:1.5.1")
    implementation("androidx.media3:media3-exoplayer-hls:1.5.1")
    implementation("androidx.media3:media3-ui:1.5.1")

    implementation("io.coil-kt:coil-compose:2.7.0")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("com.google.code.gson:gson:2.11.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")

    testImplementation("junit:junit:4.13.2")
}
