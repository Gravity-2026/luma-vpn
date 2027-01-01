import java.net.URI

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
}

val libboxVersion = "1.15.0-lx.1-rc.18"
val libboxFile = file("libs/libbox.aar")

// The AAR is larger than the GitHub file limit, so it is downloaded on demand from the
// sing-box-lx release instead of being committed to the repository.
val downloadLibbox by tasks.registering {
    description = "Downloads libbox.aar $libboxVersion if it is missing"
    outputs.file(libboxFile)
    doLast {
        if (libboxFile.exists()) return@doLast
        libboxFile.parentFile.mkdirs()
        val url = "https://github.com/Leadaxe/sing-box-lx/releases/download/v$libboxVersion/libbox-$libboxVersion.aar"
        URI(url).toURL().openStream().use { input ->
            libboxFile.outputStream().use { output -> input.copyTo(output) }
        }
        println("Downloaded libbox $libboxVersion")
    }
}

tasks.named("preBuild") { dependsOn(downloadLibbox) }



android {
    namespace = "com.luma.vpn"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.luma.vpn"
        minSdk = 26
        targetSdk = 35
        versionCode = 5
        versionName = "1.1.3"

        ndk {
            // sing-box core libraries are large. Phones use ARM.
            abiFilters += listOf("arm64-v8a", "armeabi-v7a")
        }
    }

    buildTypes {
        release {
            // Signed with the local debug key so the APK can be installed directly.
            // Replace with a private release keystore before publishing to an app store.
            signingConfig = signingConfigs.getByName("debug")
            isMinifyEnabled = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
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

    packaging {
        resources {
            excludes += setOf("META-INF/DEPENDENCIES", "META-INF/LICENSE*", "META-INF/NOTICE*", "META-INF/*.kotlin_module")
        }
        jniLibs {
            useLegacyPackaging = false
        }
    }

    testOptions {
        unitTests.isIncludeAndroidResources = false
    }
}

dependencies {
    implementation(files("libs/libbox.aar"))

    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-graphics:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")

    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    debugImplementation("androidx.compose.ui:ui-tooling")

    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("androidx.work:work-runtime-ktx:2.10.0")
    implementation("com.journeyapps:zxing-android-embedded:4.3.0")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.9.0")
}
