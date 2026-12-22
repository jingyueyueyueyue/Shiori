plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "io.entisgls.launcher.sdl"
    compileSdk = 36
    defaultConfig {
        // Only the GLS activity requires API 29. The other hosts still support API 26.
        minSdk = 26
        ndk { abiFilters += "arm64-v8a" }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation(project(":engine-performance"))
    // The launcher already packages Majiro's matching SDL Java and native pair.
    compileOnly(files("../engine-majiro/libs/SDL3-classes.jar"))
}

tasks.withType<org.gradle.api.tasks.compile.JavaCompile>().configureEach {
    options.encoding = "UTF-8"
}
