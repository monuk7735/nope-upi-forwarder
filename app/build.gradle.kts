plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

val generatedAssetsDir = layout.buildDirectory.dir("generated/forwarderAssets")

val copyForwarderTemplate by tasks.registering(Copy::class) {
    dependsOn(":forwarder:assembleDebug")
    from(project(":forwarder").layout.buildDirectory.file("outputs/apk/debug/forwarder-debug.apk"))
    into(generatedAssetsDir)
    rename { "forwarder-template.apk" }
}

android {
    namespace = "com.example.nopeupi.installer"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.example.nopeupi.installer"
        minSdk = 24
        targetSdk = 35
        versionCode = 1
        versionName = "1.0"
    }

    sourceSets {
        getByName("main") {
            assets.srcDir(generatedAssetsDir)
        }
    }

    val localReleaseKeystore = file("release.keystore")
    if (localReleaseKeystore.exists()) {
        signingConfigs {
            create("release") {
                storeFile = localReleaseKeystore
                storePassword = "nopeupi-release"
                keyAlias = "nopeupi-release"
                keyPassword = "nopeupi-release"
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            if (localReleaseKeystore.exists()) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    packaging {
        resources {
            excludes += setOf(
                "META-INF/versions/9/OSGI-INF/MANIFEST.MF",
                "META-INF/LICENSE*",
                "META-INF/NOTICE*"
            )
        }
    }
}

tasks.named("preBuild") {
    dependsOn(copyForwarderTemplate)
}

dependencies {
    implementation("com.android.tools.build:apksig:8.7.2")
    implementation("org.bouncycastle:bcpkix-jdk18on:1.79")
}
