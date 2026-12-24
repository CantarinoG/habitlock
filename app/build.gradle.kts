plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
    id("com.google.devtools.ksp")
}

android {
    namespace = "com.habitlock.app"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.habitlock.app"
        minSdk = 29
        targetSdk = 36
        // CI passes its run number, so each release can be installed over the previous one.
        val build = providers.gradleProperty("buildNumber").getOrElse("1").toInt()
        versionCode = build
        versionName = "0.1.$build"
        // Both values are public by design: row level security protects the data.
        val supabaseUrl = providers.gradleProperty("supabaseUrl").getOrElse("https://qbznwaknuomjqrqrfmep.supabase.co")
        val geminiUrl = providers.gradleProperty("geminiUrl").getOrElse("https://generativelanguage.googleapis.com/v1beta")
        buildConfigField("String", "SUPABASE_URL", "\"$supabaseUrl\"")
        buildConfigField("String", "GEMINI_URL", "\"$geminiUrl\"")
        // Plain http only ever happens when a build is pointed at a local test server.
        manifestPlaceholders["cleartext"] = supabaseUrl.startsWith("http://").toString()
        buildConfigField("String", "SUPABASE_KEY", "\"sb_publishable__x0GZ1VaiMRs7R1o1aA3ng_hPJahaur\"")
    }

    // The key lives outside the repository. Without it a release build comes out unsigned.
    val keystore = rootProject.file("release.jks")
    val keystorePassword = providers.environmentVariable("HABITLOCK_KEYSTORE_PASSWORD").orNull
    if (keystore.exists() && !keystorePassword.isNullOrEmpty()) {
        signingConfigs.create("release") {
            storeFile = keystore
            storePassword = keystorePassword
            keyAlias = "habitlock"
            keyPassword = keystorePassword
        }
    }

    buildTypes {
        release {
            signingConfig = signingConfigs.findByName("release")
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
        buildConfig = true
        compose = true
    }

    testOptions {
        unitTests.isIncludeAndroidResources = true
        unitTests.all { it.maxParallelForks = (Runtime.getRuntime().availableProcessors() / 4).coerceIn(1, 4) }
    }
}

androidComponents {
    // Unit tests run against debug only; the release variant would just repeat them.
    beforeVariants(selector().withBuildType("release")) { it.enableUnitTest = false }
}

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

dependencies {
    implementation(project(":core"))

    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.9.0")
    implementation("androidx.work:work-runtime-ktx:2.10.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")

    implementation(platform("androidx.compose:compose-bom:2025.05.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")

    implementation("androidx.glance:glance-appwidget:1.1.1")

    implementation("androidx.camera:camera-camera2:1.4.2")
    implementation("androidx.camera:camera-lifecycle:1.4.2")
    implementation("androidx.camera:camera-view:1.4.2")

    implementation("androidx.datastore:datastore-preferences:1.1.7")

    implementation("androidx.room:room-runtime:2.7.1")
    implementation("androidx.room:room-ktx:2.7.1")
    ksp("androidx.room:room-compiler:2.7.1")

    debugImplementation("androidx.compose.ui:ui-tooling")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.15")
    testImplementation("androidx.test:core:1.6.1")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.10.2")
}
