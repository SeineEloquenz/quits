plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.compose.compiler)
}

android {
    dependenciesInfo {
        // Disables dependency metadata when building APKs.
        includeInApk = false
        // Disables dependency metadata when building Android App Bundles.
        includeInBundle = false
    }

    namespace = "nz.eloque.quits"
    compileSdk {
        val (api, minor) =
            libs.versions.compileSdk
                .get()
                .split(".")
                .map(String::toInt)
        version = release(api) { minorApiLevel = minor }
    }
    buildToolsVersion = libs.versions.buildTools.get()

    defaultConfig {
        applicationId = "nz.eloque.quits"
        minSdk = libs.versions.minSdk.get().toInt()
        targetSdk = libs.versions.targetSdk.get().toInt()
        versionCode = (property("quits.versionCode") as String).toInt()
        versionName = property("quits.versionName") as String
    }

    signingConfigs {
        create("release") {
            storeFile = file(System.getProperty("user.home") + "/work/_temp/keystore.jks")
            storePassword = System.getenv("KEYSTORE_PASSWORD")
            keyPassword = System.getenv("SIGNING_KEY_PASSWORD")
            keyAlias = System.getenv("SIGNING_KEY_ALIAS")
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            signingConfig = signingConfigs["release"]
        }
        debug {
            applicationIdSuffix = ".dev"
        }
    }

    buildFeatures {
        compose = true
    }

    ndkVersion = libs.versions.ndk.get()

    sourceSets["main"].assets.directories.add(rootProject.file("models").path)

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    // don't let AGP re-strip native libraries for reproducibility
    packaging {
        jniLibs {
            keepDebugSymbols += "**/*.so"
        }
    }
}

val buildOnnxRuntime =
    tasks.register<BuildOnnxRuntime>("buildOnnxRuntime") {
        val root = layout.projectDirectory.dir("onnxruntime")
        version = libs.versions.onnxruntime
        commit =
            providers
                .exec {
                    workingDir = rootDir
                    commandLine("git", "rev-parse", ":androidApp/onnxruntime/src")
                }.standardOutput.asText
                .map { it.trim() }
        patches.from(root.dir("patches").asFileTree)
        operators = root.file("required_operators.config")
        settings = root.file("build_settings.json")
        ndkVersion = libs.versions.ndk
        source = root.dir("src")
        buildDir = layout.buildDirectory.dir("onnxruntime/work")
        sdk = androidComponents.sdkComponents.sdkDirectory
        ndk = androidComponents.sdkComponents.ndkDirectory
        gradle = providers.gradleProperty("onnxruntime.gradle")
        aar = layout.buildDirectory.file("onnxruntime/onnxruntime-android.aar")
    }

dependencies {
    implementation(project(":composeApp"))
    implementation(libs.androidx.activity.compose)
    implementation(libs.compose.runtime)
    implementation(libs.koin.android)
    implementation(files(buildOnnxRuntime.flatMap { it.aar }))
    debugImplementation(libs.kotlinx.coroutines.core)
}
