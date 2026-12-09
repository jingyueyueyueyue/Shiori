plugins {
    alias(libs.plugins.android.application)
}

android {
    namespace = "io.jingyue.rurinokasane"
    compileSdk = 36
    defaultConfig {
        applicationId = "io.jingyue.rurinokasane"
        minSdk = 26
        targetSdk = 36
        versionCode = 5
        versionName = "1.0.4"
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
    sourceSets.getByName("main") {
        assets.srcDir(layout.buildDirectory.dir("generated/gameAssets").get().asFile)
        res.srcDir(layout.buildDirectory.dir("generated/appResources").get().asFile)
    }
    androidResources { noCompress += listOf("arc", "wmv", "mp4") }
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
            "Run scripts/build/build_rurinokasane.py with the pinned Chinese game package first."
        }
    }
}
