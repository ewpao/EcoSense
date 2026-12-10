plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
}

val offlineAiDir = rootProject.file(".local/offline-ai")
val llamaSource = offlineAiDir.resolve("llama.cpp-b12800")
val offlineAssets = layout.buildDirectory.dir("generated/offlineAiAssets")
val stageOfflineAiAssets by tasks.registering(Sync::class) {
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
        manifestPlaceholders["ecoApplicationLabel"] = "@string/app_name"
        minSdk = 26
        targetSdk = 35
        versionCode = 31
        versionName = "0.5.7"
        ndk { abiFilters += setOf("arm64-v8a", "x86_64") }
        externalNativeBuild {
            cmake {
                arguments += "-DLLAMA_SOURCE_DIR=${llamaSource.invariantSeparatorsPath}"
            }
        }

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        debug {
            if (providers.gradleProperty("ecoCampusPreview").orNull == "true") {
                applicationIdSuffix = ".preview.campus"
                versionNameSuffix = "-campus2"
                manifestPlaceholders["ecoApplicationLabel"] = "EcoSense 校园地图预览"
            } else if (providers.gradleProperty("ecoPreview").orNull == "true") {
                applicationIdSuffix = ".preview"
            }
        }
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
                // Match Gradle's Maven Central endpoint when Robolectric fetches the test SDK at runtime.
                val robolectricRepository = if (System.getenv("GITHUB_ACTIONS") == "true") {
                    // The canonical Maven Central endpoint rate-limits the CI runner's shared IP.
                    "https://maven-central.storage-download.googleapis.com/maven2"
                } else {
                    "https://repo.maven.apache.org/maven2"
                }
                it.systemProperty("robolectric.dependency.repo.url", robolectricRepository)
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
