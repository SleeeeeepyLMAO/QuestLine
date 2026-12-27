import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
}

val keys = Properties().apply {
    val f = rootProject.file("keystore/keystore.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}

android {
    namespace = "app.questline"
    compileSdk = 34
    defaultConfig {
        applicationId = "app.questline"
        minSdk = 31
        targetSdk = 33   // 33 is what lets the app ask for notifications itself
        versionCode = 210
        versionName = "2.1.0"
        manifestPlaceholders["testing"] = "false"
    }
    signingConfigs {
        create("release") {
            if (keys.isNotEmpty()) {
                storeFile = rootProject.file("keystore/" + keys.getProperty("storeFile"))
                storePassword = keys.getProperty("storePassword")
                keyAlias = keys.getProperty("keyAlias")
                keyPassword = keys.getProperty("keyPassword")
            }
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.getByName("release")
            ndk { abiFilters += "arm64-v8a" }   // Quest 3 / 3S
        }
        // Same as release, plus x86_64 so it runs on a PC emulator.
        create("emulator") {
            initWith(getByName("release"))
            manifestPlaceholders["testing"] = "true"
            ndk { abiFilters += listOf("arm64-v8a", "x86_64") }
        }
    }
    // full: from the website, with the iPhone part. store: what the Meta Horizon Store allows.
    flavorDimensions += "shop"
    productFlavors {
        create("full") { dimension = "shop"; buildConfigField("boolean", "STORE", "false") }
        create("store") { dimension = "shop"; buildConfigField("boolean", "STORE", "true") }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17"; freeCompilerArgs += "-opt-in=androidx.compose.foundation.layout.ExperimentalLayoutApi" }
    buildFeatures { compose = true; buildConfig = true }
    packaging { resources.excludes += setOf("META-INF/*.version", "META-INF/versions/**", "DebugProbesKt.bin") }
    lint { checkReleaseBuilds = false }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2024.09.03"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.activity:activity-compose:1.9.2")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.6")
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3")
    implementation("io.getstream:stream-webrtc-android:1.3.8")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("androidx.webkit:webkit:1.11.0")
    "fullImplementation"("org.lsposed.hiddenapibypass:hiddenapibypass:6.1")
    implementation("com.meta.horizon.platform.sdk:core-kotlin:0.2.2")
    implementation("com.meta.horizon.platform.sdk:notifications-kotlin:0.2.2")
    testImplementation("junit:junit:4.13.2")
}
