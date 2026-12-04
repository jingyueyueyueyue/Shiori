plugins {
    alias(libs.plugins.android.application)
}

android {
    namespace = "io.jingyue.narcissu.psp"
    compileSdk = 36
    defaultConfig {
        applicationId = "io.jingyue.narcissu.psp"
        minSdk = 26
        targetSdk = 36
        versionCode = 1
        versionName = "1.0.0"
        ndk { abiFilters += "arm64-v8a" }
    }
    buildTypes {
        debug { isDebuggable = true }
        release { isMinifyEnabled = false }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    // The build script supplies verified game assets; they are never committed.
    sourceSets.getByName("main").assets.srcDir(layout.buildDirectory.dir("generated/gameAssets").get().asFile)
    androidResources { noCompress += listOf("arc", "mp4") }
    packaging { jniLibs.useLegacyPackaging = false }
}

dependencies {
    implementation(project(":engine-majiro"))
}

tasks.withType<org.gradle.api.tasks.compile.JavaCompile>().configureEach {
    options.encoding = "UTF-8"
}

tasks.named("preBuild") {
    doFirst {
        check(layout.buildDirectory.file("generated/gameAssets/game-manifest.json").get().asFile.isFile) {
            "Run scripts/build/build_narcissu.py with the verified game directory before building Narcissu."
        }
    }
}
