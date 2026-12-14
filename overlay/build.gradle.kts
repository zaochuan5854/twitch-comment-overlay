plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "io.github.zaochuan5854.twitchoverlay.overlay"
    compileSdk {
        version = release(36)
    }

    defaultConfig {
        minSdk = 30
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation(project(":danmaku-core"))
    implementation(project(":twitch"))
    testImplementation(libs.junit)
}
