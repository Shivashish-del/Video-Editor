plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

val enableCrashReports = file("google-services.json").isFile
if (enableCrashReports) {
    apply(plugin = "com.google.gms.google-services")
    apply(plugin = "com.google.firebase.crashlytics")
}

android {
    sourceSets.getByName("main").java.srcDir(if (enableCrashReports) "src/firebase/java" else "src/offline/java")
    namespace = "com.framevideoeditor"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.framevideoeditor"
        minSdk = 23
        targetSdk = 36
        versionCode = 10
        versionName = "0.8.1-profile"
        testInstrumentationRunner = "com.framevideoeditor.ReleaseSmokeRunner"
    }

    buildFeatures { compose = true; buildConfig = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    if (enableCrashReports) {
        implementation(platform("com.google.firebase:firebase-bom:34.0.0"))
        implementation("com.google.firebase:firebase-crashlytics")
    }
    implementation("com.alphacephei:vosk-android:0.3.75")
    testImplementation("junit:junit:4.13.2")
    val composeBom = platform("androidx.compose:compose-bom:2025.01.00")
    implementation(composeBom)
    androidTestImplementation(composeBom)
    implementation("androidx.activity:activity-compose:1.10.0")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.media3:media3-exoplayer:1.9.0")
    implementation("androidx.media3:media3-ui:1.9.0")
    implementation("androidx.media3:media3-transformer:1.9.0")
    implementation("androidx.media3:media3-effect:1.9.0")
    implementation("com.google.android.gms:play-services-ads:24.8.0")
    implementation("com.google.android.ump:user-messaging-platform:3.2.0")
    implementation("com.google.mlkit:segmentation-selfie:16.0.0-beta6")
    debugImplementation("androidx.compose.ui:ui-tooling")
}
