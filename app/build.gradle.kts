import java.security.MessageDigest

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
}

val offlineAiDir = rootProject.file(".local/offline-ai")
val llamaSource = offlineAiDir.resolve("llama.cpp-b12800")
val modelFile = offlineAiDir.resolve("MNN-Pocket-0.3B-Instruct-Q4_1.gguf")
val modelLicense = offlineAiDir.resolve("mnn-pocket-LICENSE.txt")
val modelSha256 = "a281c127e388b16537fd3f5d31ab32d3f87739e6dc514ac1093c80d9eac8d097"
val offlineAssets = layout.buildDirectory.dir("generated/offlineAiAssets")
val verifyOfflineAiInputs by tasks.registering {
    inputs.files(modelFile, modelLicense, llamaSource.resolve("include/llama.h"))
    doLast {
        check(modelFile.isFile && modelLicense.isFile && llamaSource.resolve("include/llama.h").isFile) {
            "Offline AI inputs are missing. Run tools/prepare-offline-ai.ps1 from the project root."
        }
        val digest = MessageDigest.getInstance("SHA-256")
        modelFile.inputStream().buffered(128 * 1024).use { input ->
            val buffer = ByteArray(128 * 1024)
            var count = input.read(buffer)
            while (count != -1) {
                digest.update(buffer, 0, count)
                count = input.read(buffer)
            }
        }
        check(digest.digest().joinToString("") { "%02x".format(it) } == modelSha256) {
            "The offline GGUF checksum differs from the selected Q4_1 model."
        }
    }
}
val stageOfflineAiAssets by tasks.registering(Sync::class) {
    dependsOn(verifyOfflineAiInputs)
    from(modelFile) { into("models") }
    from(modelLicense) { into("licenses") }
    from(llamaSource.resolve("LICENSE")) {
        into("licenses")
        rename { "llama.cpp-LICENSE.txt" }
    }
    into(offlineAssets)
}

android {
    namespace = "com.ecosense.app"
    compileSdk = 35
    ndkVersion = "28.2.13676358"
    offlineAiDir.resolve("android-ndk-r28c").takeIf { it.isDirectory }?.let { ndkPath = it.path }

    defaultConfig {
        applicationId = "com.ecosense.app"
        minSdk = 26
        targetSdk = 35
        versionCode = 21
        versionName = "0.4.0-alpha.8"
        ndk { abiFilters += setOf("arm64-v8a", "x86_64") }
        externalNativeBuild {
            cmake {
                arguments += "-DLLAMA_SOURCE_DIR=${llamaSource.invariantSeparatorsPath}"
            }
        }

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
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

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
    }
    androidResources { noCompress += "gguf" }

    sourceSets {
        getByName("main").assets.srcDir(offlineAssets)
        getByName("androidTest") {
            assets.srcDir("$projectDir/schemas")
            java.srcDir("src/sharedTest/java")
        }
        getByName("test") {
            assets.srcDir("$projectDir/schemas")
            java.srcDir("src/sharedTest/java")
        }
    }

    testOptions {
        unitTests {
            isIncludeAndroidResources = true
            all {
                it.jvmArgs("-Xmx1536m")
            }
        }
    }

    lint {
        abortOnError = true
        checkDependencies = false
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

tasks.named("preBuild") { dependsOn(stageOfflineAiAssets) }

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
    arg("room.incremental", "true")
    arg("room.generateKotlin", "true")
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)
    debugImplementation(libs.androidx.compose.ui.tooling)
    debugImplementation(libs.androidx.compose.ui.test.manifest)

    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.okhttp)
    implementation(libs.pdfbox.android)

    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    implementation(libs.androidx.room.paging)
    implementation(libs.androidx.paging.runtime.ktx)
    implementation(libs.androidx.paging.compose)
    ksp(libs.androidx.room.compiler)

    implementation(libs.androidx.datastore.preferences)

    implementation(libs.vico.compose)
    implementation(libs.vico.compose.m3)

    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core.ktx)
    testImplementation(libs.androidx.test.ext.junit.ktx)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.androidx.room.testing)
    testImplementation(platform(libs.androidx.compose.bom))
    testImplementation(libs.androidx.compose.ui.test.junit4)
    testImplementation(libs.truth)

    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.test.ext.junit.ktx)
    androidTestImplementation(libs.androidx.room.testing)
    androidTestImplementation(libs.truth)
}
