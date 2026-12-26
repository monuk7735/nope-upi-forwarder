plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

val generatedAssetsDir = layout.buildDirectory.dir("generated/forwarderAssets")

val copyForwarderTemplate by tasks.registering(Copy::class) {
    dependsOn(":forwarder:assembleRelease")
    from(project(":forwarder").layout.buildDirectory.file("outputs/apk/release/forwarder-release-unsigned.apk"))
    into(generatedAssetsDir)
    rename { "forwarder-template.apk" }
}

android {
    namespace = "com.monuk7735.nope.upifwd"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.monuk7735.nope.upifwd"
        minSdk = 24
        targetSdk = 35
        versionCode = 3
        versionName = "1.0.2"
    }

    sourceSets {
        getByName("main") {
            assets.srcDir(generatedAssetsDir)
        }
    }

    buildTypes {
        release {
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
