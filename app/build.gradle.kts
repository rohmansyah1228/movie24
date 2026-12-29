plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "id.tubapustaka.tubamovietv"
    compileSdk = 36

    defaultConfig {
        applicationId = "id.tubapustaka.tubamovietv"
        minSdk = 29
        targetSdk = 35
        versionCode = 28
        versionName = "0.12.1"
    }

    buildTypes {
        release {
            // Hanya sementara; alat/rilis.sh menandatangani ulang dengan kunci Movie 24.
            signingConfig = signingConfigs.getByName("debug")
        }
        // Aplikasi percobaan yang dipasang berdampingan, dengan halaman uji di src/uji.
        create("uji") {
            initWith(getByName("release"))
            applicationIdSuffix = ".uji"
            versionNameSuffix = "-uji"
            matchingFallbacks += "release"
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    testOptions {
        unitTests.isIncludeAndroidResources = true
        unitTests.all {
            // Robolectric mengganti pustaka TLS untuk seluruh proses, yang merusak server HTTPS di PlaybackTest.
            it.setForkEvery(1)
            it.maxParallelForks = 3
        }
    }
}

kotlin {
    compilerOptions { jvmTarget = org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17 }
}

dependencies {
    implementation("androidx.media3:media3-exoplayer:1.11.1")
    implementation("androidx.media3:media3-ui:1.11.1")
    implementation("androidx.media3:media3-exoplayer-hls:1.11.1")
    implementation("androidx.media3:media3-exoplayer-dash:1.11.1")
    implementation("androidx.recyclerview:recyclerview:1.4.0")
    implementation("androidx.webkit:webkit:1.14.0")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.16")
    testImplementation("androidx.test:monitor:1.8.0")
}
